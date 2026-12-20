// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.enotes.crypto.BadKeyException
import uk.jj.enotes.crypto.Crypto
import uk.jj.enotes.security.Guard
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.Cipher

enum class LockState { NoVault, Locked, Unlocked }

/** Something to do as soon as ENotes is unlocked (from a reminder, the widget, the quick tile or Share). */
sealed interface PendingAction {
    data class OpenNote(val id: String) : PendingAction
    data class NewNote(val kind: String) : PendingAction // blank, checklist, voice, scan, photo
    data class Share(val subject: String?, val text: String?, val uris: List<android.net.Uri>) : PendingAction
}

/** Sets and clears reminder alarms. Only the note's id and time leave the encrypted store. */
interface ReminderScheduler {
    fun schedule(noteId: String, at: Long, repeat: Int)
    fun cancel(noteId: String)
}

sealed interface UnlockResult {
    data object Ok : UnlockResult
    data class Wrong(val failures: Int, val waitMs: Long) : UnlockResult
    data class Wait(val waitMs: Long) : UnlockResult
    data object Wiped : UnlockResult
    data class Error(val message: String) : UnlockResult
}

/** Everything the screens need, in one place. Holds the master key only while unlocked. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppModel(
    val vault: Vault,
    val guard: Guard,
    val settings: SettingsStore,
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {
    private val writer = io.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + writer)

    private val _lock = MutableStateFlow(if (vault.exists()) LockState.Locked else LockState.NoVault)
    val lockState: StateFlow<LockState> = _lock

    private var store: Store? = null
    var reminders: ReminderScheduler? = null
    val pending = MutableStateFlow<PendingAction?>(null)
    /** Something the next opened editor should start straight away ("voice"). */
    var editorStart: String? = null
    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    val notes: StateFlow<List<Note>> = _notes
    private val _folders = MutableStateFlow<List<Folder>>(emptyList())
    val folders: StateFlow<List<Folder>> = _folders
    private val _state = MutableStateFlow(PrivateState())
    val privateState: StateFlow<PrivateState> = _state

    /** Notes and folders with their own lock that were opened since the last unlock. */
    private val _opened = MutableStateFlow<Set<String>>(emptySet())
    val openedLocked: StateFlow<Set<String>> = _opened

    val lockType: String get() = if (vault.exists()) vault.meta().lockType else "password"

    // ---------- Setup and unlock ----------

    suspend fun createVault(secret: CharArray, lockType: String): String = withContext(writer) {
        val (mk, code) = vault.create(secret, lockType)
        Crypto.wipe(secret)
        guard.recordSuccess(byPassword = true)
        openStore(mk)
        code
    }

    suspend fun unlockWithPassword(secret: CharArray): UnlockResult = withContext(io) {
        guard.waitRemaining().let { if (it > 0) return@withContext UnlockResult.Wait(it) }
        try {
            val mk = vault.unlockWithPassword(secret)
            guard.recordSuccess(byPassword = true)
            openStore(mk)
            UnlockResult.Ok
        } catch (e: BadKeyException) {
            failed(if (lockType == "pin") "PIN" else "Password")
        } catch (e: Exception) {
            UnlockResult.Error(e.message ?: "Could not open your notes")
        } finally { Crypto.wipe(secret) }
    }

    suspend fun unlockWithRecovery(code: String): UnlockResult = withContext(io) {
        guard.waitRemaining().let { if (it > 0) return@withContext UnlockResult.Wait(it) }
        try {
            val mk = vault.unlockWithRecovery(code)
            guard.recordSuccess(byPassword = true)
            openStore(mk)
            UnlockResult.Ok
        } catch (e: BadKeyException) { failed("Recovery code") }
    }

    suspend fun unlockWithBio(cipher: Cipher): UnlockResult = withContext(io) {
        try {
            val mk = vault.unlockWithBio(cipher)
            guard.recordSuccess(byPassword = false)
            openStore(mk)
            UnlockResult.Ok
        } catch (e: Exception) { UnlockResult.Error("Fingerprint key no longer works. Use your password.") }
    }

    /**
     * Takes a front-camera photo and hands back the JPEG. Set by the screen while it is showing, because the camera
     * needs it; null in tests and while ENotes is in the background.
     */
    @Volatile var tryCamera: (((ByteArray) -> Unit) -> Unit)? = null

    private fun failed(method: String): UnlockResult {
        val wipe = guard.recordFailure(settings.value.wipeAfterFails)
        if (wipe) { wipeEverything(); return UnlockResult.Wiped }
        val entry = vault.logWrongTry(method)
        if (settings.value.tryPhoto) tryCamera?.invoke { jpeg -> scope.launch { runCatching { vault.addPhotoToTry(entry, method, jpeg) } } }
        return UnlockResult.Wrong(guard.failures, guard.waitRemaining())
    }

    /** Wrong tries since ENotes was set up (up to the last 100), newest first. Only readable while unlocked. */
    suspend fun wrongTries(): List<uk.jj.enotes.data.WrongTry> = withContext(writer) { store?.let { vault.readWrongTries(it.mk) } ?: emptyList() }
    fun wrongTryCount(): Int = vault.wrongTryCount()
    fun clearWrongTries() { vault.clearWrongTries(); settings.update { it.copy(seenTries = 0) } }
    fun markTriesSeen() = settings.update { it.copy(seenTries = vault.wrongTryCount()) }

    /** Checks the password without changing anything (for backup, password change, locked notes). */
    suspend fun verifyPassword(secret: CharArray): Boolean = withContext(io) {
        try { Crypto.wipe(vault.unlockWithPassword(secret)); true } catch (e: Exception) { false } finally { Crypto.wipe(secret) }
    }

    private fun openStore(mk: ByteArray) {
        runCatching { vault.ensureTriesKey(mk) }
        val s = vault.open(mk)
        store = s
        val all = s.loadAll()
        // Empty the recycle bin of anything older than 30 days.
        val cutoff = System.currentTimeMillis() - BIN_DAYS * 86_400_000L
        val (expired, keep) = all.partition { it.deletedAt != null && it.deletedAt < cutoff }
        expired.forEach { n -> s.deleteForever(n.id); n.attachments.forEach { a -> blobFiles(a.id).forEach(s::deleteBlob) } }
        _notes.value = keep
        // Remove attachment files that no note points to any more.
        val wanted = keep.flatMap { n -> n.attachments.flatMap { blobFiles(it.id) } }.map { Vault.safeId(it) }.toSet()
        s.blobIds().filter { it !in wanted }.forEach { s.deleteBlob(it) }
        _folders.value = s.loadFolders()
        _state.value = s.loadState()
        _opened.value = emptySet()
        _lock.value = LockState.Unlocked
        keep.forEach { syncReminder(it) }
    }

    private val beforeLock = mutableSetOf<() -> Unit>()
    /** Clears decrypted pictures from memory and temporary files once locked. */
    val onLocked = mutableListOf<() -> Unit>()

    /** Screens with unsaved work register here so nothing is lost when ENotes locks itself. */
    fun onBeforeLock(f: () -> Unit): () -> Unit { beforeLock += f; return { beforeLock -= f } }

    fun lock() {
        if (_lock.value != LockState.Unlocked) return
        beforeLock.toList().forEach { runCatching { it() } }
        val s = store
        store = null
        _notes.value = emptyList(); _folders.value = emptyList(); _state.value = PrivateState()
        _opened.value = emptySet()
        _lock.value = LockState.Locked
        // Close (and wipe the keys) only after every queued save has been written.
        s?.let { st -> scope.launch { st.close() } }
        onLocked.forEach { runCatching { it() } }
    }

    fun markOpened(id: String) { _opened.value = _opened.value + id }

    fun wipeEverything() {
        val s = store
        store = null
        _notes.value = emptyList(); _folders.value = emptyList(); _state.value = PrivateState()
        guard.reset()
        settings.clear()
        uk.jj.enotes.crypto.BioKey.delete()
        // Runs after any queued saves, so nothing is written back after the wipe.
        kotlinx.coroutines.runBlocking(writer) { s?.close(); vault.wipe() }
        _lock.value = LockState.NoVault
    }

    // ---------- Password, recovery code, fingerprint ----------

    suspend fun changePassword(current: CharArray, new: CharArray, lockType: String): Boolean = withContext(writer) {
        val s = store ?: return@withContext false
        if (!runCatching { Crypto.wipe(vault.unlockWithPassword(current)) }.isSuccess) { Crypto.wipe(new); return@withContext false }
        vault.changePassword(s.mk, new, lockType)
        Crypto.wipe(new)
        true
    }

    /** Only straight after opening with the recovery code: sets a new password without the old one. */
    suspend fun setPasswordAfterRecovery(new: CharArray, lockType: String) = withContext(writer) {
        vault.changePassword(store!!.mk, new, lockType); Crypto.wipe(new)
    }

    suspend fun newRecoveryCode(): String = withContext(writer) { vault.newRecoveryCode(store!!.mk) }

    fun enableBio(authedCipher: Cipher) {
        vault.enableBio(store!!.mk, authedCipher)
        settings.update { it.copy(bioEnabled = true) }
    }

    fun disableBio() {
        vault.disableBio(); uk.jj.enotes.crypto.BioKey.delete()
        settings.update { it.copy(bioEnabled = false) }
    }

    // ---------- Notes ----------

    fun note(id: String): Note? = _notes.value.firstOrNull { it.id == id }

    fun upsert(note: Note) {
        if (_lock.value != LockState.Unlocked) return
        val old = note(note.id)
        if (old != null) maybeKeepVersion(old, note)
        if ((old == null && note.reminderAt != null) || (old != null && (old.reminderAt != note.reminderAt || old.repeat != note.repeat || old.isDeleted != note.isDeleted))) syncReminder(note)
        val list = _notes.value.toMutableList()
        val i = list.indexOfFirst { it.id == note.id }
        if (i >= 0) list[i] = note else list.add(note)
        _notes.value = list
        val s = store ?: return
        scope.launch { s.save(note) }
    }

    fun update(id: String, f: (Note) -> Note) { note(id)?.let { upsert(f(it)) } }

    /** Saves edits; drops the note if the user left it empty. */
    fun saveFromEditor(note: Note) {
        if (note.isEmpty) { removeForever(note.id); return }
        upsert(note)
    }

    fun moveToBin(ids: Collection<String>) {
        val now = System.currentTimeMillis()
        ids.forEach { id -> update(id) { it.copy(deletedAt = now, pinned = false) } }
    }

    fun restore(ids: Collection<String>) = ids.forEach { id -> update(id) { it.copy(deletedAt = null) } }

    fun removeForever(id: String) {
        if (_lock.value != LockState.Unlocked) return
        val n = note(id)
        _notes.value = _notes.value.filterNot { it.id == id }
        reminders?.cancel(id)
        val s = store ?: return
        scope.launch { s.deleteForever(id); s.deleteVersions(id); n?.attachments?.forEach { a -> blobFiles(a.id).forEach(s::deleteBlob) } }
    }

    // ---------- Reminders ----------

    private fun syncReminder(n: Note) {
        val r = reminders ?: return
        val at = n.reminderAt
        if (at == null || n.isDeleted) r.cancel(n.id) else r.schedule(n.id, at, n.repeat)
    }

    /** After a reminder goes off: moves a repeating one on, or clears a one-off. */
    fun reminderFired(id: String) {
        val n = note(id) ?: return
        val at = n.reminderAt ?: return
        if (at > System.currentTimeMillis()) return
        upsert(n.copy(reminderAt = nextRepeat(at, n.repeat)))
    }

    // ---------- Version history ----------

    private val lastVersionAt = mutableMapOf<String, Long>()

    /** Keeps the old content as a version when a note changes after 10 minutes without a saved version. */
    private fun maybeKeepVersion(old: Note, new: Note, force: Boolean = false) {
        if (old.isEmpty || (old.title == new.title && old.doc == new.doc)) return
        val now = System.currentTimeMillis()
        val last = lastVersionAt[old.id]
        if (!force && last != null && now - last < VERSION_GAP) return
        lastVersionAt[old.id] = now
        val s = store ?: return
        scope.launch {
            val list = s.loadVersions(old.id)
            val prev = list.lastOrNull()
            if (!force && prev != null && now - prev.t < VERSION_GAP && last == null) return@launch
            if (prev != null && prev.title == old.title && prev.doc == old.doc) return@launch
            s.saveVersions(old.id, (list + NoteVersion(old.modified, old.title, old.doc)).takeLast(MAX_VERSIONS))
        }
    }

    suspend fun versions(id: String): List<NoteVersion> = withContext(writer) { store?.loadVersions(id) ?: emptyList() }

    /** Brings back an old version. What is there now is kept as a version first. */
    fun restoreVersion(id: String, v: NoteVersion) {
        val cur = note(id) ?: return
        maybeKeepVersion(cur, cur.copy(title = v.title + " "), force = true)
        val known = cur.attachments.map { it.id }.toSet()
        var doc = v.doc
        doc.attachmentIds.filter { it !in known }.forEach { doc = doc.withoutAttachment(it) }
        lastVersionAt[id] = System.currentTimeMillis()
        val list = _notes.value.toMutableList()
        val updated = cur.copy(title = v.title, doc = doc, modified = System.currentTimeMillis())
        list[list.indexOfFirst { it.id == id }] = updated
        _notes.value = list
        val s = store ?: return
        scope.launch { s.save(updated) }
    }

    // ---------- Templates ----------

    fun saveTemplate(t: Template) = saveState(_state.value.copy(templates = _state.value.templates.filterNot { it.id == t.id } + t))
    fun deleteTemplate(id: String) = saveState(_state.value.copy(templates = _state.value.templates.filterNot { it.id == id }))

    /** Notes that link to this one. */
    fun backlinks(id: String): List<Note> = _notes.value.filter { !it.isDeleted && it.id != id && it.doc.spans.any { s -> s.k == "lnk" && s.v == id } }

    // ---------- Attachments ----------

    /** Encrypts [input] as a new attachment file. The note is updated by the editor, which places it in the text. */
    suspend fun putBlob(id: String, input: InputStream): Long = withContext(writer) { store!!.putBlob(id, input) }

    suspend fun putBlobBytes(id: String, bytes: ByteArray): Long = withContext(writer) { store!!.putBlobBytes(id, bytes) }

    /** Decrypts an attachment into memory. Waits for any save of it still in progress. */
    suspend fun readBlob(id: String): ByteArray = withContext(writer) { store!!.readBlob(id) }

    suspend fun readBlobTo(id: String, out: java.io.OutputStream) = withContext(writer) { store!!.readBlobTo(id, out) }

    /** Saves an attachment file in the background (used when a screen closes). [after] runs once it is written. */
    fun saveBlobLater(id: String, bytes: ByteArray, after: () -> Unit = {}) {
        val s = store ?: return
        scope.launch {
            s.putBlobBytes(id, bytes)
            kotlinx.coroutines.withContext(Dispatchers.Main) { after() }
        }
    }

    suspend fun hasBlob(id: String): Boolean = withContext(writer) { store?.hasBlob(id) == true }

    /** Where the cursor was in each note, so things added from other screens land in the right place. */
    val cursors = mutableMapOf<String, Int>()

    /** Adds a finished attachment (photo, scan, drawing) to a note at its last cursor position. */
    fun attachToNote(noteId: String, att: Attachment) {
        val n = note(noteId) ?: return
        val at = cursors[noteId] ?: n.doc.text.length
        val doc = n.doc.withAttachment(at, att)
        cursors[noteId] = doc.second
        upsert(n.copy(doc = doc.first, attachments = n.attachments + att, modified = System.currentTimeMillis()))
    }

    /** Swaps one attachment for another in place (used after marking up a photo). */
    fun replaceAttachment(noteId: String, oldId: String, att: Attachment) {
        val n = note(noteId) ?: return
        upsert(n.copy(doc = n.doc.copy(spans = n.doc.spans.map { if (it.k == "att" && it.v == oldId) it.copy(v = att.id, a = att.kind) else it }),
            attachments = n.attachments.map { if (it.id == oldId) att else it } + if (n.attachments.none { it.id == oldId }) listOf(att) else emptyList(),
            modified = System.currentTimeMillis()))
        val s = store ?: return
        scope.launch { blobFiles(oldId).forEach(s::deleteBlob) }
    }

    /** Removes an attachment from a note entirely. */
    fun deleteAttachment(noteId: String, attId: String) {
        val n = note(noteId) ?: return
        upsert(n.copy(doc = n.doc.withoutAttachment(attId), attachments = n.attachments.filterNot { it.id == attId }, modified = System.currentTimeMillis()))
        val s = store ?: return
        scope.launch { blobFiles(attId).forEach(s::deleteBlob) }
    }

    fun updateAttachment(noteId: String, att: Attachment) = update(noteId) { n -> n.copy(attachments = n.attachments.map { if (it.id == att.id) att else it }) }

    /** Drops attachment files no longer placed in the note's text (called when the editor closes). */
    fun pruneAttachments(noteId: String) {
        val n = note(noteId) ?: return
        val placed = n.doc.attachmentIds.toSet()
        val gone = n.attachments.filter { it.id !in placed }
        if (gone.isEmpty()) return
        upsert(n.copy(attachments = n.attachments.filter { it.id in placed }))
        val s = store ?: return
        scope.launch { gone.forEach { a -> blobFiles(a.id).forEach(s::deleteBlob) } }
    }

    fun emptyBin() = _notes.value.filter { it.isDeleted }.forEach { removeForever(it.id) }

    val allTags: List<String> get() = _notes.value.filter { !it.isDeleted }.flatMap { it.tags }.distinct().sortedBy { it.lowercase() }

    // ---------- Folders ----------

    private fun saveFolders(list: List<Folder>) {
        if (_lock.value != LockState.Unlocked) return
        _folders.value = list
        val s = store ?: return
        scope.launch { s.saveFolders(list) }
    }

    fun addFolder(name: String, parentId: String?, colour: Int): Folder {
        val f = Folder(name = name.trim(), parentId = parentId, colour = colour, order = _folders.value.size)
        saveFolders(_folders.value + f); return f
    }

    fun editFolder(f: Folder) = saveFolders(_folders.value.map { if (it.id == f.id) f else it })

    /** Deletes a folder; its notes and subfolders move up one level. */
    fun deleteFolder(id: String) {
        val f = _folders.value.firstOrNull { it.id == id } ?: return
        saveFolders(_folders.value.filterNot { it.id == id }.map { if (it.parentId == id) it.copy(parentId = f.parentId) else it })
        _notes.value.filter { it.folderId == id }.forEach { n -> upsert(n.copy(folderId = f.parentId)) }
    }

    /** A folder plus every folder inside it. */
    fun folderAndChildren(id: String): Set<String> {
        val out = mutableSetOf(id)
        var grew = true
        while (grew) {
            grew = false
            _folders.value.forEach { if (it.parentId in out && out.add(it.id)) grew = true }
        }
        return out
    }

    /** True if the note, or any folder above it, has its own lock that has not been opened yet. */
    fun needsExtraUnlock(note: Note): String? {
        if (note.locked && note.id !in _opened.value) return note.id
        var fid = note.folderId
        while (fid != null) {
            val f = _folders.value.firstOrNull { it.id == fid } ?: break
            if (f.locked && f.id !in _opened.value) return f.id
            fid = f.parentId
        }
        return null
    }

    fun folderNeedsUnlock(id: String): String? {
        var fid: String? = id
        while (fid != null) {
            val f = _folders.value.firstOrNull { it.id == fid } ?: break
            if (f.locked && f.id !in _opened.value) return f.id
            fid = f.parentId
        }
        return null
    }

    // ---------- Search history ----------

    fun addRecentSearch(q: String) {
        if (!settings.value.recentSearches || q.isBlank()) return
        val list = (listOf(q.trim()) + _state.value.recentSearches.filterNot { it.equals(q.trim(), true) }).take(12)
        saveState(_state.value.copy(recentSearches = list))
    }

    fun removeRecentSearch(q: String) = saveState(_state.value.copy(recentSearches = _state.value.recentSearches - q))
    fun clearRecentSearches() = saveState(_state.value.copy(recentSearches = emptyList()))

    private fun saveState(s: PrivateState) {
        if (_lock.value != LockState.Unlocked) return
        _state.value = s
        val st = store ?: return
        scope.launch { st.saveState(s) }
    }

    // ---------- Backup ----------

    suspend fun backup(password: CharArray, out: OutputStream): Boolean = withContext(writer) {
        val s = store ?: return@withContext false
        val ok = runCatching { Crypto.wipe(vault.unlockWithPassword(password.copyOf())) }.isSuccess
        if (!ok) { Crypto.wipe(password); return@withContext false }
        // Make sure every pending save has landed before copying.
        _notes.value.forEach { s.save(it) }
        s.saveFolders(_folders.value); s.saveState(_state.value)
        vault.writeBackup(s, password, out)
        Crypto.wipe(password)
        true
    }

    /** Returns the new recovery code. Throws BadKeyException for a wrong backup password. */
    suspend fun restore(input: InputStream, password: CharArray): String = withContext(writer) {
        // Unpacks beside the current notes and swaps only when complete; throws (changing nothing) on a wrong password.
        val (mk, code) = vault.restoreBackup(input, password)
        store?.close(); store = null
        disableBioQuietly()
        Crypto.wipe(password)
        guard.recordSuccess(byPassword = true)
        openStore(mk)
        code
    }

    private fun disableBioQuietly() {
        runCatching { if (vault.exists()) vault.disableBio() }
        uk.jj.enotes.crypto.BioKey.delete()
        settings.update { it.copy(bioEnabled = false) }
    }

    companion object {
        const val BIN_DAYS = 30
        const val VERSION_GAP = 10 * 60_000L
        const val MAX_VERSIONS = 40

        fun nextRepeat(at: Long, repeat: Int, now: Long = System.currentTimeMillis()): Long? {
            if (repeat == 0) return null
            val c = java.util.Calendar.getInstance().apply { timeInMillis = at }
            while (c.timeInMillis <= now) when (repeat) {
                1 -> c.add(java.util.Calendar.DAY_OF_YEAR, 1)
                2 -> c.add(java.util.Calendar.WEEK_OF_YEAR, 1)
                else -> c.add(java.util.Calendar.MONTH, 1)
            }
            return c.timeInMillis
        }
        /** The encrypted files that belong to one attachment: its content, its ink, its marked-up photo. */
        fun blobFiles(id: String) = listOf(id, "$id-ink", "$id-bg")
    }
}
