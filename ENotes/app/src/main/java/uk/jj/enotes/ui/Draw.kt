// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddBox
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import uk.jj.enotes.ENotesApp
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Attachment
import uk.jj.enotes.data.json
import uk.jj.enotes.ink.A4_H
import uk.jj.enotes.ink.DrawingDoc
import uk.jj.enotes.ink.InkPage
import uk.jj.enotes.ink.PAGE_W
import uk.jj.enotes.ink.Paper
import uk.jj.enotes.ink.PdfInk
import uk.jj.enotes.media.ImageTools
import uk.jj.enotes.media.PdfTools

/**
 * Pages you can scroll and pinch to zoom with two fingers, while one finger (or the pen) writes.
 */
@Composable
fun ZoomPages(list: LazyListState, h: ScrollState, zoom: Float, onZoom: (Float) -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.(pageWidth: Dp) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val ev = awaitPointerEvent()
                    if (ev.changes.count { it.pressed } >= 2) {
                        val z = ev.calculateZoom(); val pan = ev.calculatePan()
                        if (z != 1f) onZoom(z)
                        list.dispatchRawDelta(-pan.y); h.dispatchRawDelta(-pan.x)
                        ev.changes.forEach { it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
            }
        },
    ) {
        val pageW = (maxWidth - 24.dp) * zoom
        val viewH = maxHeight
        Box(Modifier.fillMaxSize().horizontalScroll(h, enabled = false)) {
            LazyColumn(state = list, contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 160.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.width(pageW + 24.dp).height(viewH)) { content(pageW) }
        }
    }
}

private fun paperOf(i: Int) = Paper.entries.getOrElse(i) { Paper.Blank }

