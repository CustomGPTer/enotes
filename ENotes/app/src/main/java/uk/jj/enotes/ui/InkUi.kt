// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixNormal
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as DStroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import uk.jj.enotes.ink.InkRender
import uk.jj.enotes.ink.PAGE_W
import uk.jj.enotes.ink.Stroke
import uk.jj.enotes.ink.Tool

val INK_COLOURS = listOf(0xFF111318, 0xFF5B6472, 0xFF3D6BFF, 0xFFE5484D, 0xFF2BAA5C, 0xFFF08A24, 0xFF8E5CF7, 0xFFFFD43B, 0xFFE0559B, 0xFFFFFFFF).map { it.toInt() }

val INK_COLOUR_NAMES = listOf("Black", "Grey", "Blue", "Red", "Green", "Orange", "Violet", "Yellow", "Pink", "White")

/** Pen settings shared by every page. */
@Stable
class InkTools {
    var tool by mutableStateOf(Tool.Pen)
    var penOnly by mutableStateOf(false)
    val colour = mutableStateListOf(0xFF111318.toInt(), 0xFF5B6472.toInt(), 0xFFFFD43B.toInt(), 0, 0, 0xFFE5484D.toInt())
    val width = mutableStateListOf(4f, 3f, 24f, 18f, 0f, 10f)
    var laserStyle by mutableIntStateOf(0) // 0 line, 1 outline, 2 dot
    var laserRainbow by mutableStateOf(true)
    fun c() = colour[tool.ordinal]
    fun w() = width[tool.ordinal]
}

/** One page's ink with undo, used by drawings and PDFs. */
class InkPages(initial: List<List<Stroke>>) {
    val pages = mutableStateListOf<List<Stroke>>().apply { addAll(initial) }
    // Each step remembers every page, so adding or deleting a page can be undone just like a line. The pages themselves are
    // shared, not copied, so this costs next to nothing.
    private val undo = ArrayDeque<List<List<Stroke>>>()
    private val redo = ArrayDeque<List<List<Stroke>>>()
    var version by mutableIntStateOf(0)
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    private fun step(change: () -> Unit) {
        undo.addLast(pages.toList()); if (undo.size > 200) undo.removeFirst()
        redo.clear(); change(); version++
    }
    private fun show(p: List<List<Stroke>>) {
        // Only what differs is touched, so untouched pages are not redrawn.
        while (pages.size > p.size) pages.removeAt(pages.size - 1)
        p.forEachIndexed { i, s -> if (i >= pages.size) pages.add(s) else if (pages[i] !== s) pages[i] = s }
        version++
    }

    fun set(page: Int, strokes: List<Stroke>) = step {
        while (pages.size <= page) pages.add(emptyList())
        pages[page] = strokes
    }
    fun addPage() = step { pages.add(emptyList()) }
    fun removeLastPage() { if (pages.size > 1) step { pages.removeAt(pages.size - 1) } }
    fun undo() { undo.removeLastOrNull()?.let { redo.addLast(pages.toList()); show(it) } }
    fun redo() { redo.removeLastOrNull()?.let { undo.addLast(pages.toList()); show(it) } }
    val isEmpty get() = pages.all { it.isEmpty() }
}

/** The most pixels a page's ink is drawn at. Zoomed in further than this it is stretched, instead of taking hundreds of megabytes. */
const val MAX_INK_PIXELS = 6_000_000

/** How big to draw a page's ink that covers [w] by [h] on screen. */
fun inkRaster(w: Int, h: Int, max: Int = MAX_INK_PIXELS): Pair<Int, Int> {
    val px = w.toLong() * h
    if (px <= max) return w to h
    val s = kotlin.math.sqrt(max.toDouble() / px)
    return (w * s).toInt().coerceAtLeast(1) to (h * s).toInt().coerceAtLeast(1)
}

/** A page's finished ink as one picture. A new line is drawn onto the picture that is already there; anything else redraws it. */
private class InkCache {
    var bmp: Bitmap? = null
    private var drawn: List<Stroke> = emptyList()
    private var left: Set<Int> = emptySet()

    fun show(strokes: List<Stroke>, without: Set<Int>, size: IntSize): Bitmap? {
        if (size.width == 0 || size.height == 0) return null
        val (w, h) = inkRaster(size.width, size.height)
        val old = bmp?.takeIf { it.width == w && it.height == h }
        val added = old != null && without.isEmpty() && left.isEmpty() && strokes.size > drawn.size && drawn.indices.all { drawn[it] === strokes[it] }
        val b = old ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (old != null && !added) b.eraseColor(0)
        val cv = android.graphics.Canvas(b); val sc = w / PAGE_W
        strokes.forEachIndexed { i, s -> if (i !in without && (!added || i >= drawn.size)) InkRender.draw(cv, s, sc) }
        bmp = b; drawn = strokes; left = without
        return b
    }
}

