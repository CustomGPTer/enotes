// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.data

import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import uk.jj.enotes.crypto.BlobCrypto
import uk.jj.enotes.crypto.Crypto
import uk.jj.enotes.crypto.KdfParams
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.zip.ZipInputStream

/**
 * A single note sent to someone else: a .enote file, locked with a password you choose
 * (Argon2id + AES-256-GCM). Attachments travel inside it, encrypted in pieces.
 */
object ENoteFile {
    private val MAGIC = "ENOTE001".toByteArray()

    @Serializable private data class Header(val v: Int = 1, val m: Int, val t: Int, val p: Int, val salt: String)
    @Serializable private data class Bundle(val note: Note)

    /** Writes [note] with only what is still placed in it: anything taken out of the note stays behind. */
    suspend fun write(model: AppModel, note: Note, password: CharArray, out: OutputStream, kdf: KdfParams = KdfParams()) = withContext(Dispatchers.IO) {
        val salt = Crypto.random(16)
        val key = Crypto.argon2id(Crypto.utf8(password), salt, kdf)
        try {
            val d = DataOutputStream(out)
            d.write(MAGIC)
            val h = json.encodeToString(Header(m = kdf.memoryKiB, t = kdf.iterations, p = kdf.parallelism, salt = Base64.getEncoder().encodeToString(salt))).toByteArray()
            d.writeInt(h.size); d.write(h)
            val clean = note.copy(folderId = null, locked = false, reminderAt = null, repeat = 0, pinned = false, deletedAt = null, attachments = note.placedAttachments.distinctBy { it.id })
            val sealed = Crypto.seal(Crypto.hkdf(key, "note"), json.encodeToString(Bundle(clean)).toByteArray(), MAGIC)
            d.writeInt(sealed.size); d.write(sealed)
            val blobKey = Crypto.hkdf(key, "blobs")
            // Attachments go through a piece at a time, so a long recording never has to fit in memory.
            for (a in clean.attachments) for (id in AppModel.blobFiles(a.id)) {
                if (!model.hasBlob(id)) continue
                val size = model.sealedSize(id)
                require(size <= Int.MAX_VALUE) { "\"${a.name}\" is too big to put in a protected file" }
                d.writeUTF(id); d.writeInt(size.toInt())
                val sealer = BlobCrypto.Sealer(blobKey, id, d)
                model.readBlobTo(id, sealer); sealer.finish()
            }
            d.writeUTF("")
            d.flush()
        } finally { Crypto.wipe(key) }
    }

    /** Reads a .enote file into this notebook as a new note. Throws BadKeyException for a wrong password. */
    suspend fun read(model: AppModel, input: InputStream, password: CharArray): Note = withContext(Dispatchers.IO) {
        val d = DataInputStream(input.buffered())
        val magic = ByteArray(MAGIC.size); d.readFully(magic)
        require(magic.contentEquals(MAGIC)) { "This is not an ENotes note file" }
        val h = ByteArray(d.readInt().also { require(it in 1..10_000) { "Damaged file" } }); d.readFully(h)
        val header = json.decodeFromString<Header>(String(h))
        val key = Crypto.argon2id(Crypto.utf8(password), Base64.getDecoder().decode(header.salt), safeKdf(header.m, header.t, header.p))
        val written = mutableListOf<String>()
        try {
            val sealed = ByteArray(d.readInt().also { require(it in 1..(64 shl 20)) { "Damaged file" } }); d.readFully(sealed)
            val bundle = json.decodeFromString<Bundle>(String(Crypto.open(Crypto.hkdf(key, "note"), sealed, MAGIC)))
            val blobKey = Crypto.hkdf(key, "blobs")
            // New ids so the note can never clash with one already here.
            val map = bundle.note.attachments.associate { it.id to newId() }
            val files = map.flatMap { (o, n) -> AppModel.blobFiles(o).zip(AppModel.blobFiles(n)) }.toMap()
            while (true) {
                val id = d.readUTF(); if (id.isEmpty()) break
                val part = Part(d, d.readInt().also { require(it >= 0) { "Damaged file" } }.toLong())
                val target = files[id]
                if (target != null) {
                    written += target
                    val att = bundle.note.attachments.firstOrNull { it.id == id }
                    if (att?.type == AttKind.Drawing) {
                        // Drawings point at their marked-up photo by id; point them at the new one.
                        require(part.left <= 64 shl 20) { "Damaged file" }
                        var plain = String(ByteArrayOutputStream().also { BlobCrypto.decrypt(blobKey, id, part, it) }.toByteArray())
                        map.forEach { (o, n) -> plain = plain.replace("\"$o-bg\"", "\"$n-bg\"") }
                        model.putBlobBytes(target, plain.toByteArray())
                    } else model.writeBlob(target) { BlobCrypto.decrypt(blobKey, id, part, it) }
                }
                part.skipRest()
            }
            val known = model.notes.value.map { it.id }.toSet()
            val n0 = bundle.note
            val doc = n0.doc.copy(spans = n0.doc.spans.mapNotNull { sp ->
                when {
                    sp.k == "att" && sp.v != null -> sp.copy(v = map[sp.v] ?: return@mapNotNull null)
                    sp.k == "lnk" && sp.v !in known -> null
                    else -> sp
                }
            })
            val note = n0.copy(id = newId(), doc = doc, attachments = n0.attachments.map { it.copy(id = map.getValue(it.id)) }, modified = System.currentTimeMillis())
            model.upsert(note)
            note
        } catch (e: Throwable) {
            // Nothing half-imported is left behind.
            withContext(NonCancellable) { runCatching { model.deleteBlobs(written) } }
            throw e
        } finally { Crypto.wipe(key) }
    }

