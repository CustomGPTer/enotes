// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import uk.jj.enotes.data.WrongTry
import uk.jj.enotes.security.TryCamera

/**
 * The three extra protections LockBox has: a photo of whoever gets the password wrong, and locking when
 * the phone is turned face down or shaken. All off until the user turns them on. Used in Settings and at setup.
 */
@Composable
fun ExtraProtectionRows() {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val s by model.settings.flow.collectAsState()
    var explain by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) model.settings.update { it.copy(tryPhoto = true) } else denied = true
    }
    SwitchRow("Photo of whoever gets it wrong", "The front camera takes a photo after each wrong try. It is encrypted, and only you can see it.", s.tryPhoto, Icons.Rounded.PhotoCamera) { on ->
        if (!on) model.settings.update { it.copy(tryPhoto = false) } else explain = true
    }
    if (denied) Note1("ENotes wasn't allowed to use the camera, so no photos will be taken. You can allow it in the phone's Settings, Apps, ENotes.", warn = true)
    Divider1()
    SwitchRow("Lock when turned face down", "Put the phone down on its screen and ENotes locks", s.lockFaceDown, Icons.Rounded.ScreenRotation) { v -> model.settings.update { it.copy(lockFaceDown = v) } }
    Divider1()
    SwitchRow("Lock when shaken", "A firm shake locks ENotes straight away", s.lockShake, Icons.Rounded.Vibration) { v -> model.settings.update { it.copy(lockShake = v) } }

    if (explain) Dialog1("Take a photo on wrong tries?", { explain = false }, "Turn on", {
        explain = false; denied = false
        if (TryCamera.allowed(ctx)) model.settings.update { it.copy(tryPhoto = true) } else ask.launch(android.Manifest.permission.CAMERA)
    }) {
        Text("After each wrong password, PIN or recovery code, ENotes quietly takes one photo with the front camera.", color = c.muted)
        Text("The photo is encrypted the moment it is taken and never goes in your gallery. Only you can see it, under Settings, Security, Wrong tries.", color = c.muted)
        Text("Android shows its camera dot while the photo is taken.", color = c.muted)
    }
}