private class Laser(val pts: List<Offset>, val end: Long)

/**
 * A page you can write on. [heightUnits] is the page height when the width is 1000 units.
 * Two fingers are left alone so the page can be scrolled and zoomed around it.
 */
@Composable
fun InkPage(
    index: Int,
    ink: InkPages,
    tools: InkTools,
    heightUnits: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    background: DrawScope.() -> Unit = {},
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val strokes = ink.pages.getOrElse(index) { emptyList() }
    val live = remember { mutableStateListOf<Float>() }
    var erased by remember { mutableStateOf<List<Stroke>?>(null) }
    val lasso = remember { mutableStateListOf<Offset>() }
    var picked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    // Which list of lines the lasso picked from. After an undo or a rub-out the numbers would mean different lines, so the choice is dropped.
    var pickedFrom by remember { mutableStateOf<List<Stroke>?>(null) }
    val selected = if (pickedFrom === strokes) picked else emptySet()
    fun pick(s: Set<Int>, from: List<Stroke>) { picked = s; pickedFrom = from }
    var drag by remember { mutableStateOf(Offset.Zero) }
    val lasers = remember { mutableStateListOf<Laser>() }
    val liveLaser = remember { mutableStateListOf<Offset>() }
    var tick by remember { mutableLongStateOf(0L) }
    val c = LocalEN.current

    // Committed ink is drawn once into a picture and reused.
    val cache = remember { InkCache() }
    val cached: Bitmap? = remember(strokes, size, selected, erased) { cache.show(erased ?: strokes, selected, size) }

    LaunchedEffect(lasers.size, liveLaser.size) {
        while (lasers.isNotEmpty() || liveLaser.isNotEmpty()) {
            tick = withFrameMillis { it }
            val now = System.currentTimeMillis()
            lasers.removeAll { it.end + 900 < now }
        }
    }
    LaunchedEffect(tools.tool) { if (tools.tool != Tool.Lasso) pick(emptySet(), strokes) }

    val sc = if (size.width > 0) size.width / PAGE_W else 1f
    Box(modifier) {
        Canvas(
            Modifier.fillMaxWidth().aspectRatioUnits(heightUnits).onSizeChanged { size = it }
                .pointerInput(enabled, tools.tool, tools.penOnly, selected, strokes) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val stylus = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                        if (tools.penOnly && !stylus) return@awaitEachGesture
                        val unit = size.width / PAGE_W
                        // The S Pen's side button held down while drawing rubs out, as does a stylus's eraser end.
                        val sideButton = stylus && (currentEvent.buttons.isPrimaryPressed || currentEvent.buttons.isSecondaryPressed)
                        val tool = if (down.type == PointerType.Eraser || (sideButton && tools.tool != Tool.Laser)) Tool.Eraser else tools.tool
                        fun u(o: Offset) = Offset(o.x / unit, o.y / unit)
                        val selBounds = if (selected.isNotEmpty()) selected.map { strokes[it].bounds() }.reduce { a, b -> android.graphics.RectF(a).apply { union(b) } } else null
                        val start = u(down.position)
                        val moving = tool == Tool.Lasso && selBounds != null && selBounds.contains(start.x, start.y)
                        if (tool == Tool.Lasso && !moving) { pick(emptySet(), strokes); lasso.clear() }
                        live.clear(); liveLaser.clear()
                        var work = strokes
                        fun addPoint(o: Offset, pr: Float) {
                            val p = u(o)
                            when (tool) {
                                Tool.Eraser -> { val left = work.filterNot { it.hits(p.x, p.y, tools.w()) }; if (left.size != work.size) { work = left; erased = left } }
                                Tool.Lasso -> if (moving) drag = p - start else lasso.add(p)
                                Tool.Laser -> liveLaser.add(p)
                                else -> { live.add(p.x); live.add(p.y); live.add(if (stylus) pr.coerceIn(0.05f, 1f) else 0.6f) }
                            }
                        }
                        addPoint(down.position, down.pressure)
                        down.consume()
                        var cancelled = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.changes.size > 1) { cancelled = true; break } // second finger: scrolling or zooming
                            val ch = ev.changes.first()
                            if (!ch.pressed) break
                            if (ch.position != ch.previousPosition) addPoint(ch.position, ch.pressure)
                            ch.consume()
                        }
                        if (cancelled) { live.clear(); lasso.clear(); erased = null; drag = Offset.Zero; liveLaser.clear(); return@awaitEachGesture }
                        when (tool) {
                            Tool.Eraser -> { if (work.size != strokes.size) ink.set(index, work); erased = null }
                            Tool.Lasso -> if (moving) {
                                val d = drag; drag = Offset.Zero
                                if (d != Offset.Zero) { val moved = strokes.mapIndexed { i, s -> if (i in selected) s.moved(d.x, d.y) else s }; ink.set(index, moved); pick(selected, moved) }
                            } else {
                                pick(InkRender.selectWithLasso(strokes, lasso.map { it.x to it.y }), strokes); lasso.clear()
                            }
                            Tool.Laser -> { lasers.add(Laser(liveLaser.toList(), System.currentTimeMillis())); liveLaser.clear() }
                            else -> if (live.isNotEmpty()) { ink.set(index, strokes + Stroke.build(tool, tools.c(), tools.w(), live.toList())); live.clear() }
                        }
                    }
                },
            onDraw = {
                background()
                cached?.let { drawImage(it.asImageBitmap(), dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt())) }
                val s = this.size.width / PAGE_W
                drawIntoCanvas { cv ->
                    if (selected.isNotEmpty()) {
                        cv.nativeCanvas.save(); cv.nativeCanvas.translate(drag.x * s, drag.y * s)
                        selected.forEach { i -> strokes.getOrNull(i)?.let { InkRender.draw(cv.nativeCanvas, it, s) } }
                        cv.nativeCanvas.restore()
                    }
                    if (live.size >= 3) {
                        val t = tools.tool
                        InkRender.draw(cv.nativeCanvas, Stroke.build(t, tools.c(), tools.w(), live.toList()), s)
                    }
                }
                if (lasso.size > 1) {
                    val p = androidx.compose.ui.graphics.Path().apply { moveTo(lasso[0].x * s, lasso[0].y * s); lasso.drop(1).forEach { lineTo(it.x * s, it.y * s) } }
                    drawPath(p, c.accent, style = DStroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
                }
                if (selected.isNotEmpty()) {
                    val b = selected.mapNotNull { strokes.getOrNull(it)?.bounds() }.reduce { a, x -> android.graphics.RectF(a).apply { union(x) } }
                    drawRect(c.accent, Offset((b.left + drag.x) * s, (b.top + drag.y) * s), Size(b.width() * s, b.height() * s),
                        style = DStroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
                }
                // Laser pointer trails fade away on their own.
                @Suppress("UNUSED_EXPRESSION") tick
                val now = System.currentTimeMillis()
                (lasers.map { it.pts to ((1f - (now - it.end) / 900f).coerceIn(0f, 1f)) } + listOf(liveLaser.toList() to 1f)).forEach { (pts, alpha) ->
                    if (pts.isEmpty() || alpha <= 0f) return@forEach
                    val wpx = tools.width[Tool.Laser.ordinal] * s
                    when (tools.laserStyle) {
                        2 -> { val last = pts.last(); drawCircle(laserColour(tools, pts.size), wpx * 0.9f, Offset(last.x * s, last.y * s), alpha); drawCircle(Color.White, wpx * 0.35f, Offset(last.x * s, last.y * s), alpha) }
                        else -> for (i in 1 until pts.size) {
                            val a = Offset(pts[i - 1].x * s, pts[i - 1].y * s); val b = Offset(pts[i].x * s, pts[i].y * s)
                            val col = laserColour(tools, i)
                            if (tools.laserStyle == 1) {
                                drawLine(col, a, b, wpx, StrokeCap.Round, alpha = alpha)
                                drawLine(Color.White, a, b, wpx * 0.45f, StrokeCap.Round, alpha = alpha)
                            } else drawLine(col, a, b, wpx, StrokeCap.Round, alpha = alpha)
                        }
                    }
                }
            },
        )
        if (selected.isNotEmpty()) Row(Modifier.align(Alignment.TopCenter).padding(8.dp).clip(RoundedCornerShape(16.dp)).background(c.card).border(1.dp, c.cardBorder, RoundedCornerShape(16.dp))) {
            SmallAction(Icons.Rounded.Delete, "Delete", c.danger) { ink.set(index, strokes.filterIndexed { i, _ -> i !in selected }) }
            SmallAction(Icons.Rounded.Done, "Done", c.accent) { pick(emptySet(), strokes) }
        }
    }
}

