// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.enotes.crypto.BadKeyException
import uk.jj.enotes.crypto.Crypto
import uk.jj.enotes.crypto.KdfParams
import uk.jj.enotes.crypto.MemoryDeviceKey
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Attachment
import uk.jj.enotes.data.ENoteFile
import uk.jj.enotes.data.Importers
import uk.jj.enotes.data.Markdown
import uk.jj.enotes.data.Note
import uk.jj.enotes.data.ReminderScheduler
import uk.jj.enotes.data.RichDoc
import uk.jj.enotes.data.SettingsStore
import uk.jj.enotes.data.SmartKind
import uk.jj.enotes.data.SpanRec
import uk.jj.enotes.data.Templates
import uk.jj.enotes.data.UnlockResult
import uk.jj.enotes.data.Vault
import uk.jj.enotes.data.asMarkdown
import uk.jj.enotes.editor.EditorLook
import uk.jj.enotes.editor.RichEditText
import uk.jj.enotes.security.Guard
import uk.jj.enotes.ui.noteFromTemplate
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class Stage3Test {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun model() = AppModel(
        Vault(File(Files.createTempDirectory("e3").toFile(), "vault"), MemoryDeviceKey(), KdfParams(1024, 1, 1)),
        Guard(ctx.getSharedPreferences("g" + System.nanoTime(), 0), CoreTest.FakeClock()),
        SettingsStore(ctx.getSharedPreferences("s" + System.nanoTime(), 0)),
    )
    private val light = KdfParams(1024, 1, 1)

    @Test fun markdownBothWays() {
        val md = "# Plan\n- [ ] Buy **paint** and ~~brushes~~\n- [x] Book ==van==\n1. First\n2. Second\n> A *quote* with <u>line</u>\nPlain [[Other note]]"
        val doc = Markdown.toDoc(md)
        assertEquals("Plan\nBuy paint and brushes\nBook van\nFirst\nSecond\nA quote with line\nPlain Other note", doc.text)
        assertEquals(listOf("h1", "chk", "chkd", "num", "num", "quote"), doc.spans.filter { it.k in RichDoc.PARA_KINDS }.sortedBy { it.s }.map { it.k })
        assertTrue(doc.spans.contains(SpanRec("b", 9, 14)))
        assertTrue(doc.spans.any { it.k == "lnk" && it.v == "Other note" })
        assertEquals(md, Markdown.fromDoc(doc))
    }

    @Test fun templatesFillDatesAndKeepFormatting() {
        val t = Templates.builtIn.first { it.name == "Site diary" }
        val n = noteFromTemplate(t)
        assertFalse(n.title.contains("{date}"))
        assertTrue(n.doc.spans.filter { it.k == "h2" }.all { n.doc.text.substring(it.s, minOf(it.e, n.doc.text.length)).trim().isNotEmpty() })
        val meeting = noteFromTemplate(Templates.builtIn.first { it.name == "Meeting notes" })
        assertFalse(meeting.doc.text.contains("{time}"))
        val bold = meeting.doc.spans.first { it.k == "b" }
        assertEquals("Time:", meeting.doc.text.substring(bold.s, bold.e))
    }

    @Test fun versionHistoryKeepsAndRestores() = runBlocking {
        val m = model()
        m.createVault("Correct horse 9".toCharArray(), "password")
        val n = Note(title = "Draft", doc = RichDoc("one"))
        m.upsert(n)
        m.upsert(m.note(n.id)!!.copy(doc = RichDoc("two")))   // first change: keeps "one"
        m.upsert(m.note(n.id)!!.copy(doc = RichDoc("three"))) // within 10 minutes: no new version
        Thread.sleep(200)
        val v = m.versions(n.id)
        assertEquals(listOf("one"), v.map { it.doc.text })
        m.restoreVersion(n.id, v.first())
        Thread.sleep(200)
        assertEquals("one", m.note(n.id)!!.doc.text)
        assertEquals(listOf("one", "three"), m.versions(n.id).map { it.doc.text })
        // Versions survive a backup and restore.
        val out = ByteArrayOutputStream(); m.backup("Correct horse 9".toCharArray(), out)
        val b = model(); b.restore(out.toByteArray().inputStream(), "Correct horse 9".toCharArray())
        assertEquals(2, b.versions(n.id).size)
    }

    @Test fun remindersScheduleAndClear() = runBlocking {
        val m = model()
        val calls = mutableListOf<String>()
        m.reminders = object : ReminderScheduler {
            override fun schedule(noteId: String, at: Long, repeat: Int) { calls += "set $repeat" }
            override fun cancel(noteId: String) { calls += "cancel" }
        }
        m.createVault("Correct horse 9".toCharArray(), "password")
        val n = Note(title = "Bins"); m.upsert(n)
        m.upsert(m.note(n.id)!!.copy(reminderAt = System.currentTimeMillis() + 3_600_000, repeat = 2))
        m.moveToBin(listOf(n.id))
        assertEquals(listOf("set 2", "cancel"), calls)
        val mon = java.util.Calendar.getInstance().apply { set(2026, 10, 2, 9, 0, 0) }.timeInMillis
        val next = AppModel.nextRepeat(mon, 2, now = mon + 1)!!
        assertEquals(7L * 86_400_000, next - mon)
        assertNull(AppModel.nextRepeat(mon, 0))
    }

    @Test fun protectedNoteFileTravelsWithItsPictures() = runBlocking {
        val a = model(); a.createVault("Correct horse 9".toCharArray(), "password")
        val photo = Crypto.random(90_000)
        val att = Attachment(kind = AttKind.Image.code, name = "p.jpg", mime = "image/jpeg", size = photo.size.toLong())
        a.putBlobBytes(att.id, photo)
        val n = Note(title = "Gift ideas", doc = RichDoc("Socks")); a.upsert(n); a.attachToNote(n.id, att)
        val out = ByteArrayOutputStream()
        ENoteFile.write(a, a.note(n.id)!!, "share pass 1".toCharArray(), out, light)
        assertFalse(String(out.toByteArray(), Charsets.ISO_8859_1).contains("Socks"))

        val b = model(); b.createVault("Other pass 99".toCharArray(), "password")
        try { ENoteFile.read(b, out.toByteArray().inputStream(), "nope".toCharArray()); fail() } catch (_: BadKeyException) {}
        val got = ENoteFile.read(b, out.toByteArray().inputStream(), "share pass 1".toCharArray())
        assertEquals("Gift ideas", got.title)
        val newAtt = got.attachments.single()
        assertFalse(newAtt.id == att.id)
        assertEquals(listOf(newAtt.id), got.doc.attachmentIds)
        assertArrayEquals(photo, b.readBlob(newAtt.id))
    }

    @Test fun googleKeepTakeout() {
        val bmp = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val png = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z ->
            fun put(name: String, b: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(b); z.closeEntry() }
            put("Takeout/Keep/Shopping.json", """{"title":"Shopping","isPinned":true,"isTrashed":false,"isArchived":false,"color":"YELLOW","listContent":[{"text":"Milk","isChecked":false},{"text":"Eggs","isChecked":true}],"labels":[{"name":"Home stuff"}],"userEditedTimestampUsec":1700000000000000,"attachments":[{"filePath":"pic.png","mimetype":"image/png"}]}""".toByteArray())
            put("Takeout/Keep/Old.json", """{"title":"Gone","isTrashed":true,"textContent":"x"}""".toByteArray())
            put("Takeout/Keep/Idea.json", """{"title":"Idea","isArchived":true,"textContent":"Line one\nLine two","userEditedTimestampUsec":1690000000000000}""".toByteArray())
            put("Takeout/Keep/pic.png", png)
            put("Takeout/Keep/Labels.txt", "Home stuff".toByteArray())
        }
        val notes = Importers.fromKeepTakeout(zip.toByteArray().inputStream()).sortedBy { it.note.title }
        assertEquals(listOf("Idea", "Shopping"), notes.map { it.note.title })
        val shop = notes[1]
        assertEquals("Milk\nEggs", shop.note.doc.text)
        assertEquals(1, shop.note.doc.checklistDone); assertEquals(2, shop.note.doc.checklistTotal)
        assertEquals(listOf("Home-stuff"), shop.note.tags); assertTrue(shop.note.pinned)
        assertEquals(1, shop.images.size)
        assertEquals(listOf("archived"), notes[0].note.tags)
        assertEquals(1_690_000_000_000L, notes[0].note.modified)
    }

    @Test fun markdownFilesAndLinks() {
        val existing = listOf(Note(title = "Van service"))
        val n = Importers.fromMarkdown("plan.md", "# Weekend\n- [ ] Sort the [[Van service]]\n- [ ] [[Nowhere]]", existing)
        assertEquals("Weekend", n.title)
        assertEquals(listOf(existing[0].id), n.doc.linkIds)
        assertTrue(n.asMarkdown().startsWith("# Weekend\n\n- [ ] Sort the [[Van service]]"))
        assertEquals("notes", Importers.fromText("notes.txt", "hello").title)
    }

    @Test fun linksInTheEditorAndBacklinks() = runBlocking {
        val e = RichEditText(ctx, EditorLook(2f, 0xFF3D6BFF.toInt(), 0, 0))
        e.load(RichDoc("See "))
        e.setSelection(4)
        e.insertLink(4, "Van service", "abc")
        val d = e.toDoc()
        assertEquals("See Van service ", d.text)
        assertEquals(listOf(SpanRec("lnk", 4, 15, 0, "abc")), d.spans)
        assertEquals(d.spans, RichEditText(ctx, EditorLook(2f, 0, 0, 0)).apply { load(d) }.toDoc().spans)

        val m = model(); m.createVault("Correct horse 9".toCharArray(), "password")
        val target = Note(title = "Van service"); m.upsert(target)
        val src = Note(title = "Weekend", doc = RichDoc("See Van service", listOf(SpanRec("lnk", 4, 15, 0, target.id)))); m.upsert(src)
        assertEquals(listOf("Weekend"), m.backlinks(target.id).map { it.title })
        assertTrue(SmartKind.Linked.matches(src)); assertFalse(SmartKind.Todo.matches(src))
        assertTrue(SmartKind.Todo.matches(Note(doc = RichDoc("a", listOf(SpanRec("chk", 0, 1))))))
    }

    @Test fun pdfExportMakesPages() = runBlocking {
        val m = model(); m.createVault("Correct horse 9".toCharArray(), "password")
        val long = (1..120).joinToString("\n") { "Line $it of a long note" }
        val n = Note(title = "Long", doc = RichDoc(long, listOf(SpanRec("chk", 0, 23))))
        m.upsert(n)
        // The simulated phone used for tests has no PDF writer; skip there, it runs on a real phone.
        val pdf = try { uk.jj.enotes.ui.NotePdf.build(ctx, m, n) } catch (e: IllegalStateException) { org.junit.Assume.assumeTrue("No PDF writer in the test phone", false); return@runBlocking }
        assertTrue(String(pdf, 0, 5, Charsets.ISO_8859_1).startsWith("%PDF"))
        assertTrue(Regex("/Type\\s*/Page[^s]").findAll(String(pdf, Charsets.ISO_8859_1)).count() >= 2)
        @Suppress("UNUSED_VARIABLE") val unlocked = UnlockResult.Ok
    }
}
