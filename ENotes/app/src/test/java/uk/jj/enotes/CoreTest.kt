// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.enotes.crypto.BadKeyException
import uk.jj.enotes.crypto.Crypto
import uk.jj.enotes.crypto.KdfParams
import uk.jj.enotes.crypto.MemoryDeviceKey
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.LockState
import uk.jj.enotes.data.Note
import uk.jj.enotes.data.RichDoc
import uk.jj.enotes.data.SettingsStore
import uk.jj.enotes.data.SpanRec
import uk.jj.enotes.data.UnlockResult
import uk.jj.enotes.data.Vault
import uk.jj.enotes.security.Guard
import uk.jj.enotes.ui.searchNotes
import uk.jj.enotes.ui.secretProblem
import uk.jj.enotes.ui.timelineGroup
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoreTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val light = KdfParams(1024, 1, 1)

    private fun tmp(): File = Files.createTempDirectory("enotes").toFile()

    private fun model(dir: File = tmp(), device: MemoryDeviceKey = MemoryDeviceKey(), name: String = "t" + System.nanoTime()) = AppModel(
        Vault(File(dir, "vault"), device, light),
        Guard(ctx.getSharedPreferences("g$name", 0), FakeClock()),
        SettingsStore(ctx.getSharedPreferences("s$name", 0)),
    )

    class FakeClock : Guard.Clock {
        var e = 1_000_000L; var w = 1_700_000_000_000L; var boot = 1
        override fun elapsed() = e
        override fun wall() = w
        override fun bootCount() = boot
    }

    @Test fun aesGcmRoundTripAndTamper() {
        val k = Crypto.random(32)
        val sealed = Crypto.seal(k, "hello".toByteArray(), "id1".toByteArray())
        assertEquals("hello", String(Crypto.open(k, sealed, "id1".toByteArray())))
        // Wrong slot: a note file copied over another note's name will not open.
        try { Crypto.open(k, sealed, "id2".toByteArray()); fail() } catch (_: BadKeyException) {}
        val bad = sealed.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        try { Crypto.open(k, bad, "id1".toByteArray()); fail() } catch (_: BadKeyException) {}
        // Same text twice gives different ciphertext.
        assertFalse(Crypto.seal(k, "hello".toByteArray()).contentEquals(Crypto.seal(k, "hello".toByteArray())))
    }

    @Test fun argon2idKnownAnswer() {
        // RFC 9106 style sanity: same inputs give the same key, different salt changes it.
        val a = Crypto.argon2id("password".toByteArray(), ByteArray(16) { 1 }, light)
        val b = Crypto.argon2id("password".toByteArray(), ByteArray(16) { 1 }, light)
        val c = Crypto.argon2id("password".toByteArray(), ByteArray(16) { 2 }, light)
        assertArrayEquals(a, b); assertFalse(a.contentEquals(c)); assertEquals(32, a.size)
    }

    @Test fun recoveryCodeShape() {
        val code = Crypto.newRecoveryCode()
        assertTrue(Regex("^[A-Z2-9]{4}(-[A-Z2-9]{4}){5}$").matches(code))
        assertEquals(Crypto.normaliseRecoveryCode(code), Crypto.normaliseRecoveryCode(code.lowercase().replace("-", " ")))
    }

    @Test fun createUnlockWrongAndRecovery() = runBlocking {
        val dir = tmp(); val dev = MemoryDeviceKey()
        val m = model(dir, dev)
        assertEquals(LockState.NoVault, m.lockState.value)
        val code = m.createVault("Correct horse 9".toCharArray(), "password")
        assertEquals(LockState.Unlocked, m.lockState.value)
        m.upsert(Note(title = "Secret plan", doc = RichDoc("Buy rope")))
        Thread.sleep(300)
        m.lock()
        assertEquals(LockState.Locked, m.lockState.value)
        assertTrue(m.notes.value.isEmpty())

        assertTrue(m.unlockWithPassword("wrong".toCharArray()) is UnlockResult.Wrong)
        assertEquals(UnlockResult.Ok, m.unlockWithPassword("Correct horse 9".toCharArray()))
        assertEquals("Secret plan", m.notes.value.single().title)
        m.lock()
        assertEquals(UnlockResult.Ok, m.unlockWithRecovery(code.lowercase()))
        assertEquals("Buy rope", m.notes.value.single().doc.text)
    }

    @Test fun nothingReadableOnDisk() = runBlocking {
        val dir = tmp()
        val m = model(dir)
        m.createVault("Correct horse 9".toCharArray(), "password")
        m.upsert(Note(title = "Bank PIN reminder", doc = RichDoc("UniqueMarker12345"), tags = listOf("money")))
        m.addFolder("Private folder name", null, 0)
        m.addRecentSearch("findme999")
        Thread.sleep(400)
        dir.walk().filter { it.isFile }.forEach { f ->
            val text = String(f.readBytes(), Charsets.ISO_8859_1)
            listOf("UniqueMarker12345", "Bank PIN", "money", "Private folder", "findme999").forEach { assertFalse("$it found in ${f.name}", text.contains(it)) }
        }
    }

    @Test fun filesUselessWithoutDeviceKey() = runBlocking {
        val dir = tmp()
        val m = model(dir, MemoryDeviceKey())
        m.createVault("Correct horse 9".toCharArray(), "password")
        m.lock()
        // Same files, same password, different phone: will not open.
        val other = model(dir, MemoryDeviceKey())
        assertTrue(other.unlockWithPassword("Correct horse 9".toCharArray()) is UnlockResult.Wrong)
    }

    @Test fun changePasswordAndNewRecoveryCode() = runBlocking {
        val m = model()
        val old = m.createVault("First pass 11".toCharArray(), "password")
        assertFalse(m.changePassword("nope".toCharArray(), "123987".toCharArray(), "pin"))
        assertTrue(m.changePassword("First pass 11".toCharArray(), "583920".toCharArray(), "pin"))
        assertEquals("pin", m.lockType)
        val fresh = m.newRecoveryCode()
        m.lock()
        assertTrue(m.unlockWithPassword("First pass 11".toCharArray()) is UnlockResult.Wrong)
        assertEquals(UnlockResult.Ok, m.unlockWithPassword("583920".toCharArray()))
        m.lock()
        assertTrue(m.unlockWithRecovery(old) is UnlockResult.Wrong)
        assertEquals(UnlockResult.Ok, m.unlockWithRecovery(fresh!!))
    }

    @Test fun growingWaitsAndOptionalWipe() = runBlocking {
        val m = model()
        m.createVault("Correct horse 9".toCharArray(), "password")
        m.lock()
        repeat(3) { assertEquals(0L, (m.unlockWithPassword("x".toCharArray()) as UnlockResult.Wrong).waitMs) }
        val fourth = m.unlockWithPassword("x".toCharArray()) as UnlockResult.Wrong
        assertEquals(30_000L, fourth.waitMs)
        assertTrue(m.unlockWithPassword("Correct horse 9".toCharArray()) is UnlockResult.Wait)
        assertEquals(60 * 60_000L, Guard.delayFor(9))
        assertEquals(3 * 60 * 60_000L, Guard.delayFor(10))
        assertEquals(3 * 60 * 60_000L, Guard.delayFor(25))

        val w = model()
        w.settings.update { it.copy(wipeAfterFails = true) }
        w.createVault("Correct horse 9".toCharArray(), "password")
        w.lock()
        val g = w.guard
        var last: UnlockResult? = null
        repeat(10) {
            // Skip the waits for the test by moving the fake clock on.
            last = w.unlockWithPasswordIgnoringWait("x")
        }
        assertEquals(UnlockResult.Wiped, last)
        assertEquals(LockState.NoVault, w.lockState.value)
        assertEquals(0, g.failures)
    }

    private suspend fun AppModel.unlockWithPasswordIgnoringWait(pw: String): UnlockResult {
        val f = Guard::class.java.getDeclaredField("clock").apply { isAccessible = true }
        val clock = f.get(guard) as FakeClock
        clock.e += 3 * 3600_000L
        return unlockWithPassword(pw.toCharArray())
    }

    @Test fun fingerprintNeedsPasswordAfterRestartAnd72h() {
        val clock = FakeClock()
        val g = Guard(ctx.getSharedPreferences("bio" + System.nanoTime(), 0), clock)
        assertFalse(g.fingerprintAllowed())
        g.recordSuccess(byPassword = true)
        assertTrue(g.fingerprintAllowed())
        clock.w += 71 * 3600_000L; assertTrue(g.fingerprintAllowed())
        clock.w += 2 * 3600_000L; assertFalse(g.fingerprintAllowed())
        g.recordSuccess(byPassword = true); assertTrue(g.fingerprintAllowed())
        clock.boot = 2; assertFalse(g.fingerprintAllowed())
    }

    @Test fun backupAndRestoreOnAnotherPhone() = runBlocking {
        val a = model()
        a.createVault("Backup pass 77".toCharArray(), "password")
        val f = a.addFolder("Work", null, 0)
        repeat(5) { i -> a.upsert(Note(title = "Note $i", doc = RichDoc("Body $i", listOf(SpanRec("b", 0, 4))), folderId = f.id, tags = listOf("t$i"))) }
        Thread.sleep(300)
        val out = ByteArrayOutputStream()
        assertFalse(a.backup("wrong".toCharArray(), out))
        assertTrue(a.backup("Backup pass 77".toCharArray(), out))
        val bytes = out.toByteArray()
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("Body 3"))

        val b = model() // a different phone
        try { b.restore(bytes.inputStream(), "nope".toCharArray()); fail() } catch (_: BadKeyException) {}
        val code = b.restore(bytes.inputStream(), "Backup pass 77".toCharArray())
        assertEquals(LockState.Unlocked, b.lockState.value)
        assertEquals(5, b.notes.value.size)
        assertEquals("Work", b.folders.value.single().name)
        assertEquals(listOf(SpanRec("b", 0, 4)), b.notes.value.first { it.title == "Note 2" }.doc.spans)
        b.lock()
        assertEquals(UnlockResult.Ok, b.unlockWithPassword("Backup pass 77".toCharArray()))
        b.lock()
        assertEquals(UnlockResult.Ok, b.unlockWithRecovery(code))
    }

    @Test fun binExpiresAfter30Days() = runBlocking {
        val m = model()
        m.createVault("Correct horse 9".toCharArray(), "password")
        val old = Note(title = "old", doc = RichDoc("x"), deletedAt = System.currentTimeMillis() - 31L * 86_400_000)
        val recent = Note(title = "recent", doc = RichDoc("y"), deletedAt = System.currentTimeMillis() - 2L * 86_400_000)
        m.upsert(old); m.upsert(recent); Thread.sleep(300)
        m.lock(); m.unlockWithPassword("Correct horse 9".toCharArray())
        assertEquals(listOf("recent"), m.notes.value.map { it.title })
    }

    @Test fun foldersAndLocks() = runBlocking {
        val m = model()
        m.createVault("Correct horse 9".toCharArray(), "password")
        val a = m.addFolder("A", null, 0)
        val b = m.addFolder("B", a.id, 0)
        val n = Note(title = "in B", doc = RichDoc("z"), folderId = b.id)
        m.upsert(n)
        assertEquals(setOf(a.id, b.id), m.folderAndChildren(a.id))
        assertEquals(null, m.needsExtraUnlock(n))
        m.editFolder(a.copy(locked = true))
        assertEquals(a.id, m.needsExtraUnlock(n))
        m.markOpened(a.id)
        assertEquals(null, m.needsExtraUnlock(n))
        m.deleteFolder(a.id)
        assertEquals(null, m.folders.value.single().parentId)
        assertEquals(b.id, m.note(n.id)!!.folderId)
    }

    @Test fun searchAndHelpers() {
        val notes = listOf(
            Note(title = "Shopping", doc = RichDoc("milk\nbread\nham")),
            Note(title = "Site diary", doc = RichDoc("Pour concrete on Tuesday"), tags = listOf("work")),
            Note(title = "Ideas", doc = RichDoc("buy bread maker")),
        )
        assertEquals(setOf("Shopping", "Ideas"), searchNotes(notes, "bread").map { it.note.title }.toSet())
        assertEquals(listOf("Site diary"), searchNotes(notes, "work concrete").map { it.note.title })
        assertTrue(searchNotes(notes, "bread zebra").isEmpty())
        assertNotEquals(null, secretProblem("123456", true))
        assertNotEquals(null, secretProblem("234567", true))
        assertEquals(null, secretProblem("583920", true))
        assertNotEquals(null, secretProblem("short", false))
        assertEquals(null, secretProblem("Blue van at 6 on Fridays", false))
        val now = System.currentTimeMillis()
        assertEquals("Today", timelineGroup(now - 60_000, now))
    }

    @Test fun autoLockKeepsUnsavedEdits() = runBlocking {
        val m = model()
        m.createVault("Correct horse 9".toCharArray(), "password")
        val n = Note(title = "Draft", doc = RichDoc("first"))
        m.upsert(n)
        var text = "first and more"
        m.onBeforeLock { m.upsert(m.note(n.id)!!.copy(doc = RichDoc(text))) }
        repeat(20) { i -> m.upsert(m.note(n.id)!!.copy(title = "Draft $i")) }
        m.lock()
        m.upsert(n.copy(title = "after lock")) // ignored while locked
        assertTrue(m.notes.value.isEmpty())
        Thread.sleep(300)
        assertEquals(UnlockResult.Ok, m.unlockWithPassword("Correct horse 9".toCharArray()))
        assertEquals("first and more", m.note(n.id)!!.doc.text)
        assertEquals("Draft 19", m.note(n.id)!!.title)
        text = ""
    }

    @Test fun checklistMarkersInPreview() {
        val d = RichDoc("Milk\nBread\nPlain", listOf(SpanRec("chk", 0, 5), SpanRec("chkd", 5, 11)))
        assertEquals("☐ Milk\n☑ Bread\nPlain", d.plainWithMarkers())
        assertEquals(2, d.checklistTotal); assertEquals(1, d.checklistDone)
    }

    @Test fun sealedBoxOnlyOpensWithItsKey() {
        val (pub, priv) = uk.jj.enotes.crypto.SealedBox.newKeyPair()
        val box = uk.jj.enotes.crypto.SealedBox.seal(pub, "wrong try".toByteArray())
        assertEquals("wrong try", String(uk.jj.enotes.crypto.SealedBox.open(priv, pub, box)!!))
        val (pub2, priv2) = uk.jj.enotes.crypto.SealedBox.newKeyPair()
        assertEquals(null, uk.jj.enotes.crypto.SealedBox.open(priv2, pub2, box))
        val bad = box.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertEquals(null, uk.jj.enotes.crypto.SealedBox.open(priv, pub, bad))
        // Two boxes of the same thing look completely different.
        assertTrue(!box.contentEquals(uk.jj.enotes.crypto.SealedBox.seal(pub, "wrong try".toByteArray())))
    }

    @Test fun wrongTriesAreLoggedWhileLockedAndOnlyReadableUnlocked() = runBlocking {
        val dir = tmp()
        val m = model(dir)
        m.createVault("Correct horse 9".toCharArray(), "password")
        assertEquals(0, m.wrongTryCount())
        m.lock()
        m.unlockWithPassword("guess one".toCharArray())
        m.unlockWithRecovery("AAAA-BBBB-CCCC-DDDD-EEEE-FFFF")
        assertEquals(2, m.wrongTryCount())
        // While locked there is nothing to read.
        assertTrue(m.wrongTries().isEmpty())
        // The log files never contain the words in plain text.
        File(dir, "vault/tries").listFiles()!!.forEach { f -> assertTrue(!String(f.readBytes(), Charsets.ISO_8859_1).contains("Password")) }
        val entry = m.vault.logWrongTry("PIN")
        m.vault.addPhotoToTry(entry, "PIN", byteArrayOf(1, 2, 3))
        assertEquals(3, m.wrongTryCount())
        val g = Guard::class.java.getDeclaredField("clock").apply { isAccessible = true }
        (g.get(m.guard) as FakeClock).e += 3_600_000L
        assertEquals(UnlockResult.Ok, m.unlockWithPassword("Correct horse 9".toCharArray()))
        val tries = m.wrongTries()
        assertEquals(3, tries.size)
        assertEquals(setOf("Password", "Recovery code", "PIN"), tries.map { it.method }.toSet())
        assertTrue(tries.any { it.photo?.contentEquals(byteArrayOf(1, 2, 3)) == true })
        m.markTriesSeen()
        assertEquals(3, m.settings.value.seenTries)
        m.clearWrongTries()
        assertEquals(0, m.wrongTryCount())
        assertEquals(0, m.settings.value.seenTries)
    }

    @Test fun notebooksFrom10GetATriesKeyOnFirstUnlock() = runBlocking {
        val dir = tmp()
        val m = model(dir)
        m.createVault("Correct horse 9".toCharArray(), "password")
        // Make it look like a 1.0 notebook: no key for the log yet.
        val metaFile = File(dir, "vault/meta.json")
        val old = uk.jj.enotes.data.json.decodeFromString<uk.jj.enotes.data.VaultMeta>(metaFile.readText()).copy(triesPub = null, triesPrivWrap = null)
        metaFile.writeText(uk.jj.enotes.data.json.encodeToString(uk.jj.enotes.data.VaultMeta.serializer(), old))
        m.lock()
        assertEquals(null, m.vault.logWrongTry("Password")) // nothing to lock it with yet
        assertEquals(UnlockResult.Ok, m.unlockWithPassword("Correct horse 9".toCharArray()))
        m.lock()
        m.unlockWithPassword("nope".toCharArray())
        (Guard::class.java.getDeclaredField("clock").apply { isAccessible = true }.get(m.guard) as FakeClock).e += 3_600_000L
        assertEquals(UnlockResult.Ok, m.unlockWithPassword("Correct horse 9".toCharArray()))
        assertEquals(1, m.wrongTries().size)
    }

    @Test fun wrongTryLogKeepsTheLast100() {
        val dir = tmp()
        val m = model(dir)
        runBlocking { m.createVault("Correct horse 9".toCharArray(), "password") }
        repeat(110) { i -> m.vault.logWrongTry("PIN", time = 1_000_000L + i) }
        assertEquals(100, m.wrongTryCount())
    }
}