private fun laserColour(t: InkTools, i: Int): Color =
    if (t.laserRainbow) Color(android.graphics.Color.HSVToColor(floatArrayOf((i * 9f) % 360f, 0.85f, 1f))) else Color(t.colour[Tool.Laser.ordinal])

private fun Modifier.aspectRatioUnits(h: Float) = this.aspectRatio(PAGE_W / h)

@Composable
private fun SmallAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(Modifier.clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(label, color = tint, style = MaterialTheme.typography.labelLarge)
    }
}

/** Paper lines drawn behind the ink. */
fun DrawScope.paperLines(paper: uk.jj.enotes.ink.Paper, colour: Color) {
    drawIntoCanvas { InkRender.paper(it.nativeCanvas, paper, size.width, size.height, android.graphics.Color.argb((colour.alpha * 255).toInt(), (colour.red * 255).toInt(), (colour.green * 255).toInt(), (colour.blue * 255).toInt())) }
}

/** Pens along the bottom. Tap the chosen pen again for colours and thickness. */
@Composable
fun InkToolbar(tools: InkTools, onUndo: () -> Unit, onRedo: () -> Unit, canUndo: Boolean, canRedo: Boolean) {
    val c = LocalEN.current
    var settings by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(c.card)) {
        if (settings) Box(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) { ToolSettings(tools) }
        Box(Modifier.fillMaxWidth().padding(horizontal = 0.dp).background(c.cardBorder).size(1.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(
                Tool.Pen to Icons.Rounded.Create, Tool.Pencil to Icons.Rounded.Edit, Tool.Highlighter to Icons.Rounded.BorderColor,
                Tool.Eraser to Icons.Rounded.AutoFixNormal, Tool.Lasso to Icons.Rounded.Gesture, Tool.Laser to Icons.Rounded.Highlight,
            ).forEach { (t, icon) ->
                val active = tools.tool == t
                Box(Modifier.padding(horizontal = 3.dp).size(48.dp).clip(RoundedCornerShape(14.dp)).background(if (active) c.accentSoft else Color.Transparent)
                    .clickable { if (active) settings = !settings else { tools.tool = t; settings = false } }, contentAlignment = Alignment.Center) {
                    Icon(icon, t.name, tint = if (active) c.accent else c.text)
                    if (t in listOf(Tool.Pen, Tool.Pencil, Tool.Highlighter)) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(9.dp).clip(CircleShape).background(Color(tools.colour[t.ordinal])).border(1.dp, c.cardBorder, CircleShape))
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(1.dp, 28.dp).background(c.cardBorder))
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).clickable(enabled = canUndo, onClick = onUndo), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.Undo, "Undo", tint = if (canUndo) c.text else c.faint)
            }
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).clickable(enabled = canRedo, onClick = onRedo), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.Redo, "Redo", tint = if (canRedo) c.text else c.faint)
            }
        }
    }
}

