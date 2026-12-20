// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.editor

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan

/** Colours and sizes the drawn parts use. Shared by every span in one editor. */
class EditorLook(var density: Float, var accent: Int, var text: Int, var muted: Int) {
    fun dp(v: Float) = v * density
    var card: Int = 0xFFF2F3F7.toInt()
    var border: Int = 0xFFE3E5EC.toInt()
    /** Width available for pictures and file cards. */
    var contentWidth: Int = 0
    var attachment: (String) -> uk.jj.enotes.data.Attachment? = { null }
    /** Returns a ready picture, or null and starts loading it (the editor redraws when it arrives). */
    var thumb: (uk.jj.enotes.data.Attachment) -> android.graphics.Bitmap? = { null }
}

// ---- Inline styles (our own classes so pasted or keyboard spans are never saved) ----
interface InlineSpan { val kind: String; val arg: Int; fun copy(): Any }

class BoldS : StyleSpan(Typeface.BOLD), InlineSpan { override val kind = "b"; override val arg = 0; override fun copy() = BoldS() }
class ItalicS : StyleSpan(Typeface.ITALIC), InlineSpan { override val kind = "i"; override val arg = 0; override fun copy() = ItalicS() }
class UnderS : UnderlineSpan(), InlineSpan { override val kind = "u"; override val arg = 0; override fun copy() = UnderS() }
class StrikeS : StrikethroughSpan(), InlineSpan { override val kind = "s"; override val arg = 0; override fun copy() = StrikeS() }
class HiliteS(c: Int) : BackgroundColorSpan(c), InlineSpan { override val kind = "hi"; override val arg = c; override fun copy() = HiliteS(arg) }
class ColourS(c: Int) : ForegroundColorSpan(c), InlineSpan { override val kind = "fg"; override val arg = c; override fun copy() = ColourS(arg) }
class SizeS(pct: Int) : RelativeSizeSpan(pct / 100f), InlineSpan { override val kind = "sz"; override val arg = pct; override fun copy() = SizeS(arg) }

fun inlineFor(kind: String, arg: Int): InlineSpan? = when (kind) {
    "b" -> BoldS(); "i" -> ItalicS(); "u" -> UnderS(); "s" -> StrikeS()
    "hi" -> HiliteS(arg); "fg" -> ColourS(arg); "sz" -> SizeS(arg)
    else -> null
}

// ---- Paragraph types ----
abstract class ParaS(val look: EditorLook) : LeadingMarginSpan {
    abstract val kind: String
    open val arg: Int get() = 0
}

class CheckS(look: EditorLook, val checked: Boolean) : ParaS(look) {
    override val kind get() = if (checked) "chkd" else "chk"
    val margin get() = look.dp(30f).toInt()
    override fun getLeadingMargin(first: Boolean) = margin
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
                                   text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
        if (!first) return
        val size = look.dp(18f)
        val cy = baseline - p.textSize * 0.35f
        val left = x + look.dp(2f)
        val r = RectF(left, cy - size / 2, left + size, cy + size / 2)
        val old = p.color; val oldStyle = p.style; val oldW = p.strokeWidth
        p.isAntiAlias = true
        if (checked) {
            p.style = Paint.Style.FILL; p.color = look.accent
            c.drawRoundRect(r, look.dp(5f), look.dp(5f), p)
            p.style = Paint.Style.STROKE; p.strokeWidth = look.dp(2.2f); p.color = 0xFFFFFFFF.toInt()
            p.strokeCap = Paint.Cap.ROUND
            val path = android.graphics.Path().apply {
                moveTo(r.left + size * 0.24f, r.centerY() + size * 0.02f)
                lineTo(r.left + size * 0.43f, r.centerY() + size * 0.2f)
                lineTo(r.left + size * 0.77f, r.centerY() - size * 0.18f)
            }
            c.drawPath(path, p)
        } else {
            p.style = Paint.Style.STROKE; p.strokeWidth = look.dp(1.8f); p.color = look.muted
            r.inset(look.dp(0.9f), look.dp(0.9f))
            c.drawRoundRect(r, look.dp(5f), look.dp(5f), p)
        }
        p.color = old; p.style = oldStyle; p.strokeWidth = oldW
    }
}

/** Greys out and strikes through a ticked checklist line. */
class DoneTextS(private val look: EditorLook) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        tp.isStrikeThruText = true
        tp.color = look.muted
    }
}

class BulletS(look: EditorLook) : ParaS(look) {
    override val kind = "bul"
    override fun getLeadingMargin(first: Boolean) = look.dp(24f).toInt()
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
                                   text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
        if (!first) return
        val old = p.color; val st = p.style
        p.color = look.accent; p.style = Paint.Style.FILL; p.isAntiAlias = true
        c.drawCircle(x + look.dp(9f), baseline - p.textSize * 0.33f, look.dp(3.2f), p)
        p.color = old; p.style = st
    }
}

