// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import uk.jj.enotes.crypto.BadKeyException
import uk.jj.enotes.crypto.Crypto
import uk.jj.enotes.crypto.DeviceKey
import uk.jj.enotes.crypto.KdfParams
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import javax.crypto.Cipher

val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

private fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
private fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s)

@Serializable
data class VaultMeta(
    val version: Int = 1,
    val lockType: String = "password", // or "pin"
    val m: Int, val t: Int, val p: Int,
    val pwSalt: String,
    val pwWrap: String,
    val rcSalt: String,
    val rcWrap: String,
    val bioIv: String? = null,
    val bioWrap: String? = null,
    /** Public key for the wrong-try log (written while locked), and its private key locked by the master key. */
    val triesPub: String? = null,
    val triesPrivWrap: String? = null,
    val created: Long = System.currentTimeMillis(),
) {
    val kdf get() = KdfParams(m, t, p)
}

/** One wrong unlock try: when, how (password, PIN or recovery code), and the photo if one was taken. */
class WrongTry(val id: String, val time: Long, val method: String, val photo: ByteArray?)

/** Thrown before anything is replaced: some of what is in the backup cannot be opened. */
class DamagedBackup(val count: Int) : Exception("$count item${if (count == 1) "" else "s"} in this backup ${if (count == 1) "is" else "are"} damaged")

class Vault(private val dir: File, private val device: DeviceKey, private val kdf: KdfParams = KdfParams()) {
    /** Moves a folder. Replaced in tests to check what happens when the phone refuses. */
    internal var move: (File, File) -> Boolean = { a, b -> a.renameTo(b) }

    private val stageDir get() = File(dir.parentFile, dir.name + "-restore")
    private val oldDir get() = File(dir.parentFile, dir.name + "-old")

    init { finishInterrupted() }

    /**
     * Tidies up if the phone stopped in the middle of a restore. The new notebook only counts once its folder is in
     * place with its key file; until then the old one is put back.
     */
    private fun finishInterrupted() {
        if (oldDir.exists()) {
            if (exists()) erase(oldDir)
            else if (File(oldDir, "meta.json").exists()) { dir.deleteRecursively(); move(oldDir, dir) }
        }
        if (stageDir.exists()) stageDir.deleteRecursively()
    }

    private fun erase(d: File) = d.walkBottomUp().forEach { f ->
        if (f.isFile) runCatching { f.writeBytes(ByteArray(minOf(f.length(), 1L shl 20).toInt())) }
        f.delete()
    }

    private val metaFile get() = File(dir, "meta.json")
    private val notesDir get() = File(dir, "notes")
    private val foldersFile get() = File(dir, "folders.enc")
    private val stateFile get() = File(dir, "state.enc")

    fun exists(): Boolean = metaFile.exists()

    fun keyProtection(): String = runCatching { device.protection() }.getOrDefault("Unknown")
    fun noteFileCount(): Int = notesDir.listFiles()?.count { it.name.endsWith(".enc") } ?: 0

    fun meta(): VaultMeta = json.decodeFromString(metaFile.readText())

    private fun writeMeta(m: VaultMeta) = atomicWrite(metaFile, json.encodeToString(m).toByteArray())

    /** Makes a new empty vault. Returns the recovery code, which is shown once and never stored. */
    fun create(secret: CharArray, lockType: String): Pair<ByteArray, String> {
        dir.mkdirs(); notesDir.mkdirs()
        val mk = Crypto.random(32)
        val code = Crypto.newRecoveryCode()
        val pw = wrapWithSecret(mk, Crypto.utf8(secret), "pw")
        val rc = wrapWithSecret(mk, Crypto.normaliseRecoveryCode(code).toByteArray(), "rc")
        writeMeta(VaultMeta(lockType = lockType, m = kdf.memoryKiB, t = kdf.iterations, p = kdf.parallelism,
            pwSalt = b64(pw.first), pwWrap = b64(pw.second), rcSalt = b64(rc.first), rcWrap = b64(rc.second)))
        Store(dir, mk.copyOf()).apply { saveFolders(emptyList()); saveState(PrivateState()) }
        return mk to code
    }

