// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.enotes.ENotesApp
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Attachment
import uk.jj.enotes.data.json
import uk.jj.enotes.ink.DrawingDoc
import uk.jj.enotes.ink.InkRender
import uk.jj.enotes.ink.Paper
import uk.jj.enotes.media.ImageTools
import uk.jj.enotes.media.PdfTools
import uk.jj.enotes.media.PlainFiles
import uk.jj.enotes.media.Thumbs
import uk.jj.enotes.media.humanDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Decrypts and shrinks a picture of an attachment, caching it in memory. */
suspend fun loadThumb(model: AppModel, a: Attachment, maxSide: Int): Bitmap? = withContext(Dispatchers.Default) {
    val key = "${a.id}:$maxSide"
    Thumbs.cache.get(key)?.let { return@withContext it }
    val bmp = runCatching {
        when (a.type) {
            AttKind.Image -> ImageTools.decode(model.readBlob(a.id), maxSide)
            AttKind.Drawing -> {
                val doc = json.decodeFromString<DrawingDoc>(String(model.readBlob(a.id)))
                val page = doc.pages.first()
                val bg = page.image?.let { ImageTools.decode(model.readBlob(it), maxSide) }
                InkRender.renderPage(page, Paper.entries[doc.bg], maxSide, 0xFFFFFFFF.toInt(), 0xFFDDE3EE.toInt(), bg)
            }
            AttKind.Pdf -> PdfTools.open(model.readBlob(a.id)).use { it.render(0, maxSide) }
            else -> null
        }
    }.getOrNull()
    if (bmp != null) Thumbs.cache.put(key, bmp)
    bmp
}

fun forgetThumbs(id: String) { Thumbs.cache.snapshot().keys.filter { it.startsWith("$id:") }.forEach { Thumbs.cache.remove(it) } }

fun noteName(prefix: String) = prefix + " " + SimpleDateFormat("d MMM HH:mm", Locale.UK).format(Date())

/** Copies an attachment to a private temporary file and hands it to another app. */
suspend fun shareOut(ctx: Context, model: AppModel, a: Attachment, open: Boolean) {
    val f = PlainFiles.shared(safeName(a.name))
    withContext(Dispatchers.IO) { f.outputStream().use { model.readBlobTo(a.id, it) } }
    val uri = FileProvider.getUriForFile(ctx, "uk.jj.enotes.files", f)
    val intent = if (open) Intent(Intent.ACTION_VIEW).setDataAndType(uri, a.mime)
    else Intent(Intent.ACTION_SEND).setType(a.mime).putExtra(Intent.EXTRA_STREAM, uri)
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    (ctx.applicationContext as ENotesApp).holdLock = true
    runCatching { ctx.startActivity(Intent.createChooser(intent, if (open) "Open with" else "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun safeName(n: String) = n.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "file" }

/** Warns before anything leaves the encryption. */
@Composable
fun LeaveWarning(what: String, onOk: () -> Unit, onCancel: () -> Unit) {
    val c = LocalEN.current
    Dialog1("Leave the encryption?", onCancel, "Continue", onOk) {
        Text("$what makes an unencrypted copy that the other app can keep, back up or upload. ENotes cannot take it back.", color = c.muted)
    }
}

@Composable
fun SaveCopyLauncher(a: Attachment?, onDone: (Boolean) -> Unit): () -> Unit {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val cs = rememberCoroutineScope()
    val app = ctx.applicationContext as ENotesApp
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(a?.mime ?: "application/octet-stream")) { uri: Uri? ->
        app.holdLock = false
        if (uri == null || a == null) return@rememberLauncherForActivityResult
        cs.launch {
            val ok = runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { model.readBlobTo(a.id, it) } }.isSuccess
            onDone(ok)
        }
    }
    return { if (a != null) { app.holdLock = true; launcher.launch(a.name) } }
}

// ---------------- Picture viewer ----------------

@Composable
fun ImageScreen(noteId: String, attId: String, nav: Nav) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val cs = rememberCoroutineScope()
    val a = model.note(noteId)?.attachments?.firstOrNull { it.id == attId }
    if (a == null) { LaunchedEffect(Unit) { nav.pop() }; return }
    var broken by remember { mutableStateOf(false) }
    val bmp by produceState<Bitmap?>(null, attId) { value = loadThumb(model, a, 2560); broken = value == null }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var warn by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var saved by remember { mutableStateOf<String?>(null) }
    val save = SaveCopyLauncher(a) { ok -> saved = if (ok) "Saved a copy" else "Could not save" }
    val state = rememberTransformableState { z, pan, _ ->
        scale = (scale * z).coerceIn(1f, 6f)
        offset = if (scale == 1f) Offset.Zero else offset + pan
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        bmp?.let { b ->
            Image(b.asImageBitmap(), a.name, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().transformable(state)
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f }, onTap = { chrome = !chrome }) }
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y })
        } ?: if (broken) Text("This photo can't be shown. Its file is damaged, or was saved empty by an earlier version of ENotes. If you still have the original, add it again.",
            color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(40.dp))
        else CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
        if (chrome) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
                Text(a.name, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f))
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).navigationBarsPadding().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                ViewerAction(Icons.Rounded.Draw, "Mark up") { nav.replace(Route.Drawing(noteId, null, markUp = attId)) }
                ViewerAction(Icons.Rounded.Download, "Save copy") { save() }
                ViewerAction(Icons.Rounded.Share, "Share") { warn = true }
                ViewerAction(Icons.Rounded.Delete, "Remove") { del = true }
            }
            saved?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(12.dp)) }
        }
    }
    LaunchedEffect(saved) { if (saved != null) { delay(1800); saved = null } }
    if (warn) LeaveWarning("Sharing this photo", { warn = false; cs.launch { shareOut(ctx, model, a, open = false) } }, { warn = false })
    if (del) Dialog1("Remove this photo?", { del = false }, "Remove", { del = false; model.deleteAttachment(noteId, attId); nav.pop() }, danger = true) {
        Text("It is taken out of the note and wiped.", color = LocalEN.current.muted)
    }
}

