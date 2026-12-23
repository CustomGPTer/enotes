// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.data

import kotlinx.coroutines.ensureActive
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
    /** Forgets every reminder (used when the notebook is wiped or replaced). */
    fun cancelAll() {}
}

/** Whether changes are reaching the phone's storage. */
enum class SaveProblem { None, Failing, LostOnLock }

/** How far a restore has got. It can be stopped until [Committing]. */
enum class RestoreStage { None, Checking, Committing }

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

    /** How many files in the notebook could not be opened. They are kept, never deleted. */
    private val _damaged = MutableStateFlow(0)
    val damaged: StateFlow<Int> = _damaged
    private var foldersLost = false

    // ---------- Saving ----------

    private val _saveProblem = MutableStateFlow(SaveProblem.None)
    val saveProblem: StateFlow<SaveProblem> = _saveProblem
    /** Saves that did not work, newest version only, so they can be tried again. Only touched on the writer. */
    private val unsaved = LinkedHashMap<String, (Store) -> Unit>()

    /** Saves in the background. If the phone refuses, the old file stays, the user is told, and it can be tried again. */
    private fun write(key: String, what: (Store) -> Unit) {
        val s = store ?: return
        scope.launch {
            if (attempt(key, s, what)) unsaved.toList().forEach { (k, w) -> attempt(k, s, w) }
        }
    }

    private fun attempt(key: String, s: Store, what: (Store) -> Unit): Boolean = try {
        what(s); unsaved.remove(key)
        if (unsaved.isEmpty() && _saveProblem.value == SaveProblem.Failing) _saveProblem.value = SaveProblem.None
        true
    } catch (e: Exception) {
        unsaved[key] = what; _saveProblem.value = SaveProblem.Failing
        false
    }

    /** Tries everything that has not been saved again. */
    fun retrySaves() { val s = store ?: return; scope.launch { unsaved.toList().forEach { (k, w) -> attempt(k, s, w) } } }
    fun dismissSaveProblem() { if (_saveProblem.value == SaveProblem.LostOnLock) _saveProblem.value = SaveProblem.None }

    private fun open(): Store = store ?: throw IllegalStateException("ENotes is locked")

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
        val mk = try { vault.unlockWithPassword(secret) } catch (e: BadKeyException) {
            return@withContext failed(if (lockType == "pin") "PIN" else "Password")
        } catch (e: Exception) {
            return@withContext UnlockResult.Error(e.message ?: "Could not open your notes")
        } finally { Crypto.wipe(secret) }
        opened(mk, byPassword = true)
    }

    /** The key was right. Anything that goes wrong from here is a problem with the files, never a wrong try. */
    private suspend fun opened(mk: ByteArray, byPassword: Boolean): UnlockResult {
        guard.recordSuccess(byPassword)
        // On the writer, so it waits for anything still being saved from before ENotes locked. A quick fingerprint
        // straight after locking would otherwise read the notes as they were a moment earlier.
        return try { withContext(writer) { openStore(mk) }; UnlockResult.Ok } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            UnlockResult.Error("That was right, but your notes could not be read: ${e.message ?: "unknown problem"}")
        }
    }

    suspend fun unlockWithRecovery(code: String): UnlockResult = withContext(io) {
        guard.waitRemaining().let { if (it > 0) return@withContext UnlockResult.Wait(it) }
        val mk = try { vault.unlockWithRecovery(code) } catch (e: BadKeyException) { return@withContext failed("Recovery code") }
        catch (e: Exception) { return@withContext UnlockResult.Error(e.message ?: "Could not open your notes") }
        opened(mk, byPassword = true)
    }

    suspend fun unlockWithBio(cipher: Cipher): UnlockResult = withContext(io) {
        val mk = try { vault.unlockWithBio(cipher) } catch (e: Exception) { return@withContext UnlockResult.Error("Fingerprint key no longer works. Use your password.") }
        opened(mk, byPassword = false)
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
    fun clearWrongTries() { vault.clearWrongTries(); settings.update { it.copy(seenTries = 0, seenTryTimes = emptySet()) } }
    fun markTriesSeen() { val t = vault.wrongTryTimes(); settings.update { it.copy(seenTries = t.size, seenTryTimes = t.toSet()) } }

    /** Wrong tries that have not been looked at. Goes by each try's own time, so it still works once the log is full. */
    fun newTryCount(): Int {
        val s = settings.value
        val t = vault.wrongTryTimes()
        // Carried over from 1.2, which only remembered how many had been seen.
        if (s.seenTryTimes.isEmpty() && s.seenTries > 0) return (t.size - s.seenTries).coerceAtLeast(0)
        return t.count { it !in s.seenTryTimes }
    }

    /** Checks the password without changing anything (for backup, password change, locked notes). */
    suspend fun verifyPassword(secret: CharArray): Boolean = withContext(io) {
        try { Crypto.wipe(vault.unlockWithPassword(secret)); true } catch (e: Exception) { false } finally { Crypto.wipe(secret) }
    }

    private fun openStore(mk: ByteArray) {
        runCatching { vault.ensureTriesKey(mk) }
        val s = vault.open(mk)
        val loaded = s.load()
        val now = System.currentTimeMillis()
        // Empty the recycle bin of anything older than 30 days.
        val cutoff = now - BIN_DAYS * 86_400_000L
        val (expired, kept) = loaded.notes.partition { it.deletedAt != null && it.deletedAt < cutoff }
        expired.forEach { n -> runCatching { erase(s, n) } }
        // Repeating reminders that went off while ENotes was locked move on to their next time.
        val keep = kept.map { n -> settle(n, now).also { if (it !== n) runCatching { s.save(it) } } }
        // Remove attachments and old versions that no note points to any more. Not while a note is unreadable: they may be its.
        if (loaded.damaged.isEmpty()) {
            val wanted = keep.flatMap { n -> n.attachments.flatMap { blobFiles(it.id) } }.map { Vault.safeId(it) }.toSet()
            s.blobIds().filter { it !in wanted }.forEach { s.deleteBlob(it) }
            val ids = keep.map { Vault.safeId(it.id) }.toSet()
            s.versionFiles().keys.filter { it !in ids }.forEach { s.deleteVersions(it) }
        }
        var bad = loaded.damaged.size
        val folders = try { s.loadFolders() } catch (e: Exception) { bad++; s.setAside("folders.enc"); emptyList() }
        val state = try { s.loadState() } catch (e: Exception) { bad++; s.setAside("state.enc"); PrivateState() }
        foldersLost = s.foldersLost()
        drafts.clear(); cursors.clear(); lastVersionAt.clear()
        store = s
        _notes.value = keep
        _folders.value = folders
        _state.value = state
        _damaged.value = bad
        _opened.value = emptySet()
        _lock.value = LockState.Unlocked
        keep.forEach { syncReminder(it) }
    }

    /** Wipes a note's file, its earlier versions and its attachments. */
    private fun erase(s: Store, n: Note) {
        s.deleteForever(n.id); s.deleteVersions(n.id)
        n.attachments.forEach { a -> blobFiles(a.id).forEach(s::deleteBlob) }
    }

    private val beforeLock = mutableSetOf<() -> Unit>()
    /** Clears decrypted pictures from memory and temporary files once locked. */
    val onLocked = mutableListOf<() -> Unit>()

    /** Screens with unsaved work register here so nothing is lost when ENotes locks itself. */
    fun onBeforeLock(f: () -> Unit): () -> Unit { beforeLock += f; return { beforeLock -= f } }

    @Volatile private var lockCalls = 0

    fun lock() {
        lockCalls++
        if (_lock.value != LockState.Unlocked) return
        beforeLock.toList().forEach { runCatching { it() } }
        // New notes that were never written in are not kept.
        drafts.toList().forEach { id -> if (note(id)?.isEmpty == true) removeForever(id) }
        drafts.clear()
        val s = store
        store = null
        restoredCode.value = null
        _notes.value = emptyList(); _folders.value = emptyList(); _state.value = PrivateState()
        _opened.value = emptySet()
        _damaged.value = 0
        _lock.value = LockState.Locked
        // Close (and wipe the keys) only after every queued save has been written.
        s?.let { st -> scope.launch {
            unsaved.toList().forEach { (k, w) -> attempt(k, st, w) }
            if (unsaved.isNotEmpty()) { unsaved.clear(); _saveProblem.value = SaveProblem.LostOnLock }
            st.close()
        } }
        onLocked.forEach { runCatching { it() } }
    }

    fun markOpened(id: String) { _opened.value = _opened.value + id }

    fun wipeEverything() {
        val s = store
        store = null
        _notes.value = emptyList(); _folders.value = emptyList(); _state.value = PrivateState()
        _opened.value = emptySet(); _damaged.value = 0
        drafts.clear(); cursors.clear(); lastVersionAt.clear()
        pending.value = null; editorStart = null; restoredCode.value = null
        // Reminders and decrypted leftovers must go too, not just the notebook.
        reminders?.cancelAll()
        onLocked.forEach { runCatching { it() } }
        guard.reset()
        settings.clear()
        uk.jj.enotes.crypto.BioKey.delete()
        // Runs after any queued saves, so nothing is written back after the wipe.
        kotlinx.coroutines.runBlocking(writer) { unsaved.clear(); s?.close(); vault.wipe() }
        _saveProblem.value = SaveProblem.None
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
    suspend fun setPasswordAfterRecovery(new: CharArray, lockType: String): Boolean = withContext(writer) {
        val s = store
        try { if (s == null) false else { vault.changePassword(s.mk, new, lockType); true } } finally { Crypto.wipe(new) }
    }

    /**
     * Makes a new recovery code, or returns null if ENotes has locked. Until [codeSeen] is called, ENotes keeps
     * reminding the user that they have not written it down.
     */
    suspend fun newRecoveryCode(): String? = withContext(writer) {
        val s = store ?: return@withContext null
        val code = vault.newRecoveryCode(s.mk)
        settings.update { it.copy(codeUnseen = true) }
        code
    }

    fun codeShown() = settings.update { it.copy(codeUnseen = true) }
    fun codeSeen() { restoredCode.value = null; settings.update { it.copy(codeUnseen = false) } }

    fun enableBio(authedCipher: Cipher) {
        vault.enableBio(open().mk, authedCipher)
        settings.update { it.copy(bioEnabled = true) }
    }

    fun disableBio() {
        vault.disableBio(); uk.jj.enotes.crypto.BioKey.delete()
        settings.update { it.copy(bioEnabled = false) }
    }

    // ---------- Notes ----------

    fun note(id: String): Note? = _notes.value.firstOrNull { it.id == id }

    /** Notes that have only just been made and never held anything. They are dropped if they are left empty. */
    private val drafts = mutableSetOf<String>()

    /** Starts a new note. If nothing is ever put in it, it goes away by itself. */
    fun newDraft(note: Note) { upsert(note); if (note.isEmpty) drafts += note.id }

    @Synchronized
    fun upsert(new: Note) {
        if (_lock.value != LockState.Unlocked) return
        val note = settle(new)
        val old = note(note.id)
        if (!note.isEmpty) drafts -= note.id
        if (old != null) maybeKeepVersion(old, note, force = note.isEmpty)
        if ((old == null && note.reminderAt != null) || (old != null && (old.reminderAt != note.reminderAt || old.repeat != note.repeat || old.isDeleted != note.isDeleted))) syncReminder(note)
        val list = _notes.value.toMutableList()
        val i = list.indexOfFirst { it.id == note.id }
        if (i >= 0) list[i] = note else list.add(note)
        _notes.value = list
        write("note:" + note.id) { it.save(note) }
    }

    fun update(id: String, f: (Note) -> Note) { note(id)?.let { upsert(f(it)) } }

    /**
     * Saves edits as the editor closes. A new note that was never written in is dropped, unless the editor is only
     * making way for one of its own screens ([leaving] is false). A note that has held something is never deleted
     * here, even if everything in it was cleared: it stays, with its history.
     */
    fun saveFromEditor(note: Note, leaving: Boolean = true) {
        if (leaving && note.isEmpty && note.id in drafts) { drafts -= note.id; removeForever(note.id); return }
        if (note === note(note.id)) return // nothing changed
        upsert(note)
    }

    // ---------- Open editors ----------

    private val editors = mutableSetOf<() -> Unit>()
    /** An open editor registers here, so what has been typed is saved before anything else changes the note. */
    fun onCommit(f: () -> Unit): () -> Unit { editors += f; return { editors -= f } }
    fun commitEditors() = editors.toList().forEach { runCatching { it() } }

    fun moveToBin(ids: Collection<String>) {
        val now = System.currentTimeMillis()
        ids.forEach { id -> update(id) { it.copy(deletedAt = now, pinned = false) } }
    }

    fun restore(ids: Collection<String>) = ids.forEach { id -> update(id) { it.copy(deletedAt = null) } }

    @Synchronized
    fun removeForever(id: String) {
        if (_lock.value != LockState.Unlocked) return
        val n = note(id)
        _notes.value = _notes.value.filterNot { it.id == id }
        reminders?.cancel(id)
        write("note:$id") { s -> erase(s, n ?: Note(id = id)) }
    }

    // ---------- Reminders ----------

    private fun syncReminder(n: Note) {
        val r = reminders ?: return
        val at = n.reminderAt
        if (at == null || n.isDeleted) r.cancel(n.id) else r.schedule(n.id, at, n.repeat)
    }

    /** A repeating reminder whose time has passed moves on to its next one, so it always has an alarm. */
    private fun settle(n: Note, now: Long = System.currentTimeMillis()): Note {
        val at = n.reminderAt ?: return n
        return if (n.repeat != 0 && at <= now) n.copy(reminderAt = nextRepeat(at, n.repeat, now)) else n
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
        write("version:${old.id}:$now") { s ->
            val list = s.loadVersions(old.id)
            val prev = list.lastOrNull()
            if (!force && prev != null && now - prev.t < VERSION_GAP && last == null) return@write
            if (prev != null && prev.title == old.title && prev.doc == old.doc) return@write
            s.saveVersions(old.id, (list + NoteVersion(old.modified, old.title, old.doc)).takeLast(MAX_VERSIONS))
        }
    }

    suspend fun versions(id: String): List<NoteVersion> = withContext(writer) { store?.loadVersions(id) ?: emptyList() }

    /** Brings back an old version. What is there now is kept as a version first. */
    @Synchronized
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
        write("note:$id") { it.save(updated) }
    }

    // ---------- Templates ----------

    fun saveTemplate(t: Template) = saveState(_state.value.copy(templates = _state.value.templates.filterNot { it.id == t.id } + t))
    fun deleteTemplate(id: String) = saveState(_state.value.copy(templates = _state.value.templates.filterNot { it.id == id }))

    /** Notes that link to this one. */
    fun backlinks(id: String): List<Note> = _notes.value.filter { !it.isDeleted && it.id != id && it.doc.spans.any { s -> s.k == "lnk" && s.v == id } }

    // ---------- Attachments ----------

    /** Encrypts [input] as a new attachment file. The note is updated by the editor, which places it in the text. */
    suspend fun putBlob(id: String, input: InputStream): Long = withContext(writer) { open().putBlob(id, input) }

    suspend fun putBlobBytes(id: String, bytes: ByteArray): Long = withContext(writer) { open().putBlobBytes(id, bytes) }

    /** Encrypts whatever [block] writes, a piece at a time, so size is no problem. */
    suspend fun writeBlob(id: String, block: (java.io.OutputStream) -> Unit): Long = withContext(writer) { open().writeBlob(id, block) }
    suspend fun sealedSize(id: String): Long = withContext(writer) { open().sealedSize(id) }
    suspend fun deleteBlobs(ids: List<String>) = withContext(writer) { store?.let { s -> ids.forEach(s::deleteBlob) } }

    /** Decrypts an attachment into memory. Waits for any save of it still in progress. */
    suspend fun readBlob(id: String): ByteArray = withContext(writer) { open().readBlob(id) }

    suspend fun readBlobTo(id: String, out: java.io.OutputStream) = withContext(writer) { open().readBlobTo(id, out) }

    /** Saves an attachment file in the background (used when a screen closes). Anything read or saved after this waits for it. */
    fun saveBlobLater(id: String, bytes: ByteArray) = write("blob:$id") { it.putBlobBytes(id, bytes) }

    /** Encrypts a private temporary file in the background and wipes it once it is safely stored. */
    fun putFileLater(id: String, file: java.io.File) = write("blob:$id") { s ->
        file.inputStream().use { s.putBlob(id, it) }
        uk.jj.enotes.media.PlainFiles.wipe(file)
    }

    /**
     * Saves a drawing and puts it in its note in one go, so the note never waits for the file and nothing is lost if
     * ENotes locks straight afterwards. [markUp] is the photo it replaces, if any.
     */
    fun saveDrawing(noteId: String, att: Attachment, bytes: ByteArray, markUp: String? = null) {
        saveBlobLater(att.id, bytes)
        val existing = note(noteId)?.attachments?.firstOrNull { it.id == att.id }
        when {
            existing != null -> updateAttachment(noteId, existing.copy(size = att.size, h = att.h, pages = att.pages))
            markUp != null -> replaceAttachment(noteId, markUp, att)
            else -> attachToNote(noteId, att)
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
        write("blob:$oldId") { s -> blobFiles(oldId).forEach(s::deleteBlob) }
    }

    /** Removes an attachment from a note entirely. */
    fun deleteAttachment(noteId: String, attId: String) {
        val n = note(noteId) ?: return
        upsert(n.copy(doc = n.doc.withoutAttachment(attId), attachments = n.attachments.filterNot { it.id == attId }, modified = System.currentTimeMillis()))
        write("blob:$attId") { s -> blobFiles(attId).forEach(s::deleteBlob) }
    }

    fun updateAttachment(noteId: String, att: Attachment) = update(noteId) { n -> n.copy(attachments = n.attachments.map { if (it.id == att.id) att else it }) }

    /** Drops attachment files no longer placed in the note's text (called when the editor closes). */
    fun pruneAttachments(noteId: String) {
        val n = note(noteId) ?: return
        val placed = n.doc.attachmentIds.toSet()
        val gone = n.attachments.filter { it.id !in placed }
        if (gone.isEmpty()) return
        upsert(n.copy(attachments = n.attachments.filter { it.id in placed }))
        gone.forEach { a -> write("blob:" + a.id) { s -> blobFiles(a.id).forEach(s::deleteBlob) } }
    }

    fun emptyBin() = _notes.value.filter { it.isDeleted }.forEach { removeForever(it.id) }

    /** Tags in use. Tags on notes that are still locked are left out, because a tag can give a note away. */
    val allTags: List<String> get() = _notes.value.filter { !it.isDeleted && needsExtraUnlock(it) == null }.flatMap { it.tags }.distinct().sortedBy { it.lowercase() }

    // ---------- Folders ----------

    private fun saveFolders(list: List<Folder>) {
        if (_lock.value != LockState.Unlocked) return
        _folders.value = list
        write("folders") { it.saveFolders(list) }
    }

    fun addFolder(name: String, parentId: String?, colour: Int): Folder {
        val f = Folder(name = name.trim(), parentId = parentId, colour = colour, order = _folders.value.size)
        saveFolders(_folders.value + f); return f
    }

    /**
     * Changes a folder. Refused (returns false) if that would take a lock off something still locked: removing the
     * folder's own lock, or moving it out from under a locked one.
     */
    fun editFolder(f: Folder): Boolean {
        val old = _folders.value.firstOrNull { it.id == f.id } ?: return false
        if (((old.locked && !f.locked) || old.parentId != f.parentId) && folderLocks(f.id).isNotEmpty()) return false
        saveFolders(_folders.value.map { if (it.id == f.id) f else it })
        return true
    }

    /** Deletes a folder; its notes and subfolders move up one level. Refused (returns false) while it is locked. */
    fun deleteFolder(id: String): Boolean {
        val f = _folders.value.firstOrNull { it.id == id } ?: return false
        if (folderLocks(id).isNotEmpty()) return false
        // Notes move first, so if the phone stops half way none of them points at a folder that has gone.
        _notes.value.filter { it.folderId == id }.forEach { n -> upsert(n.copy(folderId = f.parentId)) }
        saveFolders(_folders.value.filterNot { it.id == id }.map { if (it.parentId == id) it.copy(parentId = f.parentId) else it })
        return true
    }

    /** Moves notes to a folder. Refused (returns false, moving none) if any of them is still locked. */
    fun moveNotes(ids: Collection<String>, folderId: String?): Boolean {
        if (locksOn(ids).isNotEmpty()) return false
        ids.forEach { id -> update(id) { it.copy(folderId = folderId) } }
        return true
    }

    /** Adds and removes tags on several notes, leaving the rest of each note's tags alone. */
    fun changeTags(ids: Collection<String>, added: Collection<String>, removed: Collection<String>): Boolean {
        if (locksOn(ids).isNotEmpty()) return false
        ids.forEach { id -> update(id) { n -> n.copy(tags = (n.tags.filterNot { it in removed } + added).distinct()) } }
        return true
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

    /** Every lock on this folder, its own and those of the folders above it, that has not been opened yet. */
    fun folderLocks(id: String?): List<String> {
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var fid = id
        while (fid != null && seen.add(fid)) {
            val f = _folders.value.firstOrNull { it.id == fid }
            if (f == null) {
                // The folder list was damaged, so there is no telling whether this folder was locked. Ask, to be safe.
                if (foldersLost && fid !in _opened.value) out += fid
                break
            }
            if (f.locked && f.id !in _opened.value) out += f.id
            fid = f.parentId
        }
        return out
    }

    /** Every lock that still stands between the user and these notes. */
    fun locksOn(ids: Collection<String>): Set<String> = ids.mapNotNull { note(it) }.flatMap { locksOn(it) }.toSet()

    private fun locksOn(n: Note): List<String> = (if (n.locked && n.id !in _opened.value) listOf(n.id) else emptyList()) + folderLocks(n.folderId)

    /** The first lock on the note, or on any folder above it, that has not been opened yet. */
    fun needsExtraUnlock(note: Note): String? = locksOn(note).firstOrNull()

    fun folderNeedsUnlock(id: String): String? = folderLocks(id).firstOrNull()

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
        write("state") { it.saveState(s) }
    }

    // ---------- Backup ----------

    suspend fun backup(password: CharArray, out: OutputStream): Boolean = withContext(writer) {
        val s = store ?: return@withContext false
        val ok = runCatching { Crypto.wipe(vault.unlockWithPassword(password.copyOf())) }.isSuccess
        if (!ok) { Crypto.wipe(password); return@withContext false }
        // Everything saved so far is already on the phone, because this waits its turn behind it. What is copied is those
        // files, never what is on screen, so ENotes locking half way through cannot empty the backup.
        try {
            unsaved.toList().forEach { (k, w) -> attempt(k, s, w) }
            if (unsaved.isNotEmpty()) throw java.io.IOException("Some changes could not be saved first")
            vault.writeBackup(s, password, out)
        } finally { Crypto.wipe(password) }
        true
    }

    val restoreStage = MutableStateFlow(RestoreStage.None)
    /** The recovery code of a notebook that has just been restored, until it is confirmed as written down. */
    val restoredCode = MutableStateFlow<String?>(null)

    /**
     * Returns the new recovery code. Throws BadKeyException for a wrong backup password, and DamagedBackup if some of it
     * cannot be opened (unless [skipDamaged]). Cancelling stops it right up to the moment the notebooks are swapped; after
     * that it always finishes, and the code is in [restoredCode] even if nobody is waiting for it.
     */
    suspend fun restore(input: InputStream, password: CharArray, skipDamaged: Boolean = false): String {
        val caller = kotlinx.coroutines.currentCoroutineContext()
        return withContext(writer) {
            restoreStage.value = RestoreStage.Checking
            val calls = lockCalls
            try {
                val r = vault.restoreBackup(input, password, skipDamaged, check = { caller.ensureActive() }, onCommit = {
                    restoreStage.value = RestoreStage.Committing
                    settings.update { it.copy(codeUnseen = true) }
                })
                unsaved.clear(); _saveProblem.value = SaveProblem.None
                store?.close(); store = null
                disableBioQuietly()
                // Nothing from the old notebook may linger: its reminders, its pictures, its list of seen tries.
                reminders?.cancelAll()
                onLocked.forEach { runCatching { it() } }
                settings.update { it.copy(lastBackup = r.made, seenTries = 0, seenTryTimes = emptySet()) }
                guard.recordSuccess(byPassword = true)
                openStore(r.mk)
                restoredCode.value = r.code
                // Asked to lock while the notebooks were being swapped (the screen went off, say): do it now.
                if (lockCalls != calls) lock()
                r.code
            } finally { restoreStage.value = RestoreStage.None; Crypto.wipe(password) }
        }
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