    private fun wrapWithSecret(mk: ByteArray, secret: ByteArray, slot: String, params: KdfParams = kdf): Pair<ByteArray, ByteArray> {
        val salt = Crypto.random(16)
        val kek = Crypto.argon2id(secret, salt, params)
        Crypto.wipe(secret)
        val inner = Crypto.seal(kek, mk, "enotes-$slot".toByteArray())
        Crypto.wipe(kek)
        return salt to device.wrap(inner)
    }

    private fun unwrapWithSecret(secret: ByteArray, salt: String, wrap: String, slot: String, m: VaultMeta): ByteArray {
        val inner = try { device.unwrap(unb64(wrap)) } catch (e: Exception) { throw BadKeyException("Device key mismatch") }
        val kek = Crypto.argon2id(secret, unb64(salt), m.kdf)
        Crypto.wipe(secret)
        try { return Crypto.open(kek, inner, "enotes-$slot".toByteArray()) } finally { Crypto.wipe(kek) }
    }

    fun unlockWithPassword(secret: CharArray): ByteArray {
        val m = meta()
        return unwrapWithSecret(Crypto.utf8(secret), m.pwSalt, m.pwWrap, "pw", m)
    }

    fun unlockWithRecovery(code: String): ByteArray {
        val m = meta()
        return unwrapWithSecret(Crypto.normaliseRecoveryCode(code).toByteArray(), m.rcSalt, m.rcWrap, "rc", m)
    }

    fun changePassword(mk: ByteArray, newSecret: CharArray, lockType: String) {
        val pw = wrapWithSecret(mk, Crypto.utf8(newSecret), "pw")
        writeMeta(meta().copy(lockType = lockType, pwSalt = b64(pw.first), pwWrap = b64(pw.second)))
    }

    fun newRecoveryCode(mk: ByteArray): String {
        val code = Crypto.newRecoveryCode()
        val rc = wrapWithSecret(mk, Crypto.normaliseRecoveryCode(code).toByteArray(), "rc")
        writeMeta(meta().copy(rcSalt = b64(rc.first), rcWrap = b64(rc.second)))
        return code
    }

    // ---- Fingerprint ----
    fun hasBio(): Boolean = exists() && meta().bioWrap != null
    fun bioIv(): ByteArray? = meta().bioIv?.let { unb64(it) }

    fun enableBio(mk: ByteArray, authedEncryptCipher: Cipher) {
        val ct = authedEncryptCipher.doFinal(mk)
        writeMeta(meta().copy(bioIv = b64(authedEncryptCipher.iv), bioWrap = b64(ct)))
    }

    fun unlockWithBio(authedDecryptCipher: Cipher): ByteArray =
        try { authedDecryptCipher.doFinal(unb64(meta().bioWrap!!)) } catch (e: Exception) { throw BadKeyException() }

    fun disableBio() { if (exists()) writeMeta(meta().copy(bioIv = null, bioWrap = null)) }

    fun open(mk: ByteArray): Store = Store(dir, mk)

    // ---- Wrong-try log: written while locked, readable only once unlocked ----

    private val triesDir get() = File(dir, "tries")

    /** Makes the log's key pair the first time ENotes is unlocked (new notebooks, and notebooks from 1.0). */
    fun ensureTriesKey(mk: ByteArray) {
        val m = meta()
        if (m.triesPub != null && m.triesPrivWrap != null) return
        val (pub, priv) = uk.jj.enotes.crypto.SealedBox.newKeyPair()
        val k = Crypto.hkdf(mk, "tries")
        val wrap = Crypto.seal(k, priv, TRIES_AAD)
        Crypto.wipe(k); Crypto.wipe(priv)
        triesDir.listFiles()?.forEach { it.delete() } // anything left was locked to an older key
        writeMeta(m.copy(triesPub = b64(pub), triesPrivWrap = b64(wrap)))
    }