@Composable
private fun ViewerAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = Color.White)
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---------------- Voice recording ----------------

private class BytesSource(private val b: ByteArray) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= b.size) return -1
        val n = minOf(size.toLong(), b.size - position).toInt()
        System.arraycopy(b, position.toInt(), buffer, offset, n); return n
    }
    override fun getSize() = b.size.toLong()
    override fun close() { b.fill(0) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerSheet(a: Attachment, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: () -> Unit) {
    val model = LocalModel.current
    val c = LocalEN.current
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(a.durationMs) }
    var speed by remember { mutableFloatStateOf(1f) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(a.id) {
        runCatching {
            val bytes = model.readBlob(a.id)
            MediaPlayer().apply {
                setDataSource(BytesSource(bytes)); prepare()
                setOnCompletionListener { playing = false; pos = 0; seekTo(0) }
                dur = duration.toLong(); start(); playing = true
            }
        }.onSuccess { player = it }.onFailure { err = "This recording could not be played." }
    }
    LaunchedEffect(playing) { while (playing) { pos = player?.currentPosition?.toLong() ?: 0; delay(100) } }
    DisposableEffect(Unit) { onDispose { player?.release(); player = null } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            Text(a.name, style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Voice recording · encrypted", style = MaterialTheme.typography.bodySmall, color = c.muted)
            err?.let { Note1(it, warn = true) }
            Slider(value = if (dur > 0) pos.toFloat() / dur else 0f, onValueChange = { v -> pos = (v * dur).toLong(); player?.seekTo(pos.toInt()) },
                colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent), modifier = Modifier.padding(top = 14.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(humanDuration(pos), style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.weight(1f))
                Text(humanDuration(dur), style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = {
                    speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; 2f -> 0.75f; else -> 1f }
                    player?.let { p -> runCatching { val was = p.isPlaying; p.playbackParams = p.playbackParams.setSpeed(speed); if (!was) p.pause() } }
                }) { Text("${speed}x", color = c.accent) }
                Box(Modifier.size(64.dp).clip(CircleShape).background(c.accentFill).clickable {
                    player?.let { p -> if (p.isPlaying) { p.pause(); playing = false } else { p.start(); playing = true } }
                }, contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", tint = c.onAccent, modifier = Modifier.size(34.dp))
                }
                Row {
                    IconButton(onClick = onSave) { Icon(Icons.Rounded.Download, "Save a copy", tint = c.text) }
                    IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Remove", tint = c.danger) }
                }
            }
        }
    }
}