@Composable
fun DrawingScreen(noteId: String, attId: String?, markUp: String?, nav: Nav) {
    val model = LocalModel.current
    val c = LocalEN.current
    val id = remember { attId ?: uk.jj.enotes.data.newId() }
    val tools = remember { InkTools() }
    var doc by remember { mutableStateOf<DrawingDoc?>(null) }
    var ink by remember { mutableStateOf<InkPages?>(null) }
    var bg by remember { mutableStateOf<Bitmap?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var menu by remember { mutableStateOf(false) }
    var paperDialog by remember { mutableStateOf(false) }
    var startVersion by remember { mutableIntStateOf(-1) }
    val list = rememberLazyListState(); val h = rememberScrollState()

    LaunchedEffect(Unit) {
        val d = when {
            attId != null -> runCatching { json.decodeFromString<DrawingDoc>(String(model.readBlob(attId))) }.getOrElse { DrawingDoc() }
            markUp != null -> {
                val img = model.note(noteId)?.attachments?.firstOrNull { it.id == markUp }
                // Copy the photo so the drawing keeps its own background.
                model.putBlobBytes("$id-bg", model.readBlob(markUp))
                DrawingDoc(pages = listOf(InkPage(h = if (img != null && img.w > 0) PAGE_W * img.h / img.w else A4_H, image = "$id-bg")))
            }
            else -> DrawingDoc(bg = 0)
        }
        d.pages.firstOrNull()?.image?.let { bgId -> bg = withContext(Dispatchers.Default) { runCatching { ImageTools.decode(model.readBlob(bgId), 2400) }.getOrNull() } }
        doc = d; ink = InkPages(d.pages.map { it.strokes }); startVersion = 0
    }

    fun save() {
        val d = doc ?: return; val k = ink ?: return
        val changed = k.version != startVersion
        if (!changed && attId != null) return
        if (k.isEmpty && attId == null && markUp == null) return
        val out = d.copy(pages = d.pages.mapIndexed { i, p -> p.copy(strokes = k.pages.getOrElse(i) { emptyList() }) })
        val bytes = json.encodeToString(out).toByteArray()
        val first = out.pages.first()
        val att = Attachment(id = id, kind = AttKind.Drawing.code, name = if (markUp != null) noteName("Marked-up photo") else noteName("Drawing"),
            mime = "application/x-enotes-drawing", size = bytes.size.toLong(), w = PAGE_W.toInt(), h = first.h.toInt(), pages = out.pages.size)
        startVersion = k.version
        model.saveBlobLater(id, bytes) {
            forgetThumbs(id)
            val existing = model.note(noteId)?.attachments?.firstOrNull { it.id == id }
            when {
                existing != null -> model.updateAttachment(noteId, existing.copy(size = att.size, h = att.h, pages = att.pages))
                markUp != null -> model.replaceAttachment(noteId, markUp, att)
                else -> model.attachToNote(noteId, att)
            }
        }
    }
    DisposableEffect(Unit) {
        val remove = model.onBeforeLock { save() }
        onDispose { remove(); save() }
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Done", tint = c.text) }
            Text(if (markUp != null) "Mark up photo" else "Drawing", style = MaterialTheme.typography.titleLarge, color = c.text, modifier = Modifier.weight(1f))
            if (zoom > 1.01f) Text("${(zoom * 100).toInt()}%", color = c.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 6.dp))
            if (markUp == null) Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = c.text) }
                DropdownMenu(menu, { menu = false }, containerColor = c.card, shape = RoundedCornerShape(18.dp)) {
                    DropdownMenuItem(leadingIcon = { Icon(Icons.Rounded.AddBox, null, tint = c.muted) }, text = { Text("Add a page", color = c.text) }, onClick = {
                        menu = false; doc = doc?.let { it.copy(pages = it.pages + InkPage()) }; ink?.let { it.pages.add(emptyList()); it.version++ }
                    })
                    DropdownMenuItem(leadingIcon = { Icon(Icons.Rounded.GridOn, null, tint = c.muted) }, text = { Text("Paper style", color = c.text) }, onClick = { menu = false; paperDialog = true })
                    if ((doc?.pages?.size ?: 0) > 1) DropdownMenuItem(leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = c.danger) }, text = { Text("Delete last page", color = c.danger) }, onClick = {
                        menu = false; doc = doc?.let { it.copy(pages = it.pages.dropLast(1)) }; ink?.let { it.pages.removeAt(it.pages.size - 1); it.version++ }
                    })
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val d = doc; val k = ink
            if (d == null || k == null) CircularProgressIndicator(color = c.accent, modifier = Modifier.align(Alignment.Center))
            else ZoomPages(list, h, zoom, { zoom = (zoom * it).coerceIn(1f, 4f) }) { pageW ->
                itemsIndexed(d.pages) { i, page ->
                    InkPage(i, k, tools, page.h, enabled = true,
                        modifier = Modifier.requiredWidth(pageW).shadow(4.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp)).background(Color.White)) {
                        val b = if (i == 0) bg else null
                        if (b != null) drawImage(b.asImageBitmap(), dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()))
                        else paperLines(paperOf(d.bg), Color(0xFFDDE3EE))
                    }
                }
            }
        }
        val k = ink
        InkToolbar(tools, { k?.undo() }, { k?.redo() }, k?.canUndo == true, k?.canRedo == true)
    }
    if (paperDialog) ChoiceDialog("Paper style", Paper.entries.map { it.label }, doc?.bg ?: 0, { paperDialog = false }) { i -> doc = doc?.copy(bg = i); ink?.let { it.version++ }; paperDialog = false }
}

