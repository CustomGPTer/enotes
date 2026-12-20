// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.data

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

    suspend fun write(model: AppModel, note: Note, password: CharArray, out: OutputStream, kdf: KdfParams = KdfParams()) {
        val salt = Crypto.random(16)
        val key = Crypto.argon2id(Crypto.utf8(password), salt, kdf)
        try {
            val d = DataOutputStream(out)
            d.write(MAGIC)
            val h = json.encodeToString(Header(m = kdf.memoryKiB, t = kdf.iterations, p = kdf.parallelism, salt = Base64.getEncoder().encodeToString(salt))).toByteArray()
            d.writeInt(h.size); d.write(h)
            val clean = note.copy(folderId = null, locked = false, reminderAt = null, repeat = 0, pinned = false, deletedAt = null)
            val sealed = Crypto.seal(Crypto.hkdf(key, "note"), json.encodeToString(Bundle(clean)).toByteArray(), MAGIC)
            d.writeInt(sealed.size); d.write(sealed)
            val blobKey = Crypto.hkdf(key, "blobs")
            for (a in note.attachments) for (id in AppModel.blobFiles(a.id)) {
                if (!model.hasBlob(id)) continue
                val plain = model.readBlob(id)
                val enc = ByteArrayOutputStream().also { BlobCrypto.encrypt(blobKey, id, plain.inputStream(), it) }.toByteArray()
                plain.fill(0)
                d.writeUTF(id); d.writeInt(enc.size); d.write(enc)
            }
            d.writeUTF("")
            d.flush()
        } finally { Crypto.wipe(key) }
    }

    /** Reads a .enote file into this notebook as a new note. Throws BadKeyException for a wrong password. */
    suspend fun read(model: AppModel, input: InputStream, password: CharArray): Note {
        val d = DataInputStream(input.buffered())
        val magic = ByteArray(MAGIC.size); d.readFully(magic)
        require(magic.contentEquals(MAGIC)) { "This is not an ENotes note file" }
        val h = ByteArray(d.readInt().also { require(it in 1..10_000) }); d.readFully(h)
        val header = json.decodeFromString<Header>(String(h))
        val key = Crypto.argon2id(Crypto.utf8(password), Base64.getDecoder().decode(header.salt), KdfParams(header.m, header.t, header.p))
        try {
            val sealed = ByteArray(d.readInt().also { require(it in 1..(256 shl 20)) }); d.readFully(sealed)
            val bundle = json.decodeFromString<Bundle>(String(Crypto.open(Crypto.hkdf(key, "note"), sealed, MAGIC)))
            val blobKey = Crypto.hkdf(key, "blobs")
            // New ids so the note can never clash with one already here.
            val map = bundle.note.attachments.associate { it.id to newId() }
            fun mapped(old: String): String { for ((o, n) in map) { if (old == o) return n; if (old.startsWith("$o-")) return n + old.removePrefix(o) }; return newId() }
            while (true) {
                val id = d.readUTF(); if (id.isEmpty()) break
                val enc = ByteArray(d.readInt().also { require(it in 0..(1 shl 30)) }); d.readFully(enc)
                var plain = ByteArrayOutputStream().also { BlobCrypto.decrypt(blobKey, id, enc.inputStream(), it) }.toByteArray()
                // Drawings point at their marked-up photo by id; point them at the new one.
                val att = bundle.note.attachments.firstOrNull { it.id == id }
                if (att?.type == AttKind.Drawing) map.forEach { (o, n) -> plain = String(plain).replace("\"$o-bg\"", "\"$n-bg\"").toByteArray() }
                model.putBlobBytes(mapped(id), plain)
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
            return note
        } finally { Crypto.wipe(key) }
    }
}

/** Notes from other apps. */
object Importers {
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

    data class KeepNote(val note: Note, val images: List<Pair<String, ByteArray>>)

    private val KEEP_COLOURS = mapOf("YELLOW" to 1, "RED" to 2, "ORANGE" to 2, "GREEN" to 3, "TEAL" to 3, "BLUE" to 4, "CERULEAN" to 4, "PURPLE" to 5, "PINK" to 6, "GRAY" to 7, "BROWN" to 7)

    /** Google Keep notes from a Google Takeout zip. Bins are skipped; archived notes get the tag "archived". */
    fun fromKeepTakeout(zip: InputStream): List<KeepNote> {
        val jsons = mutableListOf<String>()
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(zip).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (!e.isDirectory) {
                    val name = e.name.substringAfterLast('/')
                    val bytes = z.readBytes()
                    if (name.endsWith(".json", true)) jsons += String(bytes) else files[name] = bytes
                }
                e = z.nextEntry
            }
        }
        return jsons.mapNotNull { raw ->
            val o = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return@mapNotNull null
            if (!o.containsKey("textContent") && !o.containsKey("listContent") && !o.containsKey("title")) return@mapNotNull null
            if (o.bool("isTrashed")) return@mapNotNull null
            val title = o.str("title") ?: ""
            val spans = mutableListOf<SpanRec>()
            val text = StringBuilder(o.str("textContent") ?: "")
            (o["listContent"] as? JsonArray)?.forEach { item ->
                val io = item.jsonObject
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
                val path = a.jsonObject.str("filePath") ?: return@mapNotNull null
                val mime = a.jsonObject.str("mimetype") ?: ""
                if (!mime.startsWith("image/")) return@mapNotNull null
                files[path]?.let { mime to it } ?: files.entries.firstOrNull { it.key.startsWith(path.substringBeforeLast('.')) }?.let { mime to it.value }
            } ?: emptyList()
            KeepNote(
                Note(title = title, doc = RichDoc(text.toString(), spans.map { if (it.e > len) it.copy(e = len) else it }), tags = tags.map { it.replace(' ', '-') },
                    pinned = o.bool("isPinned"), colour = NOTE_COLOURS.getOrElse(colourIdx) { 0 },
                    created = if (created > 0) created else System.currentTimeMillis(), modified = if (edited > 0) edited else System.currentTimeMillis()),
                images,
            )
        }
    }

    private fun JsonObject.str(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.bool(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true
    @Suppress("unused") private fun JsonObject.arr(k: String) = this[k]?.jsonArray
}

/** Plain-text export with list markers. */
fun Note.asPlainText(): String = (if (title.isNotBlank()) title + "\n\n" else "") + doc.plainWithMarkers()

fun Note.asMarkdown(): String = (if (title.isNotBlank()) "# $title\n\n" else "") + Markdown.fromDoc(doc)
