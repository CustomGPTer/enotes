// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.enotes.crypto.BadKeyException
import uk.jj.enotes.crypto.BlobCrypto
import uk.jj.enotes.crypto.Crypto
import uk.jj.enotes.crypto.KdfParams
import uk.jj.enotes.crypto.MemoryDeviceKey
import uk.jj.enotes.data.*
import uk.jj.enotes.ink.Stroke
import uk.jj.enotes.ink.Tool
import uk.jj.enotes.media.ImageTools
import uk.jj.enotes.media.PlainFiles
import uk.jj.enotes.security.AwayLock
import uk.jj.enotes.security.Guard
import uk.jj.enotes.ui.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One test for each fault fixed in 1.3, so none of them can quietly come back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class FixesTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val zone = TimeZone.getDefault()
    @After fun zoneBack() = TimeZone.setDefault(zone)

    private val pw get() = "Correct horse 9".toCharArray()
    private class Rig(val m: AppModel, val dir: File, val calls: MutableList<String>)

    private fun rig(dir: File = Files.createTempDirectory("fx").toFile(), dev: MemoryDeviceKey = MemoryDeviceKey(), make: Boolean = true): Rig {
        val m = AppModel(Vault(File(dir, "vault"), dev, KdfParams(1024, 1, 1)),
            Guard(ctx.getSharedPreferences("g" + System.nanoTime(), 0), CoreTest.FakeClock()), SettingsStore(ctx.getSharedPreferences("s" + System.nanoTime(), 0)))
        val calls = mutableListOf<String>()
        m.reminders = object : ReminderScheduler {
            override fun schedule(noteId: String, at: Long, repeat: Int) { calls += "set $noteId $at" }
            override fun cancel(noteId: String) { calls += "cancel $noteId" }
            override fun cancelAll() { calls += "cancelAll" }
        }
        if (make) runBlocking { m.createVault(pw, "password") }
        return Rig(m, dir, calls)
    }
    private suspend fun AppModel.settled() { versions("none") } // waits its turn behind every queued save
    private suspend fun AppModel.reopen() { lock(); assertEquals(UnlockResult.Ok, unlockWithPassword(pw)) }
    private fun photo(size: Int = 500) = Attachment(kind = AttKind.Image.code, name = "p.jpg", mime = "image/jpeg", size = size.toLong())

    // ---------- Locks ----------

    @Test fun lockedFoldersCannotBeEmptiedWithoutThePassword() = runBlocking {
        val m = rig().m
        val top = m.addFolder("Top", null, 0); val mid = m.addFolder("Mid", top.id, 0)
        val n = Note(title = "Secret", folderId = mid.id); m.upsert(n)
        val own = Note(title = "Own", locked = true, tags = listOf("x")); m.upsert(own)
        assertTrue(m.editFolder(top.copy(locked = true)))
        assertFalse(m.moveNotes(listOf(n.id), null)); assertEquals(mid.id, m.note(n.id)!!.folderId)
        assertFalse(m.moveNotes(listOf(own.id), null)); assertFalse(m.changeTags(listOf(own.id), listOf("y"), listOf("x")))
        assertFalse(m.deleteFolder(top.id)); assertFalse(m.deleteFolder(mid.id))
        assertFalse(m.editFolder(mid.copy(parentId = null)))
        assertFalse(m.editFolder(m.folders.value.first { it.id == top.id }.copy(locked = false)))
        assertEquals(2, m.folders.value.size); assertNotNull(m.needsExtraUnlock(m.note(n.id)!!))
        // Renaming is harmless, and everything works once it has been opened.
        assertTrue(m.editFolder(m.folders.value.first { it.id == top.id }.copy(name = "Renamed")))
        m.locksOn(listOf(n.id)).forEach(m::markOpened)
        assertTrue(m.moveNotes(listOf(n.id), null)); assertTrue(m.deleteFolder(top.id))
    }

    @Test fun lockedNotesGiveNothingAway() = runBlocking {
        val m = rig().m
        val n = Note(doc = RichDoc("PIN is 4821\nmore"), locked = true, tags = listOf("bank")); m.upsert(n)
        assertEquals("Locked note", n.shownTitle(true)); assertEquals("Locked note", n.shownTitle(true, showTyped = true))
        assertEquals("Locked note", n.copy(title = "Bank").shownTitle(true)); assertEquals("Bank", n.copy(title = "Bank").shownTitle(true, showTyped = true))
        assertEquals("PIN is 4821", n.shownTitle(false))
        assertTrue(m.allTags.isEmpty()); m.markOpened(n.id); assertEquals(listOf("bank"), m.allTags)
        assertEquals(listOf("Locked"), homeGroups(listOf(n), SortBy.Title, { true }).map { it.first })
    }

    @Test fun damagedFolderListAsksBeforeShowingItsNotes() = runBlocking {
        val r = rig(); val m = r.m
        val f = m.addFolder("Private", null, 0); m.editFolder(f.copy(locked = true))
        val n = Note(title = "In it", folderId = f.id); m.upsert(n); m.settled()
        m.lock(); m.settled()
        File(r.dir, "vault/folders.enc").writeBytes(ByteArray(40))
        assertEquals(UnlockResult.Ok, m.unlockWithPassword(pw))
        assertEquals(1, m.damaged.value); assertNotNull(m.needsExtraUnlock(m.note(n.id)!!))
        assertTrue(File(r.dir, "vault/folders.enc.damaged").exists())
    }

    // ---------- Nothing lost ----------

    @Test fun aBlankNoteWaitsForItsFirstPhoto() = runBlocking {
        val m = rig().m
        val n = Note(); m.newDraft(n)
        m.saveFromEditor(m.note(n.id)!!, leaving = false)            // the editor makes way for the camera
        assertNotNull(m.note(n.id))
        val a = photo(); m.saveBlobLater(a.id, ByteArray(500)); m.attachToNote(n.id, a)
        m.saveFromEditor(m.note(n.id)!!)
        assertEquals(1, m.note(n.id)!!.attachments.size)
        // Never written in at all: goes when the editor closes, or when ENotes locks.
        val e = Note(); m.newDraft(e); m.saveFromEditor(m.note(e.id)!!); assertNull(m.note(e.id))
        val l = Note(); m.newDraft(l); m.reopen(); assertNull(m.note(l.id)); assertNotNull(m.note(n.id))
    }

    @Test fun clearingANoteKeepsItAndItsHistory() = runBlocking {
        val m = rig().m
        val n = Note(); m.newDraft(n)
        m.saveFromEditor(n.copy(doc = RichDoc("one"))); m.saveFromEditor(n.copy(doc = RichDoc("one two"))); m.saveFromEditor(n.copy(doc = RichDoc("one two three")))
        m.saveFromEditor(n.copy(doc = RichDoc("")))
        assertNotNull(m.note(n.id)); m.reopen()
        assertNotNull(m.note(n.id)); assertEquals("one two three", m.versions(n.id).last().doc.text)
    }

    @Test fun aDrawingIsInItsNoteAtOnceAndSurvivesALock() = runBlocking {
        val m = rig().m
        val n = Note(title = "Sketch"); m.upsert(n)
        val a = Attachment(kind = AttKind.Drawing.code, name = "Drawing", mime = "x")
        m.saveDrawing(n.id, a, "ink".toByteArray())
        assertEquals(listOf(a.id), m.note(n.id)!!.doc.attachmentIds)
        m.reopen()
        assertEquals(listOf(a.id), m.note(n.id)!!.doc.attachmentIds); assertEquals("ink", String(m.readBlob(a.id)))
        // Marking up a photo swaps it, once.
        val b = a.copy(id = newId()); m.saveDrawing(n.id, b, "more".toByteArray(), markUp = a.id); m.saveDrawing(n.id, b, "again".toByteArray(), markUp = a.id)
        assertEquals(listOf(b.id), m.note(n.id)!!.doc.attachmentIds); assertEquals("again", String(m.readBlob(b.id)))
    }

    @Test fun aRecordingIsKeptWhenENotesLocks() = runBlocking {
        val m = rig().m; PlainFiles.init(ctx); m.onLocked += { PlainFiles.clear() }
        val n = Note(title = "Voice"); m.upsert(n)
        val f = PlainFiles.temp("m4a").apply { writeBytes(ByteArray(3000) { 5 }) }
        val a = Attachment(kind = AttKind.Audio.code, name = "v", mime = "audio/mp4")
        m.onBeforeLock { m.putFileLater(a.id, PlainFiles.keep(f)); m.attachToNote(n.id, a) }
        m.reopen()
        assertArrayEquals(ByteArray(3000) { 5 }, m.readBlob(a.id)); assertEquals(listOf(a.id), m.note(n.id)!!.doc.attachmentIds)
        assertTrue(PlainFiles.dir.listFiles()!!.isEmpty())
    }

    @Test fun addingToAnOpenNoteJoinsWhatWasTyped() {
        val a = photo()
        val base = Note(doc = RichDoc("Milk"))
        val shared = base.copy(doc = RichDoc("Milk\nBread", listOf(SpanRec("b", 5, 10))))
        val j = joinDocs(RichDoc("Milk and eggs"), shared, base)
        assertEquals("Milk and eggs\nBread", j.text); assertEquals(SpanRec("b", 14, 19), j.spans.single())
        val placed = base.doc.withAttachment(0, a).first
        val k = joinDocs(RichDoc("Milk and eggs"), base.copy(doc = placed, attachments = listOf(a)), base)
        assertTrue(k.text.startsWith("Milk and eggs")); assertEquals(listOf(a.id), k.attachmentIds)
    }

    // ---------- Storage trouble ----------

    @Test fun aFailedSaveKeepsTheOldFileAndCanBeRetried() = runBlocking {
        val r = rig(); val m = r.m
        val n = Note(title = "First"); m.upsert(n); m.settled()
        val block = File(r.dir, "vault/notes/${n.id}.enc.tmp").apply { mkdirs(); File(this, "x").writeText("x") } // the phone can't write here
        m.upsert(n.copy(title = "Second")); m.settled()
        assertEquals(SaveProblem.Failing, m.saveProblem.value)
        m.lock(); m.settled()
        assertEquals(SaveProblem.LostOnLock, m.saveProblem.value)
        assertEquals(UnlockResult.Ok, m.unlockWithPassword(pw)); assertEquals("First", m.note(n.id)!!.title); m.dismissSaveProblem()
        m.upsert(n.copy(title = "Third")); m.settled(); assertEquals(SaveProblem.Failing, m.saveProblem.value)
        block.deleteRecursively(); m.retrySaves(); m.settled()
        assertEquals(SaveProblem.None, m.saveProblem.value); m.reopen(); assertEquals("Third", m.note(n.id)!!.title)
    }

    @Test fun oneDamagedNoteDoesNotHideTheRest() = runBlocking {
        val r = rig(); val m = r.m
        val good = Note(title = "Good"); val bad = Note(title = "Bad"); m.upsert(good); m.upsert(bad)
        val a = photo(); m.putBlobBytes(a.id, ByteArray(500)); m.attachToNote(bad.id, a); m.lock(); m.settled()
        val file = File(r.dir, "vault/notes/${bad.id}.enc"); file.writeBytes(ByteArray(60))
        assertEquals(UnlockResult.Ok, m.unlockWithPassword(pw))
        assertEquals(listOf("Good"), m.notes.value.map { it.title }); assertEquals(1, m.damaged.value)
        assertEquals(0, m.wrongTryCount()); assertEquals(0, m.guard.failures)
        assertTrue(file.exists()); assertTrue("its photo is kept too", m.hasBlob(a.id))
    }

    @Test fun lockingDuringABackupDoesNotEmptyIt() = runBlocking {
        val m = rig().m
        m.addFolder("Work", null, 0); m.saveTemplate(Template(name = "T", title = "t", doc = RichDoc("x"))); m.upsert(Note(title = "N"))
        val out = object : ByteArrayOutputStream() { var first = true; override fun write(b: ByteArray, o: Int, l: Int) { if (first) { first = false; m.lock() }; super.write(b, o, l) } }
        assertTrue(m.backup(pw, out)); m.settled()
        assertEquals(UnlockResult.Ok, m.unlockWithPassword(pw))
        assertEquals(1, m.folders.value.size); assertEquals(1, m.privateState.value.templates.size)
        val b = rig(make = false).m; b.restore(out.toByteArray().inputStream(), pw)
        assertEquals("Work", b.folders.value.single().name); assertEquals("T", b.privateState.value.templates.single().name)
    }

    // ---------- Restore ----------

    private fun backupOf(m: AppModel) = runBlocking { ByteArrayOutputStream().also { assertTrue(m.backup(pw, it)) }.toByteArray() }

    @Test fun aRestoreThatCannotFinishPutsEverythingBack() = runBlocking {
        val a = rig().m; a.upsert(Note(title = "From backup")); val bytes = backupOf(a)
        for (refuse in 1..2) {
            val r = rig(); r.m.upsert(Note(title = "Mine")); r.m.settled()
            var n = 0; r.m.vault.move = { x, y -> if (++n == refuse) false else x.renameTo(y) }
            try { r.m.restore(bytes.inputStream(), pw); fail() } catch (_: java.io.IOException) {}
            assertEquals(listOf("Mine"), r.m.notes.value.map { it.title }); r.m.reopen(); assertEquals(listOf("Mine"), r.m.notes.value.map { it.title })
        }
    }

    @Test fun aRestoreCutOffByTheBatteryIsPutRightAtTheNextStart() = runBlocking {
        val dir = Files.createTempDirectory("cut").toFile(); val dev = MemoryDeviceKey()
        val m = rig(dir, dev).m; m.upsert(Note(title = "Mine")); m.lock(); m.settled()
        // Stopped after the old notebook was moved out, before the new one was moved in.
        File(dir, "vault").renameTo(File(dir, "vault-old")); File(dir, "vault-restore/notes").mkdirs()
        val again = rig(dir, dev, make = false).m
        assertEquals(LockState.Locked, again.lockState.value)
        assertEquals(UnlockResult.Ok, again.unlockWithPassword(pw)); assertEquals("Mine", again.notes.value.single().title)
        assertFalse(File(dir, "vault-restore").exists()); assertFalse(File(dir, "vault-old").exists())
        // Stopped after the swap: the new one stands and the old one is cleared away.
        again.lock(); again.settled(); File(dir, "vault-old/notes").mkdirs()
        assertEquals(UnlockResult.Ok, rig(dir, dev, make = false).m.unlockWithPassword(pw)); assertFalse(File(dir, "vault-old").exists())
    }

    @Test fun damagedAttachmentsAreFoundBeforeAnythingIsReplaced() = runBlocking {
        val a = rig().m; val n = Note(title = "Photo"); a.upsert(n); val p = photo(200_000)
        a.putBlobBytes(p.id, Crypto.random(200_000)); a.attachToNote(n.id, p)
        val bytes = backupOf(a); bytes[bytes.size - 100_000] = (bytes[bytes.size - 100_000] + 1).toByte()
        val b = rig().m; b.upsert(Note(title = "Mine"))
        try { b.restore(bytes.inputStream(), pw); fail() } catch (e: DamagedBackup) { assertEquals(1, e.count) }
        assertEquals("Mine", b.notes.value.single().title)
        b.restore(bytes.inputStream(), pw, skipDamaged = true)
        assertEquals("Photo", b.notes.value.single().title); assertFalse(b.hasBlob(p.id))
    }

    @Test fun cancellingARestoreChangesNothingAndAFinishedOneKeepsItsCode() = runBlocking {
        val a = rig().m; a.upsert(Note(title = "From backup")); val bytes = backupOf(a)
        val b = rig(); b.m.upsert(Note(title = "Mine")); b.m.settled()
        try { b.m.vault.restoreBackup(bytes.inputStream(), pw, check = { throw CancellationException() }); fail() } catch (_: CancellationException) {}
        assertFalse(File(b.dir, "vault-restore").exists()); b.m.reopen(); assertEquals("Mine", b.m.notes.value.single().title)
        b.m.settings.update { it.copy(lastBackup = 5, seenTries = 9) }; b.calls.clear()
        val code = b.m.restore(bytes.inputStream(), pw)
        assertEquals(code, b.m.restoredCode.value); assertTrue(b.m.settings.value.codeUnseen)
        assertTrue("cancelAll" in b.calls); assertEquals(0, b.m.settings.value.seenTries); assertTrue(b.m.settings.value.lastBackup > 1_000_000)
        b.m.lock(); assertNull(b.m.restoredCode.value); assertTrue(b.m.settings.value.codeUnseen)
        assertEquals(UnlockResult.Ok, b.m.unlockWithRecovery(code)); b.m.codeSeen(); assertFalse(b.m.settings.value.codeUnseen)
    }

    @Test fun lockingDuringRecoveryIsHarmless() = runBlocking {
        val m = rig().m; m.lock()
        assertFalse(m.setPasswordAfterRecovery("New pass 123".toCharArray(), "password")); assertNull(m.newRecoveryCode())
        assertEquals(UnlockResult.Ok, m.unlockWithPassword(pw))
    }

    @Test fun wipingAlsoClearsRemindersAndLeftovers() = runBlocking {
        val r = rig(); var cleared = false; r.m.onLocked += { cleared = true }
        r.m.pending.value = PendingAction.NewNote("blank"); r.m.wipeEverything()
        assertTrue("cancelAll" in r.calls); assertTrue(cleared); assertNull(r.m.pending.value); assertEquals(LockState.NoVault, r.m.lockState.value)
    }

    @Test fun expiredNotesTakeTheirHistoryWithThem() = runBlocking {
        val r = rig(); val m = r.m
        val n = Note(title = "a", doc = RichDoc("one")); m.upsert(n); m.upsert(n.copy(doc = RichDoc("two"))); m.settled()
        assertEquals(1, m.versions(n.id).size)
        m.update(n.id) { it.copy(deletedAt = System.currentTimeMillis() - 31L * 86_400_000) }
        m.reopen(); assertNull(m.note(n.id)); assertTrue(File(r.dir, "vault/versions").listFiles()!!.isEmpty())
    }

    // ---------- Files in and out ----------

    @Test fun removedFilesDoNotTravel() = runBlocking {
        val m = rig().m; val n = Note(title = "T"); m.upsert(n)
        val keep = photo(); val gone = photo(); listOf(keep, gone).forEach { m.putBlobBytes(it.id, Crypto.random(500)); m.attachToNote(n.id, it) }
        m.update(n.id) { it.copy(doc = it.doc.withoutAttachment(gone.id)) } // taken out, editor still open
        val out = ByteArrayOutputStream(); ENoteFile.write(m, m.note(n.id)!!, pw, out, KdfParams(1024, 1, 1))
        assertFalse(String(out.toByteArray(), Charsets.ISO_8859_1).contains(gone.id))
        val b = rig().m; assertEquals(1, ENoteFile.read(b, out.toByteArray().inputStream(), pw).attachments.size)
    }

    @Test fun aCutShortNoteFileLeavesNothingBehind() = runBlocking {
        val m = rig().m; val n = Note(title = "T"); m.upsert(n); val a = photo(300_000); m.putBlobBytes(a.id, Crypto.random(300_000)); m.attachToNote(n.id, a)
        val out = ByteArrayOutputStream(); ENoteFile.write(m, m.note(n.id)!!, pw, out, KdfParams(1024, 1, 1)); val whole = out.toByteArray()
        val r = rig()
        try { ENoteFile.read(r.m, whole.copyOf(whole.size - 1000).inputStream(), pw); fail() } catch (_: Exception) {}
        assertTrue(r.m.notes.value.isEmpty()); assertTrue(File(r.dir, "vault/blobs").listFiles()!!.isEmpty())
        val back = ENoteFile.read(r.m, whole.inputStream(), pw); assertArrayEquals(m.readBlob(a.id), r.m.readBlob(back.attachments.single().id))
    }

    @Test fun piecesWrittenAreTheSameAsPiecesRead() {
        val key = Crypto.random(32)
        for (n in listOf(0, 1, 65_535, 65_536, 65_537, 131_072, 200_001)) {
            val plain = Crypto.random(n)
            val whole = ByteArrayOutputStream().also { BlobCrypto.encrypt(key, "a", plain.inputStream(), it) }.toByteArray()
            val out = ByteArrayOutputStream(); BlobCrypto.Sealer(key, "a", out).run { plain.toList().chunked(7001).forEach { write(it.toByteArray()) }; finish(); assertEquals(n.toLong(), total) }
            assertEquals("same size for $n", whole.size, out.size())
            assertArrayEquals(plain, ByteArrayOutputStream().also { BlobCrypto.decrypt(key, "a", out.toByteArray().inputStream(), it) }.toByteArray())
        }
    }

    @Test fun gifsAreNotWipedAndDamagedOnesAreRefused() {
        val gif = java.util.Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")
        val raw = gif.copyOf(); val im = ImageTools.importImage(raw, "image/gif"); raw.fill(0)
        assertArrayEquals(gif, im.bytes)
        try { ImageTools.importImage(ByteArray(40), "image/gif"); fail() } catch (_: IllegalArgumentException) {}
    }

    @Test fun temporaryPdfHandlesKeepTheirContent() {
        PlainFiles.init(ctx); val bytes = Crypto.random(50_000)
        PlainFiles.fdFromFile(bytes).use { fd -> assertArrayEquals(bytes, java.io.FileInputStream(fd.fileDescriptor).readBytes()) }
        assertTrue(PlainFiles.dir.listFiles()!!.isEmpty())
    }

    @Test fun sharedCopiesNeverCollide() {
        PlainFiles.init(ctx)
        val a = PlainFiles.shared("Same.pdf").apply { writeText("one") }; val b = PlainFiles.shared("Same.pdf").apply { writeText("two") }
        assertEquals("one", a.readText()); assertEquals("two", b.readText()); assertEquals("Same.pdf", a.name)
        PlainFiles.clear(); assertTrue(PlainFiles.dir.listFiles()!!.isEmpty())
    }

    @Test fun keepPicturesGoToTheRightNotes() = runBlocking {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z ->
            fun put(name: String, b: String) { z.putNextEntry(ZipEntry(name)); z.write(b.toByteArray()); z.closeEntry() }
            fun note(t: String, pic: String) = """{"title":"$t","isTrashed":false,"textContent":"x","attachments":[{"filePath":"$pic","mimetype":"image/jpeg"}]}"""
            put("Takeout/Keep/a.json", note("A", "pic1.jpeg")); put("Takeout/Keep/b.json", note("B", "pic10.jpeg")); put("Takeout/Keep/c.json", note("C", "gone.jpg"))
            put("Takeout/Other/pic1.jpeg", "wrong"); put("Takeout/Keep/pic10.jpg", "ten"); put("Takeout/Keep/pic1.jpg", "one")
            put("Takeout/Other/settings.json", """{"title":"Not a note","value":3}""")
        }
        val notes = Importers.fromKeepTakeout(zip.toByteArray().inputStream()).associateBy { it.note.title }
        assertEquals(setOf("A", "B", "C"), notes.keys)
        val got = mutableMapOf<String, String>()
        Importers.keepImages(zip.toByteArray().inputStream(), notes.values.flatMap { k -> k.images.map { it.second } }.toSet()) { p, b -> got[p] = String(b!!) }
        assertEquals("one", got[notes["A"]!!.images.single().second]); assertEquals("ten", got[notes["B"]!!.images.single().second])
        assertEquals(1, notes["C"]!!.missing); assertEquals(2, got.size)
        try { Importers.readUpTo(ByteArrayInputStream(ByteArray(100)), 50); fail() } catch (_: IllegalArgumentException) {}
        Unit
    }

    // ---------- Markdown and text ----------

    private fun chars(d: RichDoc, k: String) = d.text.indices.filter { i -> d.text[i] != '\n' && !d.text[i].isWhitespace() && d.spans.any { it.k == k && i >= it.s && i < it.e } }.toSet()
    private fun roundTrip(d: RichDoc) {
        val md = Markdown.fromDoc(d); val back = Markdown.toDoc(md)
        assertEquals(md, d.text, back.text)
        listOf("b", "i", "s", "u", "hi").forEach { assertEquals("$it in $md", chars(d, it), chars(back, it)) }
        assertEquals(md, d.spans.filter { it.k in RichDoc.PARA_KINDS }.map { it.k to it.s }, back.spans.filter { it.k in RichDoc.PARA_KINDS }.map { it.k to it.s })
    }

    @Test fun markdownBringsBackExactlyWhatWentOut() {
        listOf("2 * 3 * 4 = 24", "*not italic*", "**not bold**", "snake_case_name and __init__", "_x_", "a == b, c ~~ d", "[[not a link]]", "<u>tag</u> and <b", "C:\\dir\\*.txt", "# not a heading", "- not a bullet",
            "1. not a number", "2) nor this", "> not a quote", "+ plus", "\\", "\\*", "- [ ] not a box", "", "  - indented", "£5 & 10% (maybe)! #tag").forEach { roundTrip(RichDoc(it)) }
        roundTrip(RichDoc("bold over\ntwo lines", listOf(SpanRec("b", 0, 15))))
        roundTrip(RichDoc("bold and italic", listOf(SpanRec("b", 0, 15), SpanRec("i", 5, 8))))
        roundTrip(RichDoc("both here", listOf(SpanRec("b", 0, 9), SpanRec("i", 0, 9))))
        roundTrip(RichDoc("overlapping styles here", listOf(SpanRec("b", 0, 14), SpanRec("i", 8, 18), SpanRec("u", 3, 20))))
        roundTrip(RichDoc("inword", listOf(SpanRec("i", 2, 4)))); roundTrip(RichDoc("inword", listOf(SpanRec("b", 0, 2), SpanRec("i", 2, 4))))
        roundTrip(RichDoc("bold  then", listOf(SpanRec("b", 0, 6)))); roundTrip(RichDoc("5*4*3", listOf(SpanRec("b", 2, 3), SpanRec("hi", 0, 5))))
        roundTrip(RichDoc("[ ] in a bullet", listOf(SpanRec("bul", 0, 15)))); roundTrip(RichDoc("- in a bullet", listOf(SpanRec("bul", 0, 13))))
        val rnd = java.util.Random(7); val alphabet = "ab *_~=[]<>\\-1.#u/i"
        repeat(20000) {
            val t = (0 until 1 + rnd.nextInt(14)).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("").trim()
            if (t.isEmpty()) return@repeat
            val spans = listOf("b", "i", "s", "u", "hi").filter { rnd.nextInt(3) == 0 }.map { k -> val a = rnd.nextInt(t.length); SpanRec(k, a, a + 1 + rnd.nextInt(t.length - a)) }
            roundTrip(RichDoc(t, spans))
        }
    }

    @Test fun linksWithStylesSurvive() {
        val d = RichDoc("see Van_service now", listOf(SpanRec("lnk", 4, 15, 0, "id"), SpanRec("b", 0, 15)))
        val back = Markdown.toDoc(Markdown.fromDoc(d))
        assertEquals(d.text, back.text); assertEquals("Van_service", back.spans.first { it.k == "lnk" }.v)
    }

    @Test fun importedNumbersCountUp() {
        val d = Markdown.toDoc("1. a\n1. b\n5. c\n\ntext\n3. d")
        assertEquals("1. a\n2. b\n3. c\n\ntext\n1. d", d.plainWithMarkers())
    }

    @Test fun plainTextNamesItsPictures() {
        val a = photo(); val d = RichDoc("Look").withAttachment(4, a).first
        assertEquals("Look\n[Photo]\n", d.plainWithMarkers())
    }

    // ---------- Search and lists ----------

    @Test fun searchCopesWithLettersThatChangeLength() {
        val n = Note(title = "İİİİ İstanbul", doc = RichDoc("İ".repeat(60) + " trip to straße and Zürich"))
        assertEquals(1, searchNotes(listOf(n), "zürich").size); assertEquals(1, searchNotes(listOf(n), "ISTANBUL".lowercase().replace("i", "İ")).size)
        listOf("zürich", "trip", "İ", "ss").forEach { q -> assertEquals(n.doc.text, highlight(n.doc.text, q, Color.Red).text) }
    }

    @Test fun titleSortNeverRepeatsAHeading() {
        val titles = listOf("apple", "Éclair", "egg", "zoo", "~tilde", "1st", "[box", "ızgara", "İstanbul", "ice", "", "Apple", "éa", "ß", "漢字", "🎉 party")
        val g = homeGroups(titles.map { Note(title = it, doc = RichDoc("$it.")) }, SortBy.Title, { false })
        assertEquals(g.map { it.first }.distinct(), g.map { it.first }); assertEquals(titles.size, g.sumOf { it.second.size })
        assertEquals("#", g.first().first); assertEquals(listOf("éa", "Éclair", "egg").sortedBy { it.lowercase() }, g.first { it.first == "E" }.second.map { it.title })
    }

    @Test fun bulkTagsOnlyChangeWhatWasChanged() = runBlocking {
        val m = rig().m; val a = Note(title = "a", tags = listOf("work", "old")); val b = Note(title = "b", tags = listOf("home", "old")); m.upsert(a); m.upsert(b)
        m.changeTags(listOf(a.id, b.id), listOf("new"), listOf("old"))
        assertEquals(listOf("work", "new"), m.note(a.id)!!.tags); assertEquals(listOf("home", "new"), m.note(b.id)!!.tags)
    }

    // ---------- Time ----------

    @Test fun yesterdayIsRightWhenTheClocksChange() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
        fun t(mo: Int, d: Int, h: Int, mi: Int = 0) = Calendar.getInstance().apply { clear(); set(2026, mo, d, h, mi) }.timeInMillis
        assertEquals("Yesterday", timelineGroup(t(Calendar.OCTOBER, 25, 0, 30), t(Calendar.OCTOBER, 26, 9)))  // a 25-hour day
        assertEquals("Yesterday", timelineGroup(t(Calendar.MARCH, 29, 0, 10), t(Calendar.MARCH, 30, 9)))      // a 23-hour day
        assertFalse("Yesterday" == timelineGroup(t(Calendar.MARCH, 28, 23, 30), t(Calendar.MARCH, 30, 9)))
        assertEquals("This week", timelineGroup(t(Calendar.OCTOBER, 26, 0, 5), t(Calendar.OCTOBER, 29, 9)))
    }

    @Test fun thePickerOpensOnTheRightDay() {
        for (z in listOf("Europe/London", "America/Los_Angeles", "Pacific/Auckland")) {
            TimeZone.setDefault(TimeZone.getTimeZone(z))
            for (h in listOf(0, 23)) {
                val at = Calendar.getInstance().apply { clear(); set(2026, Calendar.JULY, 10, h, 30) }.timeInMillis
                val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = pickerDay(at) }
                assertEquals("$z $h", listOf(10, 0), listOf(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY)))
            }
        }
    }

    @Test fun repeatingRemindersAlwaysHaveATimeToCome() = runBlocking {
        val r = rig(); val m = r.m; val past = System.currentTimeMillis() - 3 * 86_400_000L
        val n = Note(title = "Bins", reminderAt = past, repeat = 1); m.upsert(n)
        assertTrue(m.note(n.id)!!.reminderAt!! > System.currentTimeMillis()); assertTrue(r.calls.last().startsWith("set ${n.id}"))
        // Went off while ENotes was locked.
        val s = m.vault.open(m.vault.unlockWithPassword(pw)); m.settled(); s.save(n); m.lock(); assertEquals(UnlockResult.Ok, m.unlockWithPassword(pw))
        assertTrue(m.note(n.id)!!.reminderAt!! > System.currentTimeMillis())
        val am = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.app.AlarmManager::class.java))
        val real = uk.jj.enotes.system.AndroidReminders(ctx); real.schedule("x", past, 2); assertEquals(1, am.scheduledAlarms.size)
        real.schedule("y", past, 0); assertEquals(1, am.scheduledAlarms.size); real.cancelAll(); assertEquals(0, am.scheduledAlarms.size)
    }

    // ---------- Locking and tries ----------

    @Test fun anExcusedTripIsShortAndUsedOnce() {
        var now = 0L; var auto = 30_000L; var locks = 0; val timers = mutableListOf<Pair<Long, () -> Unit>>()
        val a = AwayLock({ now }, { auto }, { ms, f -> timers += (now + ms) to f }) { locks++ }
        a.hold(); now += 500; a.left(); now += 60_000; a.back(); assertEquals("a minute in the picker is fine", 0, locks)
        a.left(); now += 60_000; a.back(); assertEquals("the next trip is not excused", 1, locks)
        a.hold(); now += 120_000; a.left(); now += 60_000; a.back(); assertEquals("the picker never opened", 2, locks)
        a.hold(); a.left(); now += AwayLock.HOLD_LASTS; timers.last().second(); assertEquals("gone too long", 3, locks)
        a.back(); auto = 0; val before = locks; a.left(); assertEquals("straight away", before + 1, locks)
    }

    @Test fun newTriesAreNoticedWhenTheLogIsFull() {
        val m = rig().m
        repeat(100) { m.vault.logWrongTry("PIN", time = 1000L + it) }
        m.markTriesSeen(); assertEquals(0, m.newTryCount())
        m.vault.logWrongTry("PIN", time = 5000L); assertEquals(100, m.wrongTryCount()); assertEquals(1, m.newTryCount())
        m.vault.logWrongTry("PIN", time = 1500L); assertEquals("clock put back", 2, m.newTryCount())
        m.settings.update { it.copy(seenTries = 98, seenTryTimes = emptySet()) }; assertEquals("from 1.2", 2, m.newTryCount())
    }

    @Test fun aPinIsAlwaysSomethingTheLockScreenTakes() {
        assertNotNull(secretProblem("horse battery", true)); assertNotNull(secretProblem("12345678901234567", true)); assertNull(secretProblem("5839201746", true))
    }

    // ---------- Ink and colours ----------

    @Test fun pagesCanBeUndoneToo() {
        fun s(x: Float) = Stroke.build(Tool.Pen, 0, 3f, listOf(x, x, 1f))
        val k = InkPages(listOf(emptyList()))
        k.set(0, listOf(s(1f))); k.addPage(); k.set(1, listOf(s(2f))); k.removeLastPage()
        assertEquals(1, k.pages.size); k.undo(); assertEquals(listOf(1, 1), k.pages.map { it.size })
        repeat(5) { k.undo() }; assertEquals(1, k.pages.size); assertTrue(k.isEmpty)
        repeat(9) { k.redo() }; assertEquals(1, k.pages.size); assertEquals(1, k.pages[0].size)
        k.removeLastPage(); assertEquals("the only page stays", 1, k.pages.size)
    }

    @Test fun zoomedInkStaysWithinItsLimit() {
        assertEquals(1000 to 1400, inkRaster(1000, 1400))
        val (w, h) = inkRaster(5600, 7900); assertTrue(w.toLong() * h <= MAX_INK_PIXELS); assertEquals(5600f / 7900, w.toFloat() / h, 0.01f)
    }

    @Test fun textOnColourIsAlwaysReadable() {
        for ((name, col) in ACCENTS) for (mode in ThemeMode.entries) for (dark in listOf(false, true)) {
            val c = enColours(mode, dark, col)
            assertTrue("$name $mode", contrast(c.onAccent, c.accentFill) >= 4.5); assertTrue(contrast(c.onDanger, c.dangerFill) >= 4.5)
        }
        assertEquals(NOTE_COLOURS.size, NOTE_COLOUR_NAMES.size); assertEquals(FOLDER_COLOURS.size, FOLDER_COLOUR_NAMES.size); assertEquals(INK_COLOURS.size, INK_COLOUR_NAMES.size)
    }
}
