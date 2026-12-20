// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Attachment
import uk.jj.enotes.data.Note
import uk.jj.enotes.data.RichDoc
import uk.jj.enotes.data.SpanRec
import uk.jj.enotes.data.ThemeMode
import uk.jj.enotes.data.json
import uk.jj.enotes.ink.DrawingDoc
import uk.jj.enotes.ink.InkPage
import uk.jj.enotes.ink.Stroke
import uk.jj.enotes.ink.Tool
import uk.jj.enotes.media.ImageTools
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class Stage2ScreensTest {
    init { MainActivity.openingOff = true }
    @get:Rule val rule = createEmptyComposeRule()
    @org.junit.Before fun realPhone() = RealPhone.apply()
    private val app get() = ApplicationProvider.getApplicationContext<ENotesApp>()
    private val model get() = app.model
    private fun shot(name: String) = rule.onRoot().captureRoboImage("build/shots/$name.png")

    private fun photo(): Bitmap {
        val b = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, 1200f, 800f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 520f, 0xFF7FB6F5.toInt(), 0xFFFBD9A6.toInt(), Shader.TileMode.CLAMP) })
        c.drawCircle(880f, 300f, 90f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE9A8.toInt() })
        c.drawPath(Path().apply { moveTo(0f, 560f); quadTo(300f, 380f, 620f, 560f); quadTo(900f, 430f, 1200f, 540f); lineTo(1200f, 800f); lineTo(0f, 800f); close() }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3F7D4E.toInt() })
        c.drawPath(Path().apply { moveTo(0f, 640f); quadTo(500f, 560f, 1200f, 660f); lineTo(1200f, 800f); lineTo(0f, 800f); close() }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2C5E3A.toInt() })
        return b
    }

    private fun sketch(): List<Stroke> {
        val out = mutableListOf<Stroke>()
        fun line(t: Tool, col: Int, w: Float, pts: List<Pair<Float, Float>>) = out.add(Stroke.build(t, col, w, pts.flatMapIndexed { i, (x, y) -> listOf(x, y, 0.4f + 0.5f * sin(i / 6f).let { it * it }) }))
        // A house with a garden path.
        line(Tool.Pen, 0xFF111318.toInt(), 5f, listOf(300f to 700f, 300f to 450f, 500f to 300f, 700f to 450f, 700f to 700f, 300f to 700f))
        line(Tool.Pen, 0xFF3D6BFF.toInt(), 4f, listOf(450f to 700f, 450f to 560f, 550f to 560f, 550f to 700f))
        line(Tool.Pen, 0xFFE5484D.toInt(), 4f, (0..40).map { 360f + 50f * cos(it / 40f * 6.283f) to 520f + 40f * sin(it / 40f * 6.283f) })
        line(Tool.Highlighter, 0xFFFFD43B.toInt(), 30f, listOf(150f to 820f, 850f to 820f))
        line(Tool.Pencil, 0xFF2BAA5C.toInt(), 3f, (0..60).map { 160f + it * 11f to 900f + 18f * sin(it / 3f) })
        line(Tool.Pen, 0xFF111318.toInt(), 3f, listOf(200f to 1050f, 260f to 1000f, 320f to 1060f, 380f to 1000f, 440f to 1060f))
        return out
    }

    private fun seed(): String = runBlocking {
        model.createVault("Correct horse 9".toCharArray(), "password")
        val im = ImageTools.encode(photo())
        val img = Attachment(kind = AttKind.Image.code, name = "Hills.jpg", mime = im.mime, size = im.bytes.size.toLong(), w = im.w, h = im.h)
        model.putBlobBytes(img.id, im.bytes)
        val dd = DrawingDoc(bg = 1, pages = listOf(InkPage(h = 1200f, strokes = sketch())))
        val drawBytes = json.encodeToString(DrawingDoc.serializer(), dd).toByteArray()
        val drw = Attachment(kind = AttKind.Drawing.code, name = "Drawing", mime = "application/x-enotes-drawing", size = drawBytes.size.toLong(), w = 1000, h = 1200)
        model.putBlobBytes(drw.id, drawBytes)
        val aud = Attachment(kind = AttKind.Audio.code, name = "Voice note 22 Nov 07:40", mime = "audio/mp4", durationMs = 83_000, size = 1_300_000)
        model.putBlobBytes(aud.id, ByteArray(10))
        val pdf = Attachment(kind = AttKind.Pdf.code, name = "Site plan rev C.pdf", mime = "application/pdf", pages = 4, size = 2_400_000)
        model.putBlobBytes(pdf.id, ByteArray(10))
        val n = Note(title = "Garden plans", doc = RichDoc("Ideas for the back garden", listOf(SpanRec("h2", 0, 25))), created = System.currentTimeMillis() - 3_600_000)
        model.upsert(n)
        listOf(img, drw, aud, pdf).forEach { model.cursors[n.id] = model.note(n.id)!!.doc.text.length; model.attachToNote(n.id, it) }
        model.upsert(Note(title = "Shopping", doc = RichDoc("Milk\nBread", listOf(SpanRec("chk", 0, 5), SpanRec("chk", 5, 10)))))
        Thread.sleep(400)
        n.id
    }

    @Test fun attachmentsInANote() {
        seed()
        model.settings.update { it.copy(theme = ThemeMode.Light) }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle(); Thread.sleep(500); rule.waitForIdle(); shot("20_home_with_pictures")
            rule.onNodeWithText("Garden plans").performClick(); rule.waitForIdle(); shot("21_note_with_attachments"); repeat(12) { Thread.sleep(250); rule.waitForIdle() }; shot("21_note_with_attachments")
            rule.onNodeWithContentDescription("Insert").performClick(); rule.waitForIdle(); shot("22_insert_menu")
        }
    }

    @Test fun drawingScreen() {
        val id = seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle()
            val drw = model.note(id)!!.attachments.first { it.kind == AttKind.Drawing.code }
            it.onActivity { }
            rule.onNodeWithText("Garden plans").performClick(); rule.waitForIdle()
            // Open the drawing directly through the nav stack, as a tap on it would.
            rule.onNodeWithContentDescription("Back").performClick(); rule.waitForIdle()
            app.model.cursors[id] = 0
            openRoute(uk.jj.enotes.ui.Route.Drawing(id, drw.id))
            rule.waitForIdle(); Thread.sleep(600); rule.waitForIdle(); shot("23_drawing")
            rule.onNodeWithContentDescription("Laser").performClick(); rule.waitForIdle()
            rule.onNodeWithContentDescription("Laser").performClick(); rule.waitForIdle(); shot("24_laser_settings")
        }
    }

    private fun openRoute(r: uk.jj.enotes.ui.Route) { uk.jj.enotes.ui.DebugNav.push?.invoke(r) }
}
