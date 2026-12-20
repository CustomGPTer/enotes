// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlinx.serialization.Serializable
import kotlin.math.hypot
import kotlin.math.max

/** Page width is always 1000 units; heights scale with it. Points are stored as x*10, y*10, pressure(0..255). */
const val PAGE_W = 1000f
const val A4_H = 1414f

enum class Tool { Pen, Pencil, Highlighter, Eraser, Lasso, Laser }

@Serializable
data class Stroke(val t: Int, val c: Int, val w: Float, val p: List<Int>) {
    val tool: Tool get() = Tool.entries.getOrElse(t) { Tool.Pen }
    val count: Int get() = p.size / 3
    fun x(i: Int) = p[i * 3] / 10f
    fun y(i: Int) = p[i * 3 + 1] / 10f
    fun pr(i: Int) = p[i * 3 + 2] / 255f

    fun bounds(): RectF {
        if (count == 0) return RectF()
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until count) { l = minOf(l, x(i)); r = maxOf(r, x(i)); t = minOf(t, y(i)); b = maxOf(b, y(i)) }
        return RectF(l - w, t - w, r + w, b + w)
    }

    fun moved(dx: Float, dy: Float): Stroke = copy(p = p.mapIndexed { i, v -> when (i % 3) { 0 -> v + (dx * 10).toInt(); 1 -> v + (dy * 10).toInt(); else -> v } })

    /** True if any part of the stroke passes within [r] units of (x, y). */
    fun hits(px: Float, py: Float, r: Float): Boolean {
        val rr = r + w / 2
        for (i in 0 until count) {
            val x0 = x(i); val y0 = y(i)
            if (hypot(x0 - px, y0 - py) <= rr) return true
            if (i > 0) {
                val x1 = x(i - 1); val y1 = y(i - 1)
                val dx = x0 - x1; val dy = y0 - y1
                val len2 = dx * dx + dy * dy
                if (len2 > 0) {
                    val tt = (((px - x1) * dx + (py - y1) * dy) / len2).coerceIn(0f, 1f)
                    if (hypot(x1 + tt * dx - px, y1 + tt * dy - py) <= rr) return true
                }
            }
        }
        return false
    }

    companion object {
        fun build(tool: Tool, colour: Int, width: Float, pts: List<Float>): Stroke =
            Stroke(tool.ordinal, colour, width, pts.mapIndexed { i, v -> if (i % 3 == 2) (v * 255).toInt().coerceIn(0, 255) else (v * 10).toInt() })
    }
}

@Serializable
data class InkPage(val h: Float = A4_H, val strokes: List<Stroke> = emptyList(), val image: String? = null)

/** A drawing: one or more pages, with a paper style. */
@Serializable
data class DrawingDoc(val bg: Int = 0, val pages: List<InkPage> = listOf(InkPage()))

/** Ink written on a PDF, by page number. */
@Serializable
data class PdfInk(val pages: Map<Int, List<Stroke>> = emptyMap())

enum class Paper(val label: String) { Blank("Blank"), Lined("Lined"), Grid("Squared"), Dots("Dotted") }