@Composable
fun PdfScreen(noteId: String, attId: String, nav: Nav) {
    val model = LocalModel.current
    val c = LocalEN.current
    val ctx = LocalContext.current
    val cs = rememberCoroutineScope()
    val a = model.note(noteId)?.attachments?.firstOrNull { it.id == attId }
    if (a == null) { LaunchedEffect(Unit) { nav.pop() }; return }
    val tools = remember { InkTools() }
    var opened by remember { mutableStateOf<PdfTools.Opened?>(null) }
    var aspects by remember { mutableStateOf<List<Float>>(emptyList()) }
    var ink by remember { mutableStateOf<InkPages?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var annotate by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var startVersion by remember { mutableIntStateOf(0) }
    var exporting by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState(); val h = rememberScrollState()
    val density = LocalDensity.current

    LaunchedEffect(attId) {
        runCatching {
            val o = withContext(Dispatchers.IO) { PdfTools.open(model.readBlob(attId)) }
            val asp = withContext(Dispatchers.Default) { (0 until o.pages).map { o.aspect(it) } }
            val saved = if (model.hasBlob("$attId-ink")) runCatching { json.decodeFromString<PdfInk>(String(model.readBlob("$attId-ink"))) }.getOrNull() else null
            ink = InkPages((0 until o.pages).map { saved?.pages?.get(it) ?: emptyList() })
            aspects = asp; opened = o
        }.onFailure { err = it.message ?: "This PDF could not be opened." }
    }
    fun saveInk() {
        val k = ink ?: return
        if (k.version == startVersion) return
        startVersion = k.version
        val data = PdfInk(k.pages.mapIndexedNotNull { i, s -> if (s.isEmpty()) null else i to s }.toMap())
        model.saveBlobLater("$attId-ink", json.encodeToString(data).toByteArray())
    }
    DisposableEffect(Unit) {
        val remove = model.onBeforeLock { saveInk() }
        onDispose { remove(); saveInk(); opened?.close() }
    }
    val app = ctx.applicationContext as ENotesApp
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        app.holdLock = false
        val o = opened; val k = ink
        if (uri == null || o == null || k == null) return@rememberLauncherForActivityResult
        exporting = true
        cs.launch {
            val ok = runCatching { withContext(Dispatchers.Default) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { PdfTools.flatten(o, k.pages.mapIndexed { i, s -> i to s }.toMap(), it) } } }.isSuccess
            exporting = false; msg = if (ok) "Saved a copy with your writing on it." else "Could not save the copy."
        }
    }
    var warn by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = c.text) }
            Column(Modifier.weight(1f)) {
                Text(a.name, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1)
                Text("${a.pages} page${if (a.pages == 1) "" else "s"} · encrypted", style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            IconButton(onClick = { warn = true }) { Icon(Icons.Rounded.Download, "Save a copy with your writing", tint = c.text) }
            Box(Modifier.padding(end = 6.dp).clip(RoundedCornerShape(14.dp)).background(if (annotate) c.accent else c.accentSoft)
                .clickable { annotate = !annotate }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (annotate) Icons.Rounded.Visibility else Icons.Rounded.Draw, null, tint = if (annotate) Color.White else c.accent, modifier = Modifier.height(18.dp))
                    Text(if (annotate) " Read" else " Write", color = if (annotate) Color.White else c.accent, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        msg?.let { Note1(it) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val o = opened; val k = ink
            when {
                err != null -> Text(err!!, color = c.danger, modifier = Modifier.align(Alignment.Center).padding(30.dp))
                o == null || k == null -> CircularProgressIndicator(color = c.accent, modifier = Modifier.align(Alignment.Center))
                else -> ZoomPages(list, h, zoom, { zoom = (zoom * it).coerceIn(1f, 4f) }) { pageW ->
                    itemsIndexed(aspects) { i, asp ->
                        val px = with(density) { pageW.toPx() }.toInt().coerceIn(200, 2400)
                        val bmp by produceState<Bitmap?>(null, i, px) { value = withContext(Dispatchers.Default) { runCatching { o.render(i, px) }.getOrNull() } }
                        InkPage(i, k, tools, PAGE_W * asp, enabled = annotate,
                            modifier = Modifier.requiredWidth(pageW).shadow(3.dp, RoundedCornerShape(4.dp)).background(Color.White).border(1.dp, c.cardBorder)) {
                            bmp?.let { drawImage(it.asImageBitmap(), dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())) }
                        }
                    }
                }
            }
            if (exporting) CircularProgressIndicator(color = c.accent, modifier = Modifier.align(Alignment.Center))
        }
        val k = ink
        if (annotate) InkToolbar(tools, { k?.undo() }, { k?.redo() }, k?.canUndo == true, k?.canRedo == true)
    }
    if (warn) LeaveWarning("Saving a copy of this PDF", { warn = false; app.holdLock = true; exportLauncher.launch(a.name.removeSuffix(".pdf") + " (annotated).pdf") }, { warn = false })
}