@Composable
private fun ToolSettings(tools: InkTools) {
    val c = LocalEN.current
    val t = tools.tool
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Text(when (t) { Tool.Pen -> "Pen"; Tool.Pencil -> "Pencil"; Tool.Highlighter -> "Highlighter"; Tool.Eraser -> "Eraser"; Tool.Lasso -> "Lasso"; Tool.Laser -> "Laser pointer" },
            style = MaterialTheme.typography.titleMedium, color = c.text)
        when (t) {
            Tool.Lasso -> Note1("Draw a loop around ink to select it. Drag inside the box to move it, or delete it.")
            Tool.Eraser -> {
                Note1("Rub over a line to remove it. With an S Pen, the pen's eraser end works too.")
                WidthSlider(tools, 6f, 60f)
            }
            Tool.Laser -> {
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("Line", "Outline", "Dot").forEachIndexed { i, label -> Chip(label, tools.laserStyle == i) { tools.laserStyle = i } }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(tools.laserRainbow, { tools.laserRainbow = true }, colors = RadioButtonDefaults.colors(selectedColor = c.accent)); Text("Rainbow", color = c.text)
                    Spacer(Modifier.width(16.dp))
                    RadioButton(!tools.laserRainbow, { tools.laserRainbow = false }, colors = RadioButtonDefaults.colors(selectedColor = c.accent)); Text("Single colour", color = c.text)
                }
                if (!tools.laserRainbow) Swatches(tools)
                WidthSlider(tools, 4f, 30f)
                Note1("The laser line fades after a moment and is never saved.")
            }
            else -> { Swatches(tools); WidthSlider(tools, if (t == Tool.Highlighter) 10f else 1f, if (t == Tool.Highlighter) 60f else 20f) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Draw with S Pen only", color = c.text, modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(tools.penOnly, { tools.penOnly = it }, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = c.accent))
        }
        Text("When on, your finger scrolls and the pen writes. Two fingers always scroll and zoom.", style = MaterialTheme.typography.bodySmall, color = c.muted)
    }
}

@Composable
private fun Swatches(tools: InkTools) {
    Swatches(INK_COLOURS, INK_COLOUR_NAMES, tools.colour[tools.tool.ordinal], Modifier.padding(top = 10.dp)) { tools.colour[tools.tool.ordinal] = it }
}

@Composable
private fun WidthSlider(tools: InkTools, min: Float, max: Float) {
    val c = LocalEN.current
    var v by remember(tools.tool) { mutableFloatStateOf(tools.width[tools.tool.ordinal]) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Size", color = c.muted, modifier = Modifier.width(44.dp))
        Slider(v, { v = it; tools.width[tools.tool.ordinal] = it }, valueRange = min..max, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent))
    }
}