object InkRender {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; style = Paint.Style.STROKE }

    /** Draws one stroke. [scale] = pixels per unit. */
    fun draw(c: Canvas, s: Stroke, scale: Float, alpha: Float = 1f) {
        if (s.count == 0) return
        when (s.tool) {
            Tool.Highlighter -> {
                paint.color = s.c; paint.alpha = (255 * 0.38f * alpha).toInt(); paint.strokeWidth = s.w * scale
                paint.strokeCap = Paint.Cap.SQUARE
                c.drawPath(smoothPath(s, scale), paint)
                paint.strokeCap = Paint.Cap.ROUND
            }
            Tool.Pencil -> {
                paint.color = s.c; paint.alpha = (255 * 0.78f * alpha).toInt(); paint.strokeWidth = s.w * scale * 0.8f
                c.drawPath(smoothPath(s, scale), paint)
            }
            else -> {
                paint.color = s.c; paint.alpha = (255 * alpha).toInt()
                if (s.count == 1) {
                    paint.style = Paint.Style.FILL
                    c.drawCircle(s.x(0) * scale, s.y(0) * scale, s.w * scale * (0.4f + 0.6f * s.pr(0)) / 2, paint)
                    paint.style = Paint.Style.STROKE
                    return
                }
                // Width follows pen pressure: draw short smoothed segments.
                var px = s.x(0); var py = s.y(0)
                for (i in 1 until s.count) {
                    val mx = (s.x(i - 1) + s.x(i)) / 2; val my = (s.y(i - 1) + s.y(i)) / 2
                    val pr = (s.pr(i - 1) + s.pr(i)) / 2
                    paint.strokeWidth = max(0.6f, s.w * scale * (0.35f + 0.65f * pr))
                    val path = Path().apply { moveTo(px * scale, py * scale); quadTo(s.x(i - 1) * scale, s.y(i - 1) * scale, mx * scale, my * scale) }
                    c.drawPath(path, paint)
                    px = mx; py = my
                }
                paint.strokeWidth = max(0.6f, s.w * scale * (0.35f + 0.65f * s.pr(s.count - 1)))
                c.drawLine(px * scale, py * scale, s.x(s.count - 1) * scale, s.y(s.count - 1) * scale, paint)
            }
        }
    }

    fun smoothPath(s: Stroke, scale: Float): Path = Path().apply {
        moveTo(s.x(0) * scale, s.y(0) * scale)
        if (s.count == 1) { lineTo(s.x(0) * scale + 0.1f, s.y(0) * scale); return@apply }
        for (i in 1 until s.count) {
            val mx = (s.x(i - 1) + s.x(i)) / 2 * scale; val my = (s.y(i - 1) + s.y(i)) / 2 * scale
            quadTo(s.x(i - 1) * scale, s.y(i - 1) * scale, mx, my)
        }
        lineTo(s.x(s.count - 1) * scale, s.y(s.count - 1) * scale)
    }

    fun paper(c: Canvas, paper: Paper, widthPx: Float, heightPx: Float, lineColour: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lineColour; strokeWidth = max(1f, widthPx / 900f) }
        val step = widthPx / 22f
        when (paper) {
            Paper.Blank -> {}
            Paper.Lined -> { var y = step * 2.5f; while (y < heightPx) { c.drawLine(0f, y, widthPx, y, p); y += step } }
            Paper.Grid -> {
                var y = step; while (y < heightPx) { c.drawLine(0f, y, widthPx, y, p); y += step }
                var x = step; while (x < widthPx) { c.drawLine(x, 0f, x, heightPx, p); x += step }
            }
            Paper.Dots -> {
                p.style = Paint.Style.FILL
                var y = step; while (y < heightPx) { var x = step; while (x < widthPx) { c.drawCircle(x, y, max(1.2f, widthPx / 500f), p); x += step }; y += step }
            }
        }
    }

    /** Renders a whole page to a bitmap (used for thumbnails and exports). */
    fun renderPage(page: InkPage, paper: Paper, widthPx: Int, bgColour: Int, lineColour: Int, image: Bitmap? = null): Bitmap {
        val scale = widthPx / PAGE_W
        val h = (page.h * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(bgColour)
        if (image != null) c.drawBitmap(image, null, RectF(0f, 0f, widthPx.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        else paper(c, paper, widthPx.toFloat(), h.toFloat(), lineColour)
        page.strokes.forEach { draw(c, it, scale) }
        return bmp
    }

    /** Point-in-polygon test for the lasso. */
    fun inside(poly: List<Pair<Float, Float>>, x: Float, y: Float): Boolean {
        var c = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val (xi, yi) = poly[i]; val (xj, yj) = poly[j]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c
            j = i
        }
        return c
    }

    /** Strokes mostly inside the lasso. */
    fun selectWithLasso(strokes: List<Stroke>, poly: List<Pair<Float, Float>>): Set<Int> =
        strokes.indices.filter { i ->
            val s = strokes[i]
            val n = s.count
            if (n == 0 || poly.size < 3) false else (0 until n).count { inside(poly, s.x(it), s.y(it)) } * 2 >= n
        }.toSet()
}
