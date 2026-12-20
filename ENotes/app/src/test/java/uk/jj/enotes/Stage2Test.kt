// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import uk.jj.enotes.data.ATT_CHAR
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Attachment
import uk.jj.enotes.data.Note
import uk.jj.enotes.data.RichDoc
import uk.jj.enotes.data.SettingsStore
import uk.jj.enotes.data.SpanRec
import uk.jj.enotes.data.UnlockResult
import uk.jj.enotes.data.Vault
import uk.jj.enotes.data.json
import uk.jj.enotes.editor.EditorLook
import uk.jj.enotes.editor.RichEditText
import uk.jj.enotes.ink.DrawingDoc
import uk.jj.enotes.ink.InkPage
import uk.jj.enotes.ink.InkRender
import uk.jj.enotes.ink.Stroke
import uk.jj.enotes.ink.Tool
import uk.jj.enotes.media.Scanner
import uk.jj.enotes.security.Guard
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class Stage2Test {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun model(dir: File = Files.createTempDirectory("e2").toFile()) = AppModel(
        Vault(File(dir, "vault"), MemoryDeviceKey(), KdfParams(1024, 1, 1)),
        Guard(ctx.getSharedPreferences("g" + System.nanoTime(), 0), CoreTest.FakeClock()),
        SettingsStore(ctx.getSharedPreferences("s" + System.nanoTime(), 0)),
    )

    @Test fun blobStreamingRoundTripAndTamper() {
        val key = Crypto.random(32)
        for (n in listOf(0, 1, 65_535, 65_536, 65_537, 300_001)) {
            val plain = Crypto.random(n)
            val enc = ByteArrayOutputStream().also { BlobCrypto.encrypt(key, "id1", plain.inputStream(), it) }.toByteArray()
            val dec = ByteArrayOutputStream().also { BlobCrypto.decrypt(key, "id1", enc.inputStream(), it) }.toByteArray()
            assertArrayEquals("size $n", plain, dec)
        }
        val plain = Crypto.random(200_000)
        val enc = ByteArrayOutputStream().also { BlobCrypto.encrypt(key, "id1", plain.inputStream(), it) }.toByteArray()
        fun bad(b: ByteArray, id: String = "id1") = try { BlobCrypto.decrypt(key, id, b.inputStream(), ByteArrayOutputStream()); false } catch (_: BadKeyException) { true }
        assertTrue(bad(enc, "other"))                                                // swapped between attachments
        assertTrue(bad(enc.copyOf().also { it[100_000] = (it[100_000] + 1).toByte() })) // changed
        assertTrue(bad(enc.copyOf(65_536 + 16 + 12)))                                // cut short at a piece boundary
        assertTrue(bad(enc.copyOf(enc.size - 5)))                                    // cut short
    }

    @Test fun attachmentsInDocMoveCorrectly() {
        val att = Attachment(kind = AttKind.Image.code, name = "p.jpg", mime = "image/jpeg")
        val d = RichDoc("Hello\nWorld", listOf(SpanRec("b", 0, 5), SpanRec("chk", 6, 11)))
        val (d2, cursor) = d.withAttachment(5, att)
        assertEquals("Hello\n${ATT_CHAR}\nWorld", d2.text)
        assertEquals(listOf(att.id), d2.attachmentIds)
        assertEquals(8, cursor)
        assertTrue(d2.spans.contains(SpanRec("chk", 8, 13)))
        assertTrue(d2.spans.contains(SpanRec("b", 0, 5)))
        val back = d2.withoutAttachment(att.id)
        assertEquals("Hello\nWorld", back.text)
        assertEquals(setOf(SpanRec("b", 0, 5), SpanRec("chk", 6, 11)), back.spans.toSet())
        assertEquals("Hello\n[Photo]\nWorld", d2.plainWithMarkers().replace("☐ ", ""))
    }

    @Test fun editorPlacesAndRemovesAttachments() {
        val e = RichEditText(ctx, EditorLook(2f, 0xFF3D6BFF.toInt(), 0xFF000000.toInt(), 0xFF888888.toInt()))
        e.load(RichDoc("milk", listOf(SpanRec("chk", 0, 4))))
        e.setSelection(4)
        e.insertAttachment("a1", AttKind.Audio.code)
        val doc = e.toDoc()
        assertEquals(listOf("a1"), doc.attachmentIds)
        assertEquals("milk\n${ATT_CHAR}\n", doc.text)
        // The attachment line never becomes a checklist item.
        assertFalse(doc.spans.any { it.k == "chk" && it.s == 5 })
        val e2 = RichEditText(ctx, EditorLook(2f, 0, 0, 0)).apply { load(doc) }
        assertEquals(doc.attachmentIds, e2.toDoc().attachmentIds)
        e2.removeAttachment("a1")
        assertEquals("milk\n", e2.toDoc().text)
        assertTrue(e2.toDoc().attachmentIds.isEmpty())
    }

    @Test fun blobsLiveAndDieWithTheirNotes() = runBlocking {
        val m = model()
        m.createVault("Correct horse 9".toCharArray(), "password")
        val photo = Crypto.random(150_000)
        val att = Attachment(kind = AttKind.Image.code, name = "a.jpg", mime = "image/jpeg", size = photo.size.toLong())
        m.putBlobBytes(att.id, photo)
        val n = Note(title = "With photo")
        m.upsert(n); m.attachToNote(n.id, att)
        assertArrayEquals(photo, m.readBlob(att.id))
        m.putBlobBytes("stray", byteArrayOf(1, 2, 3))         // nothing points at this
        Thread.sleep(200)
        m.lock(); assertEquals(UnlockResult.Ok, m.unlockWithPassword("Correct horse 9".toCharArray()))
        assertTrue(m.hasBlob(att.id)); assertFalse(m.hasBlob("stray"))
        // Removing it from the text then closing the editor wipes the file.
        m.update(n.id) { it.copy(doc = it.doc.withoutAttachment(att.id)) }
        m.pruneAttachments(n.id)
        Thread.sleep(200)
        assertFalse(m.hasBlob(att.id))
        assertTrue(m.note(n.id)!!.attachments.isEmpty())
    }

    @Test fun backupCarriesAttachmentsAndBadFilesChangeNothing() = runBlocking {
        val a = model()
        a.createVault("Backup pass 77".toCharArray(), "password")
        val big = Crypto.random(700_000)
        val att = Attachment(kind = AttKind.Pdf.code, name = "big.pdf", mime = "application/pdf", size = big.size.toLong())
        a.putBlobBytes(att.id, big)
        val n = Note(title = "Doc"); a.upsert(n); a.attachToNote(n.id, att)
        Thread.sleep(200)
        val out = ByteArrayOutputStream()
        assertTrue(a.backup("Backup pass 77".toCharArray(), out))
        val bytes = out.toByteArray()

        val b = model()
        b.createVault("Other 12345678".toCharArray(), "password")
        b.upsert(Note(title = "Keep me")); Thread.sleep(200)
        // Cut-short backup: refused, and b keeps its own notes.
        try { b.restore(bytes.copyOf(bytes.size - 1000).inputStream(), "Backup pass 77".toCharArray()); fail() } catch (_: Exception) {}
        b.lock(); assertEquals(UnlockResult.Ok, b.unlockWithPassword("Other 12345678".toCharArray()))
        assertEquals(listOf("Keep me"), b.notes.value.map { it.title })

        b.restore(bytes.inputStream(), "Backup pass 77".toCharArray())
        assertEquals(listOf("Doc"), b.notes.value.map { it.title })
        assertArrayEquals(big, b.readBlob(att.id))
    }

    @Test fun inkStrokesHitLassoAndSerialise() {
        val s = Stroke.build(Tool.Pen, Color.BLACK, 4f, listOf(100f, 100f, 0.5f, 200f, 100f, 0.6f, 300f, 120f, 1f))
        assertEquals(3, s.count)
        assertTrue(s.hits(150f, 101f, 5f)); assertFalse(s.hits(150f, 200f, 5f))
        val square = listOf(50f to 50f, 350f to 50f, 350f to 200f, 50f to 200f)
        assertEquals(setOf(0), InkRender.selectWithLasso(listOf(s), square))
        val moved = s.moved(10f, 20f)
        assertEquals(110f, moved.x(0), 0.2f); assertEquals(120f, moved.y(0), 0.2f)
        val doc = DrawingDoc(bg = 1, pages = listOf(InkPage(strokes = listOf(s))))
        assertEquals(doc, json.decodeFromString<DrawingDoc>(json.encodeToString(DrawingDoc.serializer(), doc)))
        val bmp = InkRender.renderPage(doc.pages[0], uk.jj.enotes.ink.Paper.Lined, 500, Color.WHITE, Color.LTGRAY)
        assertEquals(500, bmp.width)
    }

    @Test fun scannerFindsAPage() {
        // A white page, tilted, on a dark desk.
        val bmp = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.drawColor(0xFF3A3530.toInt())
        val corners = listOf(250f to 200f, 1000f to 260f, 950f to 1400f, 180f to 1330f)
        c.drawPath(Path().apply { moveTo(corners[0].first, corners[0].second); corners.drop(1).forEach { lineTo(it.first, it.second) }; close() }, Paint().apply { color = Color.WHITE })
        val found = Scanner.detect(bmp)
        corners.zip(found).forEach { (want, got) ->
            assertTrue("corner $want vs $got", abs(want.first - got.x) < 40 && abs(want.second - got.y) < 40)
        }
        val flat = Scanner.warp(bmp, found)
        assertTrue(flat.width in 700..820 && flat.height in 1080..1200)
        val doc = Scanner.filter(flat, uk.jj.enotes.media.ScanFilter.Document)
        assertEquals(Color.WHITE, doc.getPixel(doc.width / 2, doc.height / 2))
    }

    @Test fun importStripsHiddenDetails() {
        val bmp = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val jpeg = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val im = uk.jj.enotes.media.ImageTools.importImage(jpeg, "image/jpeg")
        assertEquals(300, im.w); assertEquals(200, im.h)
        assertFalse(String(im.bytes, Charsets.ISO_8859_1).contains("GPS"))
    }
}