    /** One attachment's stretch of the file. Never reads past its end. */
    private class Part(private val src: InputStream, var left: Long) : InputStream() {
        override fun read(): Int { if (left <= 0) return -1; val b = src.read(); if (b >= 0) left--; return b }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = src.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
        fun skipRest() { val b = ByteArray(8192); while (left > 0) if (read(b, 0, b.size) < 0) throw java.io.EOFException("The file is cut short") }
    }
}

/** Notes from other apps. */
object Importers {
    /** The biggest text file or picture worth reading into memory. */
    const val MAX_TEXT = 8 shl 20
    const val MAX_PICTURE = 64 shl 20

    /** Reads a stream, refusing to go past [max] so that one enormous file cannot bring ENotes down. */
    fun readUpTo(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream(); val b = ByteArray(1 shl 16)
        while (true) { val n = input.read(b); if (n < 0) return out.toByteArray(); require(out.size() + n <= max) { "That file is too big to import" }; out.write(b, 0, n) }
    }
    /** Markdown or plain text file. The first "# " heading (or the file name) becomes the title. */
    fun fromMarkdown(fileName: String, text: String, existing: List<Note>): Note {
        val lines = text.replace("\r\n", "\n").split('\n')
        val headingIdx = lines.indexOfFirst { it.isNotBlank() }.takeIf { it >= 0 && lines[it].trimStart().startsWith("# ") }
        val title = headingIdx?.let { lines[it].trim().removePrefix("# ").trim() } ?: fileName.substringBeforeLast('.')
        val body = if (headingIdx != null) lines.drop(headingIdx + 1).joinToString("\n").trimStart('\n') else text
        val doc = Markdown.toDoc(body.trimEnd())
        return Note(title = title, doc = resolveLinks(doc, existing))
    }

    fun fromText(fileName: String, text: String): Note = Note(title = fileName.substringBeforeLast('.'), doc = RichDoc(text.replace("\r\n", "\n").trimEnd()))

    /** [[Title]] links from Markdown point at a note with that title, if there is one. */
    fun resolveLinks(doc: RichDoc, existing: List<Note>): RichDoc = doc.copy(spans = doc.spans.mapNotNull { sp ->
        if (sp.k != "lnk") sp else existing.firstOrNull { it.title.equals(sp.v, true) }?.let { sp.copy(v = it.id) }
    })

    /** [images] are paths inside the export with their type. [missing] counts pictures the export mentions but does not hold. */
    data class KeepNote(val note: Note, val images: List<Pair<String, String>>, val missing: Int)

    private val KEEP_COLOURS = mapOf("YELLOW" to 1, "RED" to 2, "ORANGE" to 2, "GREEN" to 3, "TEAL" to 3, "BLUE" to 4, "CERULEAN" to 4, "PURPLE" to 5, "PINK" to 6, "GRAY" to 7, "BROWN" to 7)