class NumberS(look: EditorLook, val n: Int) : ParaS(look) {
    override val kind = "num"
    override val arg get() = n
    override fun getLeadingMargin(first: Boolean) = look.dp(30f).toInt()
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
                                   text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
        if (!first) return
        val old = p.color; val oldB = p.typeface
        p.color = look.accent; p.typeface = Typeface.create(p.typeface, Typeface.BOLD)
        c.drawText("$n.", x + look.dp(2f), baseline.toFloat(), p)
        p.color = old; p.typeface = oldB
    }
}

class QuoteS(look: EditorLook) : ParaS(look) {
    override val kind = "quote"
    override fun getLeadingMargin(first: Boolean) = look.dp(18f).toInt()
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
                                   text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {
        val old = p.color; val st = p.style
        p.color = look.accent; p.style = Paint.Style.FILL
        c.drawRoundRect(RectF(x + look.dp(2f), top.toFloat(), x + look.dp(5.5f), bottom.toFloat()), look.dp(2f), look.dp(2f), p)
        p.color = old; p.style = st
    }
}

/** Headings: bigger and bold. Zero margin so it lines up with body text. */
class HeadingS(look: EditorLook, val level: Int) : ParaS(look) {
    override val kind get() = if (level == 1) "h1" else "h2"
    override fun getLeadingMargin(first: Boolean) = 0
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
                                   text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {}
}

class HeadingTextS(val level: Int) : MetricAffectingSpan() {
    private fun apply(tp: TextPaint) {
        tp.textSize *= if (level == 1) 1.45f else 1.2f
        tp.typeface = Typeface.create(tp.typeface, Typeface.BOLD)
    }
    override fun updateMeasureState(tp: TextPaint) = apply(tp)
    override fun updateDrawState(tp: TextPaint) = apply(tp)
}

fun paraFor(look: EditorLook, kind: String, arg: Int = 0): ParaS? = when (kind) {
    "chk" -> CheckS(look, false)
    "chkd" -> CheckS(look, true)
    "bul" -> BulletS(look)
    "num" -> NumberS(look, arg.coerceAtLeast(1))
    "quote" -> QuoteS(look)
    "h1" -> HeadingS(look, 1)
    "h2" -> HeadingS(look, 2)
    else -> null
}

