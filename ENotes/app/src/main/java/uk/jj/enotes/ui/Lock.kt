// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uk.jj.enotes.crypto.BioKey
import uk.jj.enotes.data.UnlockResult
import uk.jj.enotes.security.Guard

@Composable
fun LockScreen(onRecovery: () -> Unit) {
    val model = LocalModel.current
    val activity = LocalActivity.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val cs = rememberCoroutineScope()
    val settings by model.settings.flow.collectAsState()
    val pin = model.lockType == "pin"
    var secret by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(model.guard.waitRemaining()) }
    val shake = remember { Animatable(0f) }
    val bioOk = settings.bioEnabled && model.vault.hasBio() && Bio.available(ctx) && activity != null
    val bioAllowed = bioOk && model.guard.fingerprintAllowed()

    LaunchedEffect(wait) {
        while (wait > 0) { delay(1000); wait = model.guard.waitRemaining() }
    }

    fun handle(r: UnlockResult) {
        when (r) {
            UnlockResult.Ok -> { secret = ""; msg = null }
            is UnlockResult.Wrong -> {
                secret = ""
                val left = Guard.WIPE_AFTER - r.failures
                msg = "Wrong ${if (pin) "PIN" else "password"}." + when {
                    settings.wipeAfterFails && left in 1..3 -> " $left more wrong ${if (left == 1) "try" else "tries"} and everything is wiped."
                    else -> ""
                }
                wait = r.waitMs
                cs.launch { for (x in listOf(18f, -16f, 12f, -8f, 4f, 0f)) shake.animateTo(x, tween(45)) }
            }
            is UnlockResult.Wait -> wait = r.waitMs
            UnlockResult.Wiped -> msg = "Too many wrong tries. Everything was wiped."
            is UnlockResult.Error -> msg = r.message
        }
    }

    fun tryBio() {
        val iv = model.vault.bioIv() ?: return
        val cipher = BioKey.decryptCipher(iv)
        if (cipher == null) {
            runCatching { model.disableBio() }; msg = "Your fingerprints changed, so fingerprint unlock was turned off. Use your password, then turn it on again in Settings."
            return
        }
        Bio.prompt(activity!!, "Unlock ENotes", "Touch the fingerprint sensor", cipher, onOk = { authed ->
            working = true
            cs.launch { handle(model.unlockWithBio(authed!!)); working = false }
        }, onError = { msg = it })
    }

    fun submit() {
        if (secret.isEmpty() || wait > 0 || working) return
        working = true
        val chars = secret.toCharArray()
        cs.launch { handle(model.unlockWithPassword(chars)); working = false }
    }

    LaunchedEffect(Unit) { if (bioAllowed && wait == 0L) tryBio() }

    Column(
        Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(70.dp))
        AppMark(80.dp)
        Text("ENotes is locked", style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.padding(top = 22.dp))
        Text(
            if (bioOk && !bioAllowed) model.guard.whyPasswordNeeded() else "Your notes are encrypted. Unlock to read them.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(30.dp))
        Box(Modifier.offset { IntOffset(shake.value.toInt(), 0) }) {
            SecretField(secret, { secret = it; msg = null }, if (pin) "PIN" else "Password", pin, onDone = ::submit, isError = msg != null)
        }
        msg?.let { Text(it, color = c.danger, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp)) }
        if (wait > 0) Text("Too many wrong tries. Try again in ${formatWait(wait)}.", color = c.danger, style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(20.dp))
        if (working) CircularProgressIndicator(color = c.accent, modifier = Modifier.size(36.dp))
        else PrimaryButton("Unlock", ::submit, enabled = secret.isNotEmpty() && wait == 0L)
        if (bioAllowed && !working) {
            Spacer(Modifier.height(18.dp))
            Box(Modifier.size(64.dp).clip(CircleShape).background(c.accentSoft).clickable(enabled = wait == 0L) { tryBio() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Fingerprint, "Unlock with fingerprint", tint = c.accent, modifier = Modifier.size(36.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
        TextButton(onClick = onRecovery) { Text("Forgot it? Use your recovery code", color = c.accent) }
        Spacer(Modifier.height(30.dp))
    }
}

/** Second lock on a note or folder: fingerprint or password, every time after ENotes is unlocked. */
@Composable
fun AuthGate(onOk: () -> Unit, onCancel: () -> Unit) {
    val model = LocalModel.current
    val activity = LocalActivity.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val cs = rememberCoroutineScope()
    val pin = model.lockType == "pin"
    var secret by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val settings by model.settings.flow.collectAsState()
    val bio = settings.bioEnabled && Bio.available(ctx) && activity != null
    LaunchedEffect(Unit) {
        if (bio) Bio.prompt(activity!!, "Open locked item", "Touch the fingerprint sensor", null, onOk = { onOk() })
    }
    Dialog1("Locked", onCancel, "Open", {
        working = true
        cs.launch { if (model.verifyPassword(secret.toCharArray())) onOk() else { err = true; secret = "" }; working = false }
    }, confirmEnabled = secret.isNotEmpty() && !working) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, tint = c.accent)
            Spacer(Modifier.width(10.dp))
            Text("This has its own lock. Enter your ${if (pin) "PIN" else "password"}${if (bio) " or use your fingerprint" else ""}.", color = c.muted)
        }
        SecretField(secret, { secret = it; err = false }, if (pin) "PIN" else "Password", pin, isError = err)
        if (err) Text("That's not right.", color = c.danger, style = MaterialTheme.typography.bodySmall)
        if (bio) TextButton(onClick = { Bio.prompt(activity!!, "Open locked item", "Touch the fingerprint sensor", null, onOk = { onOk() }) }) {
            Icon(Icons.Rounded.Fingerprint, null, tint = c.accent); Spacer(Modifier.width(6.dp)); Text("Use fingerprint", color = c.accent)
        }
    }
}
