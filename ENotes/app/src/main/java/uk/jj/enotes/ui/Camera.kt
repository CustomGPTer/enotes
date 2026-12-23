// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PointF
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.enotes.ENotesApp
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Attachment
import uk.jj.enotes.media.ImageTools
import uk.jj.enotes.media.PdfTools
import uk.jj.enotes.media.ScanFilter
import uk.jj.enotes.media.Scanner
import java.io.ByteArrayOutputStream

private fun ImageProxy.uprightBitmap(): Bitmap {
    val b = toBitmap()
    val r = imageInfo.rotationDegrees
    return if (r == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(r.toFloat()) }, true)
}

/**
 * ENotes' own camera. Pictures go straight from the camera into memory and are encrypted;
 * they never appear in your gallery or touch storage unencrypted.
 */
@Composable
fun CameraScreen(noteId: String, scan: Boolean, nav: Nav) {
    val ctx = LocalContext.current
    val model = LocalModel.current
    val cs = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val app = ctx.applicationContext as ENotesApp
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var flash by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    var back by remember { mutableStateOf(true) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(if (scan) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val pages = remember { mutableStateListOf<ByteArray>() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        app.holdLock = false
        if (uri != null) cs.launch {
            shot = withContext(Dispatchers.IO) { runCatching {
                val raw = ctx.contentResolver.openInputStream(uri)!!.use { uk.jj.enotes.data.Importers.readUpTo(it, uk.jj.enotes.data.Importers.MAX_PICTURE) }
                ImageTools.decode(ImageTools.importImage(raw, ctx.contentResolver.getType(uri)).bytes, 3000)
            }.getOrNull() }
            err = if (shot == null) "That photo could not be opened." else null
        }
    }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(android.Manifest.permission.CAMERA) }
    LaunchedEffect(flash) { capture.flashMode = flash }

    fun finishScan() {
        busy = true
        cs.launch {
            val out = ByteArrayOutputStream()
            withContext(Dispatchers.Default) { PdfTools.fromImages(pages.toList(), out) }
            val bytes = out.toByteArray()
            val att = Attachment(kind = AttKind.Pdf.code, name = noteName("Scan") + ".pdf", mime = "application/pdf", size = bytes.size.toLong(), pages = pages.size)
            // The scan goes into the note at the same moment its file is queued, so a lock can't come between them.
            model.saveBlobLater(att.id, bytes)
            model.attachToNote(noteId, att)
            pages.clear(); nav.pop()
        }
    }

    val current = shot
    if (current != null) {
        if (scan) ScanReview(current, pageNo = pages.size + 1, onRetake = { shot = null }, onAccept = { jpeg, more ->
            pages.add(jpeg); shot = null
            if (!more) finishScan()
        })
        else PhotoReview(current, busy, onRetake = { shot = null }) {
            busy = true
            cs.launch {
                val im = withContext(Dispatchers.Default) { ImageTools.encode(current) }
                val att = Attachment(kind = AttKind.Image.code, name = noteName("Photo") + ".jpg", mime = im.mime, size = im.bytes.size.toLong(), w = im.w, h = im.h)
                model.saveBlobLater(att.id, im.bytes)
                model.attachToNote(noteId, att)
                nav.pop()
            }
        }
        return
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (allowed) {
            val pv = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }
            AndroidView(factory = { pv }, modifier = Modifier.fillMaxSize())
            LaunchedEffect(back) {
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    runCatching {
                        val provider = future.get()
                        provider.unbindAll()
                        val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
                        provider.bindToLifecycle(owner, if (back) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA, preview, capture)
                    }.onFailure { err = "The camera could not be started." }
                }, ContextCompat.getMainExecutor(ctx))
            }
            DisposableEffect(back) { onDispose { runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() } } }
        } else Column(Modifier.align(Alignment.Center).padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("ENotes needs the camera for this.", color = Color.White, textAlign = TextAlign.Center)
            Text("Pictures are taken inside ENotes and encrypted straight away. They never go to your gallery.", color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            TextButton(onClick = { ask.launch(android.Manifest.permission.CAMERA) }) { Text("Allow camera", color = Color.White) }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
            Text(if (scan) "Scan document" + if (pages.isNotEmpty()) " · page ${pages.size + 1}" else "" else "Photo", color = Color.White,
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { flash = when (flash) { ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO; ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON; else -> ImageCapture.FLASH_MODE_OFF } }) {
                Icon(when (flash) { ImageCapture.FLASH_MODE_AUTO -> Icons.Rounded.FlashAuto; ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn; else -> Icons.Rounded.FlashOff }, "Flash", tint = Color.White)
            }
        }
        err?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center)) }
        if (scan) Text("Fill the frame with the page, on a darker surface if you can.", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 130.dp))
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 28.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.holdLock = true; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Icon(Icons.Rounded.PhotoLibrary, "Choose from photos", tint = Color.White)
            }
            Box(Modifier.size(78.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(7.dp).clip(CircleShape).background(if (busy) Color.Gray else Color.White)
                .clickable(enabled = allowed && !busy) {
                    busy = true
                    capture.takePicture(ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            cs.launch { shot = withContext(Dispatchers.Default) { image.use { it.uprightBitmap() } }; busy = false }
                        }
                        override fun onError(e: ImageCaptureException) { busy = false; err = "The picture could not be taken." }
                    })
                })
            if (scan && pages.isNotEmpty()) TextButton(onClick = { finishScan() }) { Text("Save (${pages.size})", color = Color.White) }
            else IconButton(onClick = { back = !back }, enabled = !scan) { Icon(Icons.Rounded.Cameraswitch, "Switch camera", tint = if (scan) Color.Transparent else Color.White) }
        }
    }
}