    /** Records one wrong try. Returns the entry's file so a photo can be added to it. */
    fun logWrongTry(method: String, photo: ByteArray? = null, time: Long = System.currentTimeMillis()): File? {
        val pub = runCatching { meta().triesPub }.getOrNull()?.let { unb64(it) } ?: return null
        return try {
            val bos = java.io.ByteArrayOutputStream()
            DataOutputStream(bos).use { it.writeLong(time); it.writeUTF(method); it.writeInt(photo?.size ?: 0); if (photo != null) it.write(photo) }
            val f = File(triesDir, "$time-${Crypto.random(4).joinToString("") { b -> "%02x".format(b) }}.bin")
            atomicWrite(f, uk.jj.enotes.crypto.SealedBox.seal(pub, bos.toByteArray()))
            triesDir.listFiles()?.sortedBy { it.name }?.let { all -> if (all.size > MAX_TRIES) all.take(all.size - MAX_TRIES).forEach { it.delete() } }
            f
        } catch (e: Exception) { null }
    }

    /** Replaces the entry just written for a wrong try with one that has the photo. */
    fun addPhotoToTry(entry: File?, method: String, photo: ByteArray) {
        val time = entry?.name?.substringBefore('-')?.toLongOrNull() ?: System.currentTimeMillis()
        if (logWrongTry(method, photo, time) != null) entry?.delete()
    }

    fun wrongTryCount(): Int = triesDir.listFiles()?.count { it.name.endsWith(".bin") } ?: 0

    fun readWrongTries(mk: ByteArray): List<WrongTry> {
        val m = meta()
        val pub = m.triesPub?.let { unb64(it) } ?: return emptyList()
        val k = Crypto.hkdf(mk, "tries")
        val priv = try { Crypto.open(k, unb64(m.triesPrivWrap ?: return emptyList()), TRIES_AAD) } catch (e: Exception) { return emptyList() } finally { Crypto.wipe(k) }
        val out = ArrayList<WrongTry>()
        triesDir.listFiles()?.filter { it.name.endsWith(".bin") }?.sortedByDescending { it.name }?.forEach { f ->
            val plain = uk.jj.enotes.crypto.SealedBox.open(priv, pub, f.readBytes()) ?: return@forEach
            runCatching {
                val d = DataInputStream(plain.inputStream())
                val time = d.readLong(); val method = d.readUTF(); val n = d.readInt()
                out += WrongTry(f.name, time, method, if (n > 0) ByteArray(n).also { d.readFully(it) } else null)
            }
        }
        Crypto.wipe(priv)
        return out
    }

    /** When each logged try happened. */
    fun wrongTryTimes(): List<Long> = triesDir.listFiles()?.filter { it.name.endsWith(".bin") }?.mapNotNull { it.name.substringBefore('-').toLongOrNull() } ?: emptyList()

    fun clearWrongTries() { triesDir.listFiles()?.forEach { runCatching { it.writeBytes(ByteArray(it.length().toInt())) }; it.delete() } }

    /** Deletes every note and key. Cannot be undone. */
    fun wipe() {
        listOf(dir, stageDir, oldDir).forEach { erase(it) }
        device.delete()
    }

    // ---- Backup ----