/**
 * Records with the microphone. The temporary file is encrypted and wiped as soon as you stop. If ENotes locks while
 * recording, what there is so far is stopped and put in the note rather than thrown away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecorderSheet(noteId: String, onDismiss: () -> Unit, onSaved: (Attachment) -> Unit) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    var refused by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; refused = !it }
    var rec by remember { mutableStateOf<MediaRecorder?>(null) }
    var file by remember { mutableStateOf<java.io.File?>(null) }
    var paused by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    val levels = remember { mutableStateListOf<Float>() }
    var err by remember { mutableStateOf<String?>(null) }

    fun start() {
        err = null
        val f = PlainFiles.temp("m4a")
        runCatching {
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(128_000); r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.absolutePath)
            r.prepare(); r.start()
            r
        }.onSuccess { rec = it; file = f }.onFailure { f.delete(); err = "The microphone could not be started. Another app may be using it." }
    }

    /** Stops, and returns the finished recording if it is worth keeping. Always leaves the microphone free. */
    fun stop(keep: Boolean): Attachment? {
        val r = rec; val f = file
        rec = null; file = null
        val ended = r != null && runCatching { r.stop() }.isSuccess
        r?.release()
        if (f == null) return null
        if (!keep || !ended || elapsed < 500 || f.length() == 0L) { PlainFiles.wipe(f); return null }
        val att = Attachment(kind = AttKind.Audio.code, name = noteName("Voice note"), mime = "audio/mp4", durationMs = elapsed, size = f.length())
        model.putFileLater(att.id, PlainFiles.keep(f))
        return att
    }
    fun discard() { stop(false); onDismiss() }
    fun save() {
        val long = elapsed >= 500
        val att = stop(true)
        if (att != null) onSaved(att) else if (long) { elapsed = 0; err = "That recording could not be saved." } else onDismiss()
    }

    LaunchedEffect(allowed) { if (allowed && rec == null) start() else if (!allowed && !refused) ask.launch(android.Manifest.permission.RECORD_AUDIO) }
    LaunchedEffect(rec, paused) {
        var last = System.currentTimeMillis()
        while (rec != null && !paused) {
            delay(80)
            val now = System.currentTimeMillis(); elapsed += now - last; last = now
            levels.add(((rec?.maxAmplitude ?: 0) / 32767f).coerceIn(0.02f, 1f)); if (levels.size > 60) levels.removeAt(0)
        }
    }
    DisposableEffect(Unit) {
        val remove = model.onBeforeLock { stop(true)?.let { model.attachToNote(noteId, it) } }
        onDispose { remove(); stop(false) }
    }

    ModalBottomSheet(onDismissRequest = { discard() }, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (!allowed) "Microphone needed" else if (rec == null) "Not recording" else if (paused) "Paused" else "Recording", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text(humanDuration(elapsed), style = MaterialTheme.typography.displaySmall, color = if (paused) c.muted else c.danger, modifier = Modifier.padding(top = 8.dp))
            Canvas(Modifier.fillMaxWidth().height(64.dp).padding(vertical = 8.dp)) {
                val bw = size.width / 60f
                levels.forEachIndexed { i, v ->
                    val h = size.height * v
                    drawRoundRect(c.accent, topLeft = Offset(i * bw + bw * 0.2f, (size.height - h) / 2), size = androidx.compose.ui.geometry.Size(bw * 0.6f, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(bw, bw))
                }
            }
            err?.let { Note1(it, warn = true) }
            if (!allowed) Note1("Allow the microphone to record. Recordings are encrypted the moment you stop.")
            if (rec == null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { if (allowed) start() else ask.launch(android.Manifest.permission.RECORD_AUDIO) }) { Text("Try again", color = c.accent) }
                if (!allowed) TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Text("Open Settings", color = c.accent) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { discard() }) { Icon(Icons.Rounded.Close, "Discard", tint = c.muted) }
                Box(Modifier.size(72.dp).clip(CircleShape).background(if (rec != null) c.dangerFill else c.danger.copy(alpha = 0.35f)).clickable(enabled = rec != null) { save() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Stop, "Stop and save", tint = c.onDanger, modifier = Modifier.size(36.dp))
                    }
                IconButton(onClick = {
                    rec?.let { r -> runCatching { if (paused) r.resume() else r.pause() }.onSuccess { paused = !paused } }
                }, enabled = rec != null) { Icon(if (paused) Icons.Rounded.Mic else Icons.Rounded.Pause, if (paused) "Resume" else "Pause", tint = c.text) }
            }
            Text("Stop saves it into the note, encrypted.", style = MaterialTheme.typography.bodySmall, color = c.faint, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** Options for a PDF or other file in a note. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileSheet(noteId: String, a: Attachment, nav: Nav, onDismiss: () -> Unit, onRemove: () -> Unit) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val cs = rememberCoroutineScope()
    var warn by remember { mutableStateOf<Boolean?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    val save = SaveCopyLauncher(a) { ok -> msg = if (ok) "Saved a copy." else "Could not save." }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
            Text(a.name, style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.padding(horizontal = 12.dp))
            Text("${uk.jj.enotes.media.humanSize(a.size)} · encrypted inside ENotes", style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            msg?.let { Note1(it) }
            Spacer(Modifier.height(8.dp))
            if (a.type == AttKind.Pdf) Row1("Open and write on it", "Opens inside ENotes, nothing leaves the encryption", Icons.Rounded.Draw, onClick = { onDismiss(); nav.push(Route.Pdf(noteId, a.id)) })
            Row1("Open in another app", "Makes an unencrypted copy for that app", Icons.AutoMirrored.Rounded.OpenInNew, onClick = { warn = true })
            Row1("Share", "Makes an unencrypted copy", Icons.Rounded.Share, onClick = { warn = false })
            Row1("Save a copy to the phone", "Choose where; the copy is not encrypted", Icons.Rounded.Download, onClick = { save() })
            Row1("Remove from note", "Wipes it", Icons.Rounded.Delete, danger = true, onClick = onRemove)
        }
    }
    warn?.let { open ->
        LeaveWarning(if (open) "Opening it in another app" else "Sharing it", { warn = null; cs.launch { shareOut(ctx, model, a, open) } }, { warn = null })
    }
}