    /**
     * Google Keep notes from a Google Takeout zip. Binned notes are skipped; archived notes get the tag "archived".
     * Only the notes are read here. Pictures stay in the zip until [keepImages] fetches them one at a time.
     */
    fun fromKeepTakeout(zip: InputStream): List<KeepNote> {
        val jsons = mutableListOf<Pair<String, String>>() // folder, content
        val files = mutableSetOf<String>()
        ZipInputStream(zip).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (!e.isDirectory) {
                    if (e.name.endsWith(".json", true)) runCatching { readUpTo(z, MAX_TEXT) }.getOrNull()?.let { jsons += e!!.name.substringBeforeLast('/', "") to String(it) }
                    else files += e.name
                }
                e = z.nextEntry
            }
        }
        return jsons.mapNotNull { (folder, raw) ->
            val o = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return@mapNotNull null
            // A Takeout zip can hold other products' files too. Only Keep notes carry these.
            val looksLikeKeep = (o.containsKey("userEditedTimestampUsec") || o.containsKey("isTrashed") || o.containsKey("isArchived")) &&
                (o.containsKey("textContent") || o.containsKey("listContent") || o.containsKey("title"))
            if (!looksLikeKeep) return@mapNotNull null
            if (o.bool("isTrashed")) return@mapNotNull null
            var missing = 0
            val title = o.str("title") ?: ""
            val spans = mutableListOf<SpanRec>()
            val text = StringBuilder(o.str("textContent") ?: "")
            (o["listContent"] as? JsonArray)?.forEach { item ->
                val io = item as? JsonObject ?: return@forEach
                if (text.isNotEmpty()) text.append('\n')
                val start = text.length
                text.append(io.str("text") ?: "")
                spans += SpanRec(if (io.bool("isChecked")) "chkd" else "chk", start, text.length + 1)
            }
            val len = text.length
            val tags = ((o["labels"] as? JsonArray)?.mapNotNull { it.jsonObject.str("name") } ?: emptyList()) + if (o.bool("isArchived")) listOf("archived") else emptyList()
            val edited = (o["userEditedTimestampUsec"]?.jsonPrimitive?.longOrNull ?: 0) / 1000
            val created = (o["createdTimestampUsec"]?.jsonPrimitive?.longOrNull ?: 0) / 1000
            val colourIdx = KEEP_COLOURS[o.str("color")] ?: 0
            val images = (o["attachments"] as? JsonArray)?.mapNotNull { a ->
                val path = (a as? JsonObject)?.str("filePath") ?: return@mapNotNull null
                val mime = a.str("mimetype") ?: ""
                if (!mime.startsWith("image/")) return@mapNotNull null
                val found = keepFile(files, if (folder.isEmpty()) path else "$folder/$path")
                if (found == null) { missing++; null } else mime to found
            } ?: emptyList()
            KeepNote(
                Note(title = title, doc = RichDoc(text.toString(), spans.map { if (it.e > len) it.copy(e = len) else it }), tags = tags.map { it.replace(' ', '-') },
                    pinned = o.bool("isPinned"), colour = NOTE_COLOURS.getOrElse(colourIdx) { 0 },
                    created = if (created > 0) created else System.currentTimeMillis(), modified = if (edited > 0) edited else System.currentTimeMillis()),
                images, missing,
            )
        }
    }

    /**
     * The picture a note means. Google often writes ".jpeg" in the note and ".jpg" on the file, so a different ending is
     * accepted, but only if exactly one picture in the same folder has the same full name.
     */
    private fun keepFile(files: Set<String>, path: String): String? {
        if (path in files) return path
        val stem = path.substringBeforeLast('.')
        return files.filter { it.substringBeforeLast('.') == stem && it.substringAfterLast('.').lowercase() in PICTURES }.singleOrNull()
    }
    private val PICTURES = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "bmp")

    /** Hands over each wanted picture in the zip, one at a time. */
    suspend fun keepImages(zip: InputStream, wanted: Set<String>, each: suspend (path: String, bytes: ByteArray?) -> Unit) {
        ZipInputStream(zip).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (e.name in wanted) each(e.name, runCatching { readUpTo(z, MAX_PICTURE) }.getOrNull())
                e = z.nextEntry
            }
        }
    }

    private fun JsonObject.str(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.bool(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true
    @Suppress("unused") private fun JsonObject.arr(k: String) = this[k]?.jsonArray
}

/** Plain-text export with list markers. */
fun Note.asPlainText(): String = (if (title.isNotBlank()) title + "\n\n" else "") + doc.plainWithMarkers()

fun Note.asMarkdown(): String = (if (title.isNotBlank()) "# $title\n\n" else "") + Markdown.fromDoc(doc)