    /** Writes an encrypted backup that opens with [password] on any phone. Attachments are streamed, so size is no problem. */
    fun writeBackup(store: Store, password: CharArray, out: OutputStream) {
        val salt = Crypto.random(16)
        val kek = Crypto.argon2id(Crypto.utf8(password), salt, kdf)
        val mkWrap = Crypto.seal(kek, store.mk, BACKUP_AAD)
        Crypto.wipe(kek)
        val header = BackupHeader(v = 2, lockType = meta().lockType, m = kdf.memoryKiB, t = kdf.iterations, p = kdf.parallelism, salt = b64(salt), mkWrap = b64(mkWrap))
        val blobFiles = (File(dir, "blobs").listFiles() ?: emptyArray()).filter { it.name.endsWith(".enc") }
        val payload = BackupPayload(
            notes = (notesDir.listFiles() ?: emptyArray()).filter { it.name.endsWith(".enc") }
                .associate { it.name.removeSuffix(".enc") to b64(it.readBytes()) },
            folders = if (foldersFile.exists()) b64(foldersFile.readBytes()) else null,
            state = if (stateFile.exists()) b64(stateFile.readBytes()) else null,
            blobs = blobFiles.associate { it.name.removeSuffix(".enc") to it.length() },
            versions = (File(dir, "versions").listFiles() ?: emptyArray()).filter { it.name.endsWith(".enc") }
                .associate { it.name.removeSuffix(".enc") to b64(it.readBytes()) },
        )
        val sealed = Crypto.seal(Crypto.hkdf(store.mk, "backup"), json.encodeToString(payload).toByteArray(), BACKUP_AAD)
        val d = DataOutputStream(out)
        d.write(MAGIC)
        val h = json.encodeToString(header).toByteArray()
        d.writeInt(h.size); d.write(h)
        d.writeInt(sealed.size); d.write(sealed)
        // Attachment files are already encrypted; they are copied as they are.
        blobFiles.forEach { f ->
            d.writeUTF(f.name.removeSuffix(".enc")); d.writeLong(f.length())
            f.inputStream().use { it.copyTo(d, 1 shl 17) }
        }
        d.writeUTF("")
        d.flush()
    }

    /** Opens a backup in memory only, to check the password before anything is replaced. */
    fun checkBackup(input: InputStream, password: CharArray) {
        val (header, sealed) = readBackup(input)
        val kek = Crypto.argon2id(Crypto.utf8(password), unb64(header.salt), header.kdf())
        val mk = try { Crypto.open(kek, unb64(header.mkWrap), BACKUP_AAD) } finally { Crypto.wipe(kek) }
        try { Crypto.open(Crypto.hkdf(mk, "backup"), sealed, BACKUP_AAD) } finally { Crypto.wipe(mk) }
    }

