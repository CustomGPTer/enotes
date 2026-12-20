// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

enum class ScanFilter(val label: String) { Document("Document"), Colour("Colour"), Grey("Greyscale"), Original("Original") }

/** Finds a page in a photo, straightens it and cleans it up. Runs entirely on the phone. */
object Scanner {

    /** Corners in picture coordinates: top-left, top-right, bottom-right, bottom-left. */
    fun detect(src: Bitmap): List<PointF> {
        val w = 320
        val scale = src.width.toFloat() / w
        val h = (src.height / scale).roundToInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h); small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()
        val g = IntArray(px.size) { i -> val c = px[i]; (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000 }
        val t = otsu(g)
        // The page is usually the bright region in the middle of the frame.
        val seed = largestBrightNearCentre(g, w, h, t)
        val region = if (seed >= 0) flood(g, w, h, t, seed) else null
        val ok = region != null && region.size > px.size * 0.12 && region.size < px.size * 0.97
        val corners = if (ok) extremes(region!!, w) else null
        val fallback = listOf(PointF(w * 0.05f, h * 0.05f), PointF(w * 0.95f, h * 0.05f), PointF(w * 0.95f, h * 0.95f), PointF(w * 0.05f, h * 0.95f))
        return (corners ?: fallback).map { PointF(it.x * scale, it.y * scale) }
    }

    private fun otsu(g: IntArray): Int {
        val hist = IntArray(256); g.forEach { hist[it.coerceIn(0, 255)]++ }
        val total = g.size; var sum = 0.0
        for (i in 0..255) sum += i * hist[i].toDouble()
        var sumB = 0.0; var wB = 0; var best = 0.0; var th = 128
        for (i in 0..255) {
            wB += hist[i]; if (wB == 0) continue
            val wF = total - wB; if (wF == 0) break
            sumB += i * hist[i].toDouble()
            val mB = sumB / wB; val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; th = i }
        }
        return th
    }

    private fun largestBrightNearCentre(g: IntArray, w: Int, h: Int, t: Int): Int {
        val cx = w / 2; val cy = h / 2
        for (r in 0 until minOf(w, h) / 3 step 3) {
            for (dy in -r..r step maxOf(1, r)) for (dx in -r..r step maxOf(1, r)) {
                val x = cx + dx; val y = cy + dy
                if (x in 0 until w && y in 0 until h && g[y * w + x] > t) return y * w + x
            }
        }
        return -1
    }

    private fun flood(g: IntArray, w: Int, h: Int, t: Int, seed: Int): IntArray {
        val seen = BooleanArray(g.size); val stack = IntArray(g.size); var sp = 0
        val out = ArrayList<Int>()
        stack[sp++] = seed; seen[seed] = true
        while (sp > 0) {
            val i = stack[--sp]; out += i
            val x = i % w; val y = i / w
            if (x > 0 && !seen[i - 1] && g[i - 1] > t) { seen[i - 1] = true; stack[sp++] = i - 1 }
            if (x < w - 1 && !seen[i + 1] && g[i + 1] > t) { seen[i + 1] = true; stack[sp++] = i + 1 }
            if (y > 0 && !seen[i - w] && g[i - w] > t) { seen[i - w] = true; stack[sp++] = i - w }
            if (y < h - 1 && !seen[i + w] && g[i + w] > t) { seen[i + w] = true; stack[sp++] = i + w }
        }
        return out.toIntArray()
    }

    private fun extremes(region: IntArray, w: Int): List<PointF> {
        var tl = region[0]; var tr = region[0]; var br = region[0]; var bl = region[0]
        fun x(i: Int) = i % w
        fun y(i: Int) = i / w
        for (i in region) {
            if (x(i) + y(i) < x(tl) + y(tl)) tl = i
            if (x(i) - y(i) > x(tr) - y(tr)) tr = i
            if (x(i) + y(i) > x(br) + y(br)) br = i
            if (y(i) - x(i) > y(bl) - x(bl)) bl = i
        }
        return listOf(tl, tr, br, bl).map { PointF(x(it).toFloat(), y(it).toFloat()) }
    }

    /** Straightens the page inside the four corners. */
    fun warp(src: Bitmap, q: List<PointF>, maxSide: Int = 2400): Bitmap {
        val top = hypot(q[1].x - q[0].x, q[1].y - q[0].y); val bottom = hypot(q[2].x - q[3].x, q[2].y - q[3].y)
        val left = hypot(q[3].x - q[0].x, q[3].y - q[0].y); val right = hypot(q[2].x - q[1].x, q[2].y - q[1].y)
        var ow = max(top, bottom); var oh = max(left, right)
        val s = minOf(1f, maxSide / max(ow, oh)); ow *= s; oh *= s
        val outW = ow.roundToInt().coerceAtLeast(10); val outH = oh.roundToInt().coerceAtLeast(10)
        val m = Matrix()
        m.setPolyToPoly(
            floatArrayOf(q[0].x, q[0].y, q[1].x, q[1].y, q[2].x, q[2].y, q[3].x, q[3].y), 0,
            floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat()), 0, 4,
        )
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    fun filter(src: Bitmap, f: ScanFilter): Bitmap {
        if (f == ScanFilter.Original) return src
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        val gray = IntArray(px.size) { i -> val c = px[i]; (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000 }
        val sorted = gray.copyOf().also { it.sort() }
        // Ink is the darkest 1%, paper is the 90th percentile. A page that is all one shade is left as it is.
        var lo = sorted[(sorted.size * 0.01).toInt()]; var hi = sorted[(sorted.size * 0.90).toInt().coerceAtMost(sorted.size - 1)]
        if (hi - lo < 50) { lo = 0; hi = 255 }
        fun lv(v: Int) = ((v - lo) * 255 / (hi - lo)).coerceIn(0, 255)
        for (i in px.indices) {
            px[i] = when (f) {
                ScanFilter.Document -> {
                    // Whiten the paper, darken the ink.
                    var v = lv(gray[i]); v = if (v > 170) 255 else (v * v / 170).coerceIn(0, 255)
                    Color.rgb(v, v, v)
                }
                ScanFilter.Grey -> { val v = lv(gray[i]); Color.rgb(v, v, v) }
                else -> { val c = px[i]; Color.rgb(lv(Color.red(c)), lv(Color.green(c)), lv(Color.blue(c))) }
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