/** A photo, drawing, recording or file shown inside the text. Takes one character (U+FFFC). */
class AttachS(private val look: EditorLook, val id: String, val kind: Int) : android.text.style.ReplacementSpan() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val att get() = look.attachment(id)

    fun heightPx(width: Int): Int {
        val a = att
        return when (uk.jj.enotes.data.AttKind.of(kind)) {
            uk.jj.enotes.data.AttKind.Image, uk.jj.enotes.data.AttKind.Drawing -> {
                val ratio = if (a != null && a.w > 0 && a.h > 0) a.h.toFloat() / a.w else 0.75f
                (width * ratio).toInt().coerceIn(look.dp(80f).toInt(), look.dp(460f).toInt())
            }
            else -> look.dp(68f).toInt()
        }
    }

    private fun width(): Int = if (look.contentWidth > 0) look.contentWidth else look.dp(320f).toInt()

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val w = width()
        if (fm != null) {
            val h = heightPx(w)
            val gap = look.dp(6f).toInt()
            fm.ascent = -h - gap; fm.top = fm.ascent; fm.descent = gap; fm.bottom = gap
        }
        return w
    }

    override fun draw(c: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val w = width().toFloat()
        val h = heightPx(w.toInt()).toFloat()
        val r = RectF(x, y - h, x + w, y.toFloat())
        val rad = look.dp(16f)
        val a = att
        val k = uk.jj.enotes.data.AttKind.of(kind)
        if (k == uk.jj.enotes.data.AttKind.Image || k == uk.jj.enotes.data.AttKind.Drawing) {
            val bmp = a?.let { look.thumb(it) }
            if (bmp != null) {
                c.save()
                c.clipPath(android.graphics.Path().apply { addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW) })
                if (k == uk.jj.enotes.data.AttKind.Drawing) { p.color = 0xFFFFFFFF.toInt(); p.style = Paint.Style.FILL; c.drawRect(r, p) }
                // Fill the card, cropping the picture if needed.
                val sAspect = bmp.width.toFloat() / bmp.height; val dAspect = r.width() / r.height()
                val src = if (sAspect > dAspect) { val cw = bmp.height * dAspect; android.graphics.Rect(((bmp.width - cw) / 2).toInt(), 0, ((bmp.width + cw) / 2).toInt(), bmp.height) }
                          else { val ch = bmp.width / dAspect; android.graphics.Rect(0, ((bmp.height - ch) / 2).toInt(), bmp.width, ((bmp.height + ch) / 2).toInt()) }
                c.drawBitmap(bmp, src, r, Paint(Paint.FILTER_BITMAP_FLAG))
                c.restore()
                p.style = Paint.Style.STROKE; p.strokeWidth = look.dp(1f); p.color = look.border
                c.drawRoundRect(r, rad, rad, p)
                if (k == uk.jj.enotes.data.AttKind.Drawing) badge(c, r, "Drawing")
            } else {
                p.style = Paint.Style.FILL; p.color = look.card; c.drawRoundRect(r, rad, rad, p)
                p.color = look.muted; p.textSize = look.dp(14f); p.textAlign = Paint.Align.CENTER
                c.drawText(if (a == null) "Missing attachment" else "Opening…", r.centerX(), r.centerY(), p)
                p.textAlign = Paint.Align.LEFT
            }
            return
        }
        // Card for recordings and files.
        p.style = Paint.Style.FILL; p.color = look.card; c.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = look.dp(1f); p.color = look.border; c.drawRoundRect(r, rad, rad, p)
        val box = RectF(r.left + look.dp(12f), r.top + look.dp(12f), r.left + look.dp(56f), r.bottom - look.dp(12f))
        p.style = Paint.Style.FILL; p.color = look.accent
        if (k == uk.jj.enotes.data.AttKind.Audio) {
            c.drawCircle(box.centerX(), box.centerY(), box.height() / 2, p)
            p.color = 0xFFFFFFFF.toInt()
            val tri = android.graphics.Path().apply {
                moveTo(box.centerX() - look.dp(5f), box.centerY() - look.dp(8f)); lineTo(box.centerX() + look.dp(9f), box.centerY()); lineTo(box.centerX() - look.dp(5f), box.centerY() + look.dp(8f)); close()
            }
            c.drawPath(tri, p)
        } else {
            c.drawRoundRect(box, look.dp(10f), look.dp(10f), p)
            p.color = 0xFFFFFFFF.toInt(); p.textSize = look.dp(12f); p.isFakeBoldText = true; p.textAlign = Paint.Align.CENTER
            val ext = if (k == uk.jj.enotes.data.AttKind.Pdf) "PDF" else (a?.name?.substringAfterLast('.', "")?.take(4)?.uppercase()?.ifBlank { null } ?: "FILE")
            c.drawText(ext, box.centerX(), box.centerY() + look.dp(4f), p)
            p.isFakeBoldText = false; p.textAlign = Paint.Align.LEFT
        }
        val tx = box.right + look.dp(14f)
        val maxW = r.right - tx - look.dp(12f)
        p.color = look.text; p.textSize = look.dp(15f); p.isFakeBoldText = true
        val title = a?.name ?: "Missing attachment"
        c.drawText(ellipsize(title, maxW), tx, r.centerY() - look.dp(3f), p)
        p.isFakeBoldText = false; p.color = look.muted; p.textSize = look.dp(12.5f)
        val sub = when {
            a == null -> ""
            k == uk.jj.enotes.data.AttKind.Audio -> "Voice recording · " + uk.jj.enotes.media.humanDuration(a.durationMs) + " · tap to play"
            k == uk.jj.enotes.data.AttKind.Pdf -> "${a.pages} page${if (a.pages == 1) "" else "s"} · " + uk.jj.enotes.media.humanSize(a.size) + " · tap to open"
            else -> uk.jj.enotes.media.humanSize(a.size) + " · encrypted"
        }
        c.drawText(ellipsize(sub, maxW), tx, r.centerY() + look.dp(16f), p)
    }

    private fun badge(c: Canvas, r: RectF, label: String) {
        p.textSize = look.dp(11f); p.isFakeBoldText = true
        val tw = p.measureText(label)
        val b = RectF(r.left + look.dp(10f), r.bottom - look.dp(30f), r.left + look.dp(22f) + tw, r.bottom - look.dp(10f))
        p.style = Paint.Style.FILL; p.color = 0xAA000000.toInt(); c.drawRoundRect(b, look.dp(8f), look.dp(8f), p)
        p.color = 0xFFFFFFFF.toInt(); c.drawText(label, b.left + look.dp(6f), b.bottom - look.dp(6f), p)
        p.isFakeBoldText = false
    }

    private fun ellipsize(s: String, maxW: Float): String {
        if (p.measureText(s) <= maxW) return s
        var e = s
        while (e.isNotEmpty() && p.measureText("$e…") > maxW) e = e.dropLast(1)
        return "$e…"
    }
}

/** A link to another note. Tapping it opens that note. */
class LinkS(private val look: EditorLook, val noteId: String) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        tp.color = look.accent
        tp.isUnderlineText = true
    }
}