    /**
     * Replaces this phone's notes with a backup. Everything is unpacked and checked in a separate folder first and only
     * swapped in once it is complete, so a wrong password or a damaged file leaves the current notes untouched.
     * [check] is called along the way and may throw to stop; after [onCommit] it is not called again.
     * With [skipDamaged], anything in the backup that cannot be opened is left out instead of stopping the restore.
     * Returns the master key and a new recovery code.
     */
    fun restoreBackup(input: InputStream, password: CharArray, skipDamaged: Boolean = false, check: () -> Unit = {}, onCommit: () -> Unit = {}): Restored {
        val d = DataInputStream(input.buffered(1 shl 17))
        val (header, sealed) = readBackup(d)
        val lockType = header.lockType
        val kek = Crypto.argon2id(Crypto.utf8(password), unb64(header.salt), header.kdf())
        val mk = try { Crypto.open(kek, unb64(header.mkWrap), BACKUP_AAD) } finally { Crypto.wipe(kek) }
        val payload = json.decodeFromString<BackupPayload>(String(Crypto.open(Crypto.hkdf(mk, "backup"), sealed, BACKUP_AAD)))
        val stage = stageDir
        val code: String
        stage.deleteRecursively()
        try {
            check()
            val sNotes = File(stage, "notes").apply { mkdirs() }
            val sBlobs = File(stage, "blobs").apply { mkdirs() }
            payload.notes.forEach { (id, data) -> atomicWrite(File(sNotes, "${safeId(id)}.enc"), unb64(data)) }
            payload.folders?.let { atomicWrite(File(stage, "folders.enc"), unb64(it)) }
            payload.state?.let { atomicWrite(File(stage, "state.enc"), unb64(it)) }
            val sVersions = File(stage, "versions").apply { mkdirs() }
            payload.versions.forEach { (id, data) -> atomicWrite(File(sVersions, "${safeId(id)}.enc"), unb64(data)) }
            if (header.v >= 2) {
                while (true) {
                    val id = d.readUTF()
                    if (id.isEmpty()) break
                    check()
                    val len = d.readLong()
                    require(len in 0..(8L shl 30)) { "Damaged backup file" }
                    File(sBlobs, "${safeId(id)}.enc").outputStream().buffered(1 shl 17).use { out ->
                        val buf = ByteArray(1 shl 17); var left = len
                        while (left > 0) { val r = d.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (r < 0) throw java.io.EOFException("Backup file is cut short"); out.write(buf, 0, r); left -= r }
                    }
                }
                payload.blobs.forEach { (id, len) ->
                    val f = File(sBlobs, "${safeId(id)}.enc")
                    require(f.exists() && f.length() == len) { "The backup file is incomplete" }
                }
            }
            // Check that everything opens before swapping anything.
            val s = Store(stage, mk.copyOf())
            var damaged = 0
            fun drop(f: File) { damaged++; f.delete() }
            s.load().damaged.forEach { drop(it) }
            runCatching { s.loadFolders() }.onFailure { drop(File(stage, "folders.enc")) }
            runCatching { s.loadState() }.onFailure { drop(File(stage, "state.enc")) }
            s.versionFiles().forEach { (id, f) -> check(); if (!s.versionsOpen(id)) drop(f) }
            s.blobIds().forEach { id -> check(); if (!s.blobOpens(id)) drop(File(sBlobs, "$id.enc")) }
            s.close()
            if (damaged > 0 && !skipDamaged) throw DamagedBackup(damaged)
            // The new key file goes in with everything else, so the swap below is all or nothing.
            code = Crypto.newRecoveryCode()
            val pw = wrapWithSecret(mk, Crypto.utf8(password), "pw")
            val rc = wrapWithSecret(mk, Crypto.normaliseRecoveryCode(code).toByteArray(), "rc")
            atomicWrite(File(stage, "meta.json"), json.encodeToString(VaultMeta(lockType = lockType, m = kdf.memoryKiB, t = kdf.iterations, p = kdf.parallelism,
                pwSalt = b64(pw.first), pwWrap = b64(pw.second), rcSalt = b64(rc.first), rcWrap = b64(rc.second))).toByteArray())
            check()
        } catch (e: Throwable) {
            stage.deleteRecursively(); Crypto.wipe(mk); throw e
        }
        onCommit()
        val old = oldDir
        val hadNotes = dir.exists()
        old.deleteRecursively()
        if (hadNotes && !move(dir, old)) {
            stage.deleteRecursively(); Crypto.wipe(mk)
            throw java.io.IOException("the phone would not let ENotes swap the notebook. Your notes have not been changed")
        }
        if (!move(stage, dir)) {
            if (hadNotes) move(old, dir)
            stage.deleteRecursively(); Crypto.wipe(mk)
            throw java.io.IOException("the phone would not let ENotes swap the notebook. Your notes have been put back as they were")
        }
        erase(old)
        return Restored(mk, code, header.created)
    }

    /** The master key, the new recovery code, and when the backup was made. */
    class Restored(val mk: ByteArray, val code: String, val made: Long)

    companion object {
        private val TRIES_AAD = "enotes-tries-key".toByteArray()
        const val MAX_TRIES = 100
        private val MAGIC = "ENOTESBK".toByteArray()
        private val BACKUP_AAD = "enotes-backup-v1".toByteArray()

        fun readBackup(input: InputStream): Pair<BackupHeader, ByteArray> {
            val d = input as? DataInputStream ?: DataInputStream(input)
            val magic = ByteArray(MAGIC.size); d.readFully(magic)
            if (!magic.contentEquals(MAGIC)) throw IllegalArgumentException("This is not an ENotes backup file")
            val hl = d.readInt(); require(hl in 1..100_000)
            val h = ByteArray(hl); d.readFully(h)
            val sl = d.readInt(); require(sl in 1..(1 shl 30))
            val s = ByteArray(sl); d.readFully(s)
            return json.decodeFromString<BackupHeader>(String(h)) to s
        }

        fun safeId(id: String): String = id.filter { it.isLetterOrDigit() || it == '-' }.take(64)
    }
}

@Serializable
data class BackupHeader(val v: Int = 1, val lockType: String = "password", val m: Int, val t: Int, val p: Int, val salt: String, val mkWrap: String, val created: Long = System.currentTimeMillis()) {
    fun kdf() = safeKdf(m, t, p)
}