@Composable
private fun PhotoReview(bmp: Bitmap, busy: Boolean, onRetake: () -> Unit, onUse: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Image(bmp.asImageBitmap(), "Photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(24.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            ReviewButton(Icons.Rounded.Refresh, "Retake", false, onRetake)
            if (busy) CircularProgressIndicator(color = Color.White) else ReviewButton(Icons.Rounded.Check, "Use photo", true, onUse)
        }
    }
}

@Composable
private fun ReviewButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, primary: Boolean, onClick: () -> Unit) {
    val c = LocalEN.current
    Row(Modifier.clip(RoundedCornerShape(24.dp)).background(if (primary) c.accentFill else Color.White.copy(alpha = 0.18f)).clickable(onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        val ink = if (primary) c.onAccent else Color.White
        Icon(icon, null, tint = ink); Spacer(Modifier.width(8.dp)); Text(label, color = ink, style = MaterialTheme.typography.labelLarge)
    }
}

/** Shows the found page edges; drag the corners to adjust, pick a look, then add the page. */
@Composable
fun ScanReview(src: Bitmap, pageNo: Int, onRetake: () -> Unit, onAccept: (ByteArray, Boolean) -> Unit) {
    val c = LocalEN.current
    val cs = rememberCoroutineScope()
    val corners = remember(src) { mutableStateListOf<PointF>().apply { addAll(Scanner.detect(src)) } }
    var step by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf(ScanFilter.Document) }
    var busy by remember { mutableStateOf(false) }
    val warped by produceState<Bitmap?>(null, step) { if (step == 1) value = withContext(Dispatchers.Default) { Scanner.warp(src, corners.toList()) } }
    val shown by produceState<Bitmap?>(null, warped, filter) { value = warped?.let { w -> withContext(Dispatchers.Default) { Scanner.filter(w, filter) } } }
    val density = LocalDensity.current

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (step == 1) step = 0 else onRetake() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
            Text(if (step == 0) "Adjust the corners · page $pageNo" else "Choose a look · page $pageNo", color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
            if (step == 0) {
                val bw = with(density) { maxWidth.toPx() }; val bh = with(density) { maxHeight.toPx() }
                val s = minOf(bw / src.width, bh / src.height)
                val ox = (bw - src.width * s) / 2; val oy = (bh - src.height * s) / 2
                fun toScreen(p: PointF) = Offset(ox + p.x * s, oy + p.y * s)
                Image(src.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize().pointerInput(src) {
                    awaitEachGesture {
                        val d = awaitFirstDown()
                        val idx = corners.indices.minByOrNull { (toScreen(corners[it]) - d.position).getDistance() } ?: return@awaitEachGesture
                        if ((toScreen(corners[idx]) - d.position).getDistance() > 60.dp.toPx()) return@awaitEachGesture
                        d.consume()
                        while (true) {
                            val ev = awaitPointerEvent(); val ch = ev.changes.first()
                            if (!ch.pressed) break
                            corners[idx] = PointF(((ch.position.x - ox) / s).coerceIn(0f, src.width.toFloat()), ((ch.position.y - oy) / s).coerceIn(0f, src.height.toFloat()))
                            ch.consume()
                        }
                    }
                }) {
                    val pts = corners.map { toScreen(it) }
                    val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                    drawPath(path, c.accent.copy(alpha = 0.18f))
                    drawPath(path, c.accent, style = Stroke(3.dp.toPx()))
                    pts.forEach { drawCircle(Color.White, 13.dp.toPx(), it); drawCircle(c.accent, 9.dp.toPx(), it) }
                }
            } else {
                shown?.let { Image(it.asImageBitmap(), "Scanned page", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                    ?: CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
        }
        if (step == 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScanFilter.entries.forEach { f ->
                Box(Modifier.clip(RoundedCornerShape(14.dp)).background(if (f == filter) c.accentFill else Color.White.copy(alpha = 0.15f)).clickable { filter = f }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Text(f.label, color = if (f == filter) c.onAccent else Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (step == 0) {
                ReviewButton(Icons.Rounded.Refresh, "Retake", false, onRetake)
                ReviewButton(Icons.Rounded.Check, "Next", true) { step = 1 }
            } else if (busy) CircularProgressIndicator(color = Color.White)
            else {
                fun accept(more: Boolean) {
                    val b = shown ?: return
                    busy = true
                    cs.launch {
                        val jpeg = withContext(Dispatchers.Default) { ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray() }
                        onAccept(jpeg, more)
                    }
                }
                ReviewButton(Icons.Rounded.PhotoLibrary, "Add page", false) { accept(true) }
                ReviewButton(Icons.Rounded.Check, "Save PDF", true) { accept(false) }
            }
        }
    }
}