/** Every wrong unlock try, newest first: when, how, and the photo if one was taken. */
@Composable
fun WrongTriesScreen(nav: Nav) {
    val model = LocalModel.current
    val c = LocalEN.current
    var tries by remember { mutableStateOf<List<WrongTry>?>(null) }
    var big by remember { mutableStateOf<WrongTry?>(null) }
    var clear by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { tries = model.wrongTries(); model.markTriesSeen() }
    Page("Wrong tries", { nav.pop() }, actions = {
        if (!tries.isNullOrEmpty()) IconButton(onClick = { clear = true }) { Icon(Icons.Rounded.DeleteSweep, "Clear the list", tint = c.text) }
    }) {
        Text("Every wrong password, PIN or recovery code is written down here with the time, even while ENotes is locked. The list is encrypted: someone who gets in can't see it without unlocking ENotes first.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
        Spacer(Modifier.height(10.dp))
        val list = tries
        when {
            list == null -> {}
            list.isEmpty() -> Group {
                Row1("No wrong tries", "Nobody has got your ${if (model.lockType == "pin") "PIN" else "password"} wrong.", Icons.Rounded.VerifiedUser)
            }
            else -> Group {
                list.forEachIndexed { i, t ->
                    if (i > 0) Divider1()
                    TryRow(t) { if (t.photo != null) big = t }
                }
            }
        }
        if (!model.settings.value.tryPhoto) {
            Spacer(Modifier.height(12.dp))
            Group { ExtraProtectionRows() }
        }
        Spacer(Modifier.height(30.dp))
    }
    big?.photo?.let { bytes ->
        val bmp = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
        Dialog(onDismissRequest = { big = null }) {
            Column(Modifier.clip(RoundedCornerShape(24.dp)).background(c.card).clickable { big = null }.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (bmp != null) Image(bmp, "Photo from a wrong try", Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.FillWidth)
                Text("${big!!.method}, ${fullDate(big!!.time)}", color = c.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
    if (clear) Dialog1("Clear the list?", { clear = false }, "Clear", { model.clearWrongTries(); tries = emptyList(); clear = false }, danger = true) {
        Text("Removes every entry and photo from this list. It can't be undone.", color = c.muted)
    }
}

@Composable
private fun TryRow(t: WrongTry, onClick: () -> Unit) {
    val c = LocalEN.current
    val thumb = remember(t.id) { t.photo?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap() } }
    Row(Modifier.fillMaxWidth().clickable(enabled = thumb != null, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (thumb != null) Image(thumb, "Photo", Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
        else Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(c.danger.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(if (t.method == "Recovery code") Icons.Rounded.Key else Icons.Rounded.History, null, tint = c.danger, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Wrong ${t.method.lowercase().let { if (it == "pin") "PIN" else it }}", color = c.text, style = MaterialTheme.typography.bodyLarge)
            Text(fullDate(t.time), color = c.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** A small card on the home screen when there are wrong tries the user hasn't looked at yet. */
@Composable
fun TriesBanner(onSee: () -> Unit) {
    val model = LocalModel.current
    val c = LocalEN.current
    val s by model.settings.flow.collectAsState()
    val n = remember(s.seenTries, s.seenTryTimes) { model.newTryCount() }
    if (n <= 0) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(c.danger.copy(alpha = 0.10f))
            .clickable(onClick = onSee).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.History, null, tint = c.danger, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(if (n == 1) "1 wrong try since you last looked" else "$n wrong tries since you last looked", color = c.text, style = MaterialTheme.typography.bodyMedium)
            Text("Tap to see when. If it wasn't you, change your ${if (model.lockType == "pin") "PIN" else "password"}.", color = c.muted, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = { model.markTriesSeen() }) { Icon(androidx.compose.material.icons.Icons.Rounded.Close, "Dismiss", tint = c.muted) }
    }
}

/** Cards on the home screen for things that need the user: a recovery code never written down, or files that won't open. */
@Composable
fun NotebookNotices() {
    val model = LocalModel.current
    val s by model.settings.flow.collectAsState()
    val damaged by model.damaged.collectAsState()
    var gate by remember { mutableStateOf(false) }
    var make by remember { mutableStateOf(false) }
    if (s.codeUnseen) NoticeCard("You have a recovery code you never confirmed", "Without it, a forgotten ${if (model.lockType == "pin") "PIN" else "password"} means losing your notes. Tap to make a new one.") { gate = true }
    if (damaged > 0) NoticeCard("$damaged file${if (damaged == 1) "" else "s"} could not be opened", "Everything else is here. Nothing has been deleted: the damaged file${if (damaged == 1) " is" else "s are"} kept in case it can be repaired. If you have a backup from before, restoring it may bring ${if (damaged == 1) "it" else "them"} back.")
    if (gate) AuthGate(onOk = { gate = false; make = true }, onCancel = { gate = false })
    if (make) NewCodeDialog { make = false }
}

@Composable
private fun NoticeCard(title: String, body: String, onClick: (() -> Unit)? = null) {
    val c = LocalEN.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(c.danger.copy(alpha = 0.10f))
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Key, null, tint = c.danger, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = c.text, style = MaterialTheme.typography.bodyMedium)
            Text(body, color = c.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Makes a new recovery code and shows it once. The password must already have been checked. */
@Composable
fun NewCodeDialog(onDone: () -> Unit) {
    val model = LocalModel.current
    val c = LocalEN.current
    var code by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { code = runCatching { model.newRecoveryCode() }.getOrNull(); failed = code == null }
    if (failed) Dialog1("No new code was made", onDone, dismissText = "Close") { Text("The phone would not save it, so your old recovery code still works. Check there is free space, then try again.", color = c.muted) }
    code?.let {
        Dialog1("New recovery code", {}, "Done", { model.codeSeen(); onDone() }, confirmEnabled = saved, dismissText = "") {
            Text("Your old code no longer works. Write this one down.", color = c.muted)
            RecoveryCodeCard(it)
            TickRow("I have written it down", saved) { v -> saved = v }
        }
    }
}

/** Shown over everything while the phone is refusing to save, because the last change is only in memory. */
@Composable
fun SaveProblemBar(modifier: Modifier = Modifier) {
    val model = LocalModel.current
    val c = LocalEN.current
    val p by model.saveProblem.collectAsState()
    if (p == uk.jj.enotes.data.SaveProblem.None) return
    val lost = p == uk.jj.enotes.data.SaveProblem.LostOnLock
    Row(modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(18.dp)).background(c.dangerFill).padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (lost) "Your last change could not be saved before ENotes locked. Check the phone has free space." else "Your last change isn't saved yet. The phone may be out of space. What was saved before is safe.",
            color = c.onDanger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = { if (lost) model.dismissSaveProblem() else model.retrySaves() }) { Text(if (lost) "OK" else "Try again", color = c.onDanger) }
    }
}