/** Settings read from a file. A damaged or hostile file must not be able to ask for gigabytes of memory. */
fun safeKdf(m: Int, t: Int, p: Int): KdfParams {
    require(m in 8..(1 shl 19) && t in 1..64 && p in 1..16) { "Damaged file" }
    return KdfParams(m, t, p)
}

@Serializable
data class BackupPayload(val notes: Map<String, String>, val folders: String? = null, val state: String? = null, val blobs: Map<String, Long> = emptyMap(), val versions: Map<String, String> = emptyMap())

/** The unlocked vault: every read and write goes through here, encrypted with keys made from the master key. */
class Store(private val dir: File, internal val mk: ByteArray) {
    private val noteKey = Crypto.hkdf(mk, "notes")
    private val metaKey = Crypto.hkdf(mk, "meta")
    private val notesDir = File(dir, "notes").apply { mkdirs() }

    /** The notes that open, and the files that don't. */
    class Loaded(val notes: List<Note>, val damaged: List<File>)

    /** Opens every note on its own, so one damaged file never hides the others. Damaged files are left where they are. */
    fun load(): Loaded {
        val good = ArrayList<Note>(); val bad = ArrayList<File>()
        (notesDir.listFiles() ?: emptyArray()).filter { it.name.endsWith(".enc") }.forEach { f ->
            val id = f.name.removeSuffix(".enc")
            try { good += json.decodeFromString<Note>(String(Crypto.open(noteKey, f.readBytes(), id.toByteArray()))) } catch (e: Exception) { bad += f }
        }
        return Loaded(good, bad)
    }

    /** Puts an unreadable file to one side, so saving a new one never overwrites it. */
    fun setAside(name: String) { val f = File(dir, name); if (f.exists()) f.renameTo(File(dir, "$name.damaged")) }

    /** True if the folder list was damaged, so some notes may have lost the folder whose lock covered them. */
    fun foldersLost(): Boolean = File(dir, "folders.enc.damaged").exists()

    fun save(note: Note) {
        val id = Vault.safeId(note.id)
        atomicWrite(File(notesDir, "$id.enc"), Crypto.seal(noteKey, json.encodeToString(note).toByteArray(), id.toByteArray()))
    }

    fun deleteForever(id: String) {
        val f = File(notesDir, "${Vault.safeId(id)}.enc")
        if (f.exists()) { runCatching { f.writeBytes(ByteArray(f.length().toInt())) }; f.delete() }
    }

    fun loadFolders(): List<Folder> {
        val f = File(dir, "folders.enc"); if (!f.exists()) return emptyList()
        return json.decodeFromString(String(Crypto.open(metaKey, f.readBytes(), "folders".toByteArray())))
    }

    fun saveFolders(list: List<Folder>) =
        atomicWrite(File(dir, "folders.enc"), Crypto.seal(metaKey, json.encodeToString(list).toByteArray(), "folders".toByteArray()))

    fun loadState(): PrivateState {
        val f = File(dir, "state.enc"); if (!f.exists()) return PrivateState()
        return json.decodeFromString(String(Crypto.open(metaKey, f.readBytes(), "state".toByteArray())))
    }

    fun saveState(s: PrivateState) =
        atomicWrite(File(dir, "state.enc"), Crypto.seal(metaKey, json.encodeToString(s).toByteArray(), "state".toByteArray()))

    // ---- Attachments: each is its own file, encrypted in 64 KiB pieces ----
    private val blobKey = Crypto.hkdf(mk, "blobs")
    private val blobsDir = File(dir, "blobs").apply { mkdirs() }
    private fun blobFile(id: String) = File(blobsDir, "${Vault.safeId(id)}.enc")

    fun hasBlob(id: String) = blobFile(id).exists()

    /** Encrypts [input] into the attachment file [id]. Returns the plain size. */
    fun putBlob(id: String, input: java.io.InputStream): Long = writeBlob(id) { input.copyTo(it, 1 shl 16) }

    /** Encrypts whatever [block] writes into the attachment file [id]. The old file stays until the new one is complete. */
    fun writeBlob(id: String, block: (java.io.OutputStream) -> Unit): Long {
        var n = 0L
        atomicWrite(blobFile(id)) { raw ->
            val out = raw.buffered(1 shl 17)
            val sealer = uk.jj.enotes.crypto.BlobCrypto.Sealer(blobKey, Vault.safeId(id), out)
            block(sealer); sealer.finish(); out.flush(); n = sealer.total
        }
        return n
    }

    /** Size of the encrypted file, which is the same for the same content under any key. */
    fun sealedSize(id: String): Long = blobFile(id).length()

    fun blobOpens(id: String): Boolean = runCatching { readBlobTo(id, NoOutput) }.isSuccess

    fun putBlobBytes(id: String, bytes: ByteArray): Long = putBlob(id, bytes.inputStream())

    fun readBlobTo(id: String, out: java.io.OutputStream) =
        blobFile(id).inputStream().buffered(1 shl 17).use { uk.jj.enotes.crypto.BlobCrypto.decrypt(blobKey, Vault.safeId(id), it, out) }

    fun readBlob(id: String): ByteArray = java.io.ByteArrayOutputStream().also { readBlobTo(id, it) }.toByteArray()

    fun deleteBlob(id: String) {
        val f = blobFile(id)
        if (f.exists()) { runCatching { f.writeBytes(ByteArray(minOf(f.length(), 1L shl 20).toInt())) }; f.delete() }
    }

    fun blobIds(): List<String> = (blobsDir.listFiles() ?: emptyArray()).filter { it.name.endsWith(".enc") }.map { it.name.removeSuffix(".enc") }

    // ---- Version history: one encrypted file per note ----
    private val versionKey = Crypto.hkdf(mk, "versions")
    private val versionsDir = File(dir, "versions").apply { mkdirs() }
    private fun versionFile(id: String) = File(versionsDir, "${Vault.safeId(id)}.enc")

    fun versionFiles(): Map<String, File> = (versionsDir.listFiles() ?: emptyArray()).filter { it.name.endsWith(".enc") }.associateBy { it.name.removeSuffix(".enc") }

    fun versionsOpen(id: String): Boolean = runCatching {
        json.decodeFromString<List<NoteVersion>>(String(Crypto.open(versionKey, versionFile(id).readBytes(), id.toByteArray())))
    }.isSuccess

    fun loadVersions(id: String): List<NoteVersion> {
        val f = versionFile(id); if (!f.exists()) return emptyList()
        return runCatching { json.decodeFromString<List<NoteVersion>>(String(Crypto.open(versionKey, f.readBytes(), id.toByteArray()))) }.getOrDefault(emptyList())
    }

    fun saveVersions(id: String, list: List<NoteVersion>) =
        atomicWrite(versionFile(id), Crypto.seal(versionKey, json.encodeToString(list).toByteArray(), id.toByteArray()))

    fun deleteVersions(id: String) { versionFile(id).let { if (it.exists()) { runCatching { it.writeBytes(ByteArray(it.length().toInt())) }; it.delete() } } }

    fun close() { Crypto.wipe(mk); Crypto.wipe(noteKey); Crypto.wipe(metaKey); Crypto.wipe(blobKey); Crypto.wipe(versionKey) }
}

private object NoOutput : java.io.OutputStream() {
    override fun write(b: Int) {}
    override fun write(b: ByteArray, off: Int, len: Int) {}
}

fun atomicWrite(target: File, data: ByteArray) = atomicWrite(target) { it.write(data) }

/** Writes beside [target] and swaps it in when complete. If anything goes wrong it throws, and the old file is still there. */
fun atomicWrite(target: File, block: (java.io.OutputStream) -> Unit) {
    target.parentFile?.mkdirs()
    val tmp = File(target.parentFile, target.name + ".tmp")
    try {
        tmp.outputStream().use { block(it); it.flush(); it.fd.sync() }
        if (!tmp.renameTo(target)) throw java.io.IOException("Could not save ${target.name}")
    } catch (e: Throwable) { tmp.delete(); throw e }
}
