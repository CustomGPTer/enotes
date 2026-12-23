// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.runtime.collectAsState
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import uk.jj.enotes.ENotesApp
import uk.jj.enotes.crypto.BioKey

/** The app's mark: a note with a lock, on the accent colour. */
@Composable
fun AppMark(size: Dp = 84.dp) {
    val c = LocalEN.current
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f))
            .background(Brush.linearGradient(listOf(c.accent, c.accent.copy(red = c.accent.red * 0.55f, green = c.accent.green * 0.55f, blue = c.accent.blue * 0.85f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.EditNote, null, tint = Color.White, modifier = Modifier.size(size * 0.56f))
        Box(Modifier.align(Alignment.BottomEnd).padding(size * 0.12f).size(size * 0.3f).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Lock, null, tint = c.accent, modifier = Modifier.size(size * 0.19f))
        }
    }
}

@Composable
private fun Step(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val c = LocalEN.current
    Column(
        Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
        content = content,
    )
}

@Composable
private fun Heading(title: String, sub: String) {
    val c = LocalEN.current
    Text(title, style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.padding(top = 24.dp))
    Text(sub, style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
}

@Composable
fun TickRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalEN.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (checked) c.accentSoft else c.card)
            .border(1.dp, if (checked) c.accent.copy(alpha = 0.5f) else c.cardBorder, RoundedCornerShape(18.dp))
            .clickable { onChange(!checked) }.padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(if (checked) c.accentFill else Color.Transparent)
            .border(2.dp, if (checked) c.accent else c.faint, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
            if (checked) Icon(Icons.Rounded.Check, null, tint = c.onAccent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.text)
    }
}

@Composable
fun ChoiceCard(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, badge: String? = null, onClick: () -> Unit) {
    val c = LocalEN.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (selected) c.accentSoft else c.card)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.cardBorder, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.accent, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
                if (badge != null) Text(badge, style = MaterialTheme.typography.labelMedium, color = c.onAccent,
                    modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp)).background(c.accentFill).padding(horizontal = 8.dp, vertical = 2.dp))
            }
            Text(sub, style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

/** 0..4 for the strength bar. */
fun strength(pw: String): Int {
    if (pw.length < 8) return if (pw.isEmpty()) 0 else 1
    var classes = 0
    if (pw.any { it.isLowerCase() }) classes++
    if (pw.any { it.isUpperCase() }) classes++
    if (pw.any { it.isDigit() }) classes++
    if (pw.any { !it.isLetterOrDigit() }) classes++
    val distinct = pw.toSet().size
    var score = 1
    if (pw.length >= 10 && classes >= 2) score++
    if (pw.length >= 12 && classes >= 3) score++
    if ((pw.length >= 16 && distinct >= 8) || (pw.length >= 14 && classes == 4)) score++
    if (distinct < 5) score = 1
    return score.coerceIn(1, 4)
}

private val COMMON_PINS = setOf("123456", "654321", "000000", "111111", "121212", "112233", "123123", "696969", "222222", "999999", "123321", "1234567", "12345678")

fun secretProblem(s: String, pin: Boolean): String? = when {
    // The PIN box on the lock screen takes digits only, up to 16, so nothing else can ever be saved as a PIN.
    pin && s.any { !it.isDigit() } -> "A PIN can only have digits."
    pin && s.length > 16 -> "Use 16 digits or fewer."
    pin && s.length < 6 -> "Use at least 6 digits."
    pin && (s in COMMON_PINS || s.toSet().size == 1) -> "That PIN is too easy to guess."
    pin && s.windowed(2).all { (it[1] - it[0]) == 1 } -> "Avoid number runs like 234567."
    !pin && s.length < 8 -> "Use at least 8 characters."
    !pin && strength(s) < 2 -> "Too easy to guess. Try a short sentence or mix in numbers and symbols."
    else -> null
}

@Composable
fun StrengthBar(pw: String) {
    val c = LocalEN.current
    val s = strength(pw)
    val colours = listOf(c.faint, c.danger, Color(0xFFF08A24), Color(0xFF2BAA5C), c.ok)
    val labels = listOf("", "Weak", "Fair", "Good", "Strong")
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(4) { i ->
            Box(Modifier.weight(1f).height(6.dp).padding(end = 4.dp).clip(RoundedCornerShape(3.dp)).background(if (i < s) colours[s] else c.cardBorder))
        }
        Text(labels[s], style = MaterialTheme.typography.labelMedium, color = colours[s], modifier = Modifier.width(56.dp).padding(start = 8.dp))
    }
}

/** Shows the recovery code once. Never copied to the clipboard. */
@Composable
fun RecoveryCodeCard(code: String) {
    val c = LocalEN.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.card).border(1.dp, c.cardBorder, RoundedCornerShape(22.dp)).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.Key, null, tint = c.accent, modifier = Modifier.size(30.dp))
        val parts = code.split("-")
        listOf(parts.take(3), parts.drop(3)).forEach { row ->
            Text(row.joinToString("  "), fontFamily = FontFamily.Monospace, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                color = c.text, letterSpacing = 1.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
fun SetupFlow(onDone: () -> Unit, onRestore: () -> Unit) {
    val model = LocalModel.current
    val activity = LocalActivity.current
    val ctx = LocalContext.current
    val cs = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var pin by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    val c = LocalEN.current

    AnimatedContent(step, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "setup") { s ->
        when (s) {
            0 -> Step {
                Spacer(Modifier.height(36.dp))
                AppMark(92.dp)
                Text("ENotes", style = MaterialTheme.typography.displaySmall, color = c.text, modifier = Modifier.padding(top = 26.dp))
                Text("Private notes, encrypted on your phone.", style = MaterialTheme.typography.bodyLarge, color = c.muted, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(30.dp))
                Feature(Icons.Rounded.Shield, "Everything encrypted, always", "Every note, title, tag and search is locked with AES-256 the moment it is saved.")
                Feature(Icons.Rounded.WifiOff, "No account. No cloud. No internet.", "ENotes cannot connect to the internet. Your notes never leave the phone unless you make a backup.")
                Feature(Icons.Rounded.Fingerprint, "Quick to open", "Fingerprint day to day, with your password after a restart or every 72 hours.")
                Spacer(Modifier.weight(1f).height(24.dp))
                PrimaryButton("Get started", { step = 1 })
                TextButton(onClick = onRestore, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text("Restore from a backup file", color = c.accent)
                }
            }
            1 -> Step {
                var a by remember { mutableStateOf(false) }; var b by remember { mutableStateOf(false) }
                var d by remember { mutableStateOf(false) }; var e by remember { mutableStateOf(false) }
                Heading("Before you start", "ENotes is built so that nobody but you can read your notes. That has consequences. Tick each one to show you understand.")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TickRow("If I forget my password and lose my recovery code, my notes cannot be opened by anyone, including the app's maker.", a) { a = it }
                    TickRow("Uninstalling ENotes, or clearing its storage, deletes every note on this phone.", b) { b = it }
                    TickRow("I will make an encrypted backup file from time to time (Settings, then Backup) and keep it somewhere safe.", d) { d = it }
                    TickRow("A backup opens with the password I had when I made it.", e) { e = it }
                }
                Spacer(Modifier.height(24.dp))
                PrimaryButton("Continue", { step = 2 }, enabled = a && b && d && e)
            }
            2 -> Step {
                Heading("How will you unlock ENotes?", "This also scrambles your notes, so a longer secret means stronger protection. You can change it later in Settings, then Security.")
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChoiceCard("Password", "At least 8 characters. A short sentence works well, like \"Blue van at 6 on Fridays\".", Icons.Rounded.Password, !pin, "Recommended") { pin = false }
                    ChoiceCard("PIN", "At least 6 digits. Quicker to type, but easier to guess.", Icons.Rounded.Dialpad, pin) { pin = true }
                }
                Note1("Either way, you can add fingerprint unlock in a moment.")
                Spacer(Modifier.height(20.dp))
                PrimaryButton("Continue", { step = 3 })
                TextButton(onClick = { step = 1 }, modifier = Modifier.fillMaxWidth()) { Text("Back", color = c.muted) }
            }
            3 -> Step {
                var p1 by remember { mutableStateOf("") }
                var p2 by remember { mutableStateOf("") }
                var err by remember { mutableStateOf<String?>(null) }
                var working by remember { mutableStateOf(false) }
                val word = if (pin) "PIN" else "password"
                Heading("Choose your $word", "Type it twice. ENotes never stores it; it is only used to unlock the key to your notes.")
                SecretField(p1, { p1 = it; err = null }, "New $word", pin)
                if (!pin) StrengthBar(p1)
                Spacer(Modifier.height(12.dp))
                SecretField(p2, { p2 = it; err = null }, "Type it again", pin, isError = err != null)
                err?.let { Note1(it, warn = true) }
                Spacer(Modifier.height(24.dp))
                if (working) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = c.accent, modifier = Modifier.size(26.dp)); Spacer(Modifier.width(12.dp))
                    Text("Making your encryption keys…", color = c.muted)
                } else PrimaryButton("Create my notebook", {
                    val problem = secretProblem(p1, pin)
                    when {
                        problem != null -> err = problem
                        p1 != p2 -> err = "The two don't match."
                        else -> {
                            working = true
                            cs.launch {
                                runCatching { model.createVault(p1.toCharArray(), if (pin) "pin" else "password") }
                                    .onSuccess { code = it; model.codeShown(); p1 = ""; p2 = ""; step = 4 }
                                    .onFailure { err = "The phone could not save your notebook. Check there is free space, then try again."; working = false }
                            }
                        }
                    }
                })
            }
            4 -> Step {
                var saved by remember { mutableStateOf(false) }
                Heading("Your recovery code", "If you forget your ${if (pin) "PIN" else "password"}, this code is the only way back in. Write it on paper and keep it somewhere safe, away from your phone. It is shown only now.")
                RecoveryCodeCard(code)
                Note1("Screenshots are blocked in ENotes, and the code is never copied to the clipboard, so nothing else on the phone can read it.")
                Spacer(Modifier.height(16.dp))
                TickRow("I have written my recovery code down", saved) { saved = it }
                Spacer(Modifier.height(20.dp))
                PrimaryButton("Continue", { code = ""; model.codeSeen(); step = if (Bio.available(ctx) && activity != null) 5 else 6 }, enabled = saved)
            }
            5 -> Step {
                var err by remember { mutableStateOf<String?>(null) }
                Spacer(Modifier.height(30.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(110.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Fingerprint, null, tint = c.accent, modifier = Modifier.size(64.dp))
                    }
                }
                Heading("Unlock with your fingerprint?", "Day to day you can open ENotes with a fingerprint. Your password is still needed after the phone restarts and every 72 hours, and if fingerprints on the phone change.")
                err?.let { Note1(it, warn = true) }
                Spacer(Modifier.height(10.dp))
                PrimaryButton("Use fingerprint", {
                    val cipher = runCatching { BioKey.encryptCipher() }.getOrNull()
                    if (cipher == null || activity == null) { err = "This phone's fingerprint key could not be made. You can try again in Settings."; return@PrimaryButton }
                    Bio.prompt(activity, "Turn on fingerprint", "Touch the sensor to link it to ENotes", cipher, onOk = { authed ->
                        runCatching { model.enableBio(authed!!) }.onSuccess { step = 6 }.onFailure { err = "That didn't work. You can try again in Settings." }
                    }, onError = { err = it })
                })
                TextButton(onClick = { step = 6 }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text("Not now", color = c.muted) }
            }
            6 -> Step {
                Heading("Extra protection", "Optional, and all off until you turn them on. The same protections LockBox has.")
                Group { ExtraProtectionRows() }
                Note1("Every wrong try is logged with the time either way, and the waits between tries grow after 3.")
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.accentSoft).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Settings, null, tint = c.accent)
                    Text("You can change all of this later in Settings, then Security, along with your ${if (pin) "PIN" else "password"}, fingerprint and auto-lock.",
                        style = MaterialTheme.typography.bodySmall, color = c.text, modifier = Modifier.padding(start = 12.dp))
                }
                Spacer(Modifier.height(20.dp))
                PrimaryButton("Continue", { step = 7 })
            }
            else -> Step {
                Spacer(Modifier.height(60.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(96.dp).clip(CircleShape).background(c.ok.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Check, null, tint = c.ok, modifier = Modifier.size(56.dp))
                    }
                }
                Text("You're all set", style = MaterialTheme.typography.headlineSmall, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 24.dp))
                Text("Your notebook is encrypted and ready. Tap the pencil button to write your first note.", style = MaterialTheme.typography.bodyMedium,
                    color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Text("Your lock settings are in Settings, then Security, whenever you need them.", style = MaterialTheme.typography.bodySmall,
                    color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                Spacer(Modifier.height(40.dp))
                PrimaryButton("Open ENotes", onDone)
            }
        }
    }
}

@Composable
private fun Feature(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String) {
    val c = LocalEN.current
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** Opens ENotes with the recovery code, then asks for a new password and shows a fresh code. */
@Composable
fun RecoveryFlow(onDone: () -> Unit, onCancel: () -> Unit) {
    val model = LocalModel.current
    val cs = rememberCoroutineScope()
    val c = LocalEN.current
    var step by remember { mutableIntStateOf(0) }
    var pin by remember { mutableStateOf(false) }
    var newCode by remember { mutableStateOf("") }
    androidx.activity.compose.BackHandler(enabled = step == 0) { onCancel() }
    when (step) {
        0 -> Step {
            var input by remember { mutableStateOf("") }
            var err by remember { mutableStateOf<String?>(null) }
            var working by remember { mutableStateOf(false) }
            Heading("Use your recovery code", "Type the 24-character code you wrote down when you set up ENotes. Dashes and spaces don't matter.")
            PrivateField(input, { input = it.uppercase(); err = null }, "XXXX-XXXX-XXXX-XXXX-XXXX-XXXX",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.card).border(1.dp, c.cardBorder, RoundedCornerShape(16.dp)).padding(16.dp), textSizeSp = 18f)
            err?.let { Note1(it, warn = true) }
            Spacer(Modifier.height(20.dp))
            if (working) CircularProgressIndicator(color = c.accent) else
                PrimaryButton("Unlock", {
                    working = true
                    cs.launch {
                        when (val r = model.unlockWithRecovery(input)) {
                            uk.jj.enotes.data.UnlockResult.Ok -> { input = ""; step = 1 }
                            is uk.jj.enotes.data.UnlockResult.Wrong -> err = "That code is not right." + if (r.waitMs > 0) " Wait ${formatWait(r.waitMs)} before trying again." else ""
                            is uk.jj.enotes.data.UnlockResult.Wait -> err = "Too many tries. Wait ${formatWait(r.waitMs)}."
                            uk.jj.enotes.data.UnlockResult.Wiped -> err = "Too many wrong tries. Everything was wiped."
                            is uk.jj.enotes.data.UnlockResult.Error -> err = r.message
                        }
                        working = false
                    }
                })
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Back", color = c.muted) }
        }
        1 -> Step {
            var p1 by remember { mutableStateOf("") }; var p2 by remember { mutableStateOf("") }
            var err by remember { mutableStateOf<String?>(null) }
            var working by remember { mutableStateOf(false) }
            Heading("Choose a new password", "You're in. Set a new password or PIN now. A new recovery code follows, and the old one stops working.")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { ChoiceCard("Password", "Recommended", Icons.Rounded.Password, !pin) { if (pin) { p1 = ""; p2 = ""; err = null }; pin = false } }
                Box(Modifier.weight(1f)) { ChoiceCard("PIN", "6+ digits", Icons.Rounded.Dialpad, pin) { if (!pin) { p1 = ""; p2 = ""; err = null }; pin = true } }
            }
            Spacer(Modifier.height(14.dp))
            SecretField(p1, { p1 = it; err = null }, if (pin) "New PIN" else "New password", pin)
            if (!pin) StrengthBar(p1)
            Spacer(Modifier.height(12.dp))
            SecretField(p2, { p2 = it; err = null }, "Type it again", pin)
            err?.let { Note1(it, warn = true) }
            Spacer(Modifier.height(20.dp))
            if (working) CircularProgressIndicator(color = c.accent) else PrimaryButton("Save", {
                val problem = secretProblem(p1, pin)
                when {
                    problem != null -> err = problem
                    p1 != p2 -> err = "The two don't match."
                    else -> {
                        working = true
                        cs.launch {
                            // If ENotes locks in the middle, this screen goes and the lock screen comes back. Whatever was
                            // saved by then holds: the old recovery code works until a new one replaces it.
                            runCatching {
                                if (model.setPasswordAfterRecovery(p1.toCharArray(), if (pin) "pin" else "password")) model.newRecoveryCode()?.let { newCode = it; p1 = ""; p2 = ""; step = 2 }
                            }.onFailure { err = "The phone would not save it. Check there is free space, then try again." }
                            working = false
                        }
                    }
                }
            })
        }
        else -> Step {
            var saved by remember { mutableStateOf(false) }
            Heading("Your new recovery code", "The old code no longer works. Write this one down and keep it safe.")
            RecoveryCodeCard(newCode)
            Spacer(Modifier.height(16.dp))
            TickRow("I have written my new recovery code down", saved) { saved = it }
            Spacer(Modifier.height(20.dp))
            PrimaryButton("Open ENotes", { newCode = ""; model.codeSeen(); onDone() }, enabled = saved)
        }
    }
}

/** Picks a backup file, asks for its password, and replaces this phone's notes with it. */
@Composable
fun RestoreFlow(onDone: () -> Unit, onCancel: () -> Unit) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext as ENotesApp
    val cs = rememberCoroutineScope()
    val c = LocalEN.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var name by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val stage by model.restoreStage.collectAsState()
    // Kept by the model, so it is still here if this screen was rebuilt while the restore finished.
    val code = model.restoredCode.collectAsState().value ?: ""
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var damaged by remember { mutableStateOf<Int?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }
    val hasVault = model.vault.exists()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        app.holdLock = false
        if (u != null) { uri = u; name = displayName(ctx, u) ?: "Backup file"; err = null }
    }
    // Leaving stops a restore that is still being checked, and changes nothing. Once the notebooks are being swapped it has
    // to finish, so there is nothing to go back to until the new code has been shown.
    fun leave() { if (stage == uk.jj.enotes.data.RestoreStage.Committing || code.isNotEmpty()) return; job?.cancel(); onCancel() }
    androidx.activity.compose.BackHandler { leave() }
    fun start(skipDamaged: Boolean) { job = go(cs, ctx, model, uri!!, pw, skipDamaged, { working = it }, { err = it }, { damaged = it }, { pw = "" }) }

    if (code.isNotEmpty()) {
        Step {
            var saved by remember { mutableStateOf(false) }
            Heading("Restored", "Your notes are back. Because this is a fresh start on this phone, here is a new recovery code. Fingerprint unlock is off until you turn it on in Settings.")
            RecoveryCodeCard(code)
            Spacer(Modifier.height(16.dp))
            TickRow("I have written my recovery code down", saved) { saved = it }
            Spacer(Modifier.height(20.dp))
            PrimaryButton("Open ENotes", { model.codeSeen(); onDone() }, enabled = saved)
        }
        return
    }

    Step {
        Heading("Restore from a backup", "Choose an ENotes backup file (.enotes), then type the password you had when you made it.")
        if (hasVault) Note1("This replaces every note on this phone with the ones in the backup.", warn = true)
        Row1(if (uri == null) "Choose backup file" else name, if (uri == null) "From your phone, a memory card or a cloud folder" else "Tap to choose a different file", Icons.Rounded.Backup,
            onClick = { app.holdLock = true; picker.launch(arrayOf("*/*")) })
        Spacer(Modifier.height(12.dp))
        SecretField(pw, { pw = it; err = null }, "Backup password or PIN", pin = false)
        err?.let { Note1(it, warn = true) }
        Spacer(Modifier.height(20.dp))
        if (working) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = c.accent, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(12.dp)); Text(if (stage == uk.jj.enotes.data.RestoreStage.Committing) "Almost there. Please wait…" else "Checking the backup…", color = c.muted)
        } else PrimaryButton("Restore", {
            if (hasVault) confirmReplace = true else start(false)
        }, enabled = uri != null && pw.isNotEmpty())
        TextButton(onClick = { leave() }, enabled = stage != uk.jj.enotes.data.RestoreStage.Committing, modifier = Modifier.fillMaxWidth()) { Text("Cancel", color = c.muted) }
    }
    damaged?.let { n ->
        Dialog1("Part of this backup is damaged", { damaged = null }, "Restore the rest", { damaged = null; start(true) }, danger = true) {
            Text("$n item${if (n == 1) "" else "s"} in it can't be opened. Nothing on this phone has been changed.", color = c.muted)
            Text("If you have another backup, try that first. Otherwise you can restore everything else and leave the damaged part${if (n == 1) "" else "s"} out.", color = c.muted)
        }
    }
    if (confirmReplace) Dialog1("Replace all notes?", { confirmReplace = false }, "Replace", {
        confirmReplace = false
        start(false)
    }, danger = true) { Text("Every note on this phone will be replaced by the backup. Make a backup of these first if you might need them.", color = c.muted) }
}

private fun go(cs: kotlinx.coroutines.CoroutineScope, ctx: android.content.Context, model: uk.jj.enotes.data.AppModel, uri: Uri, pw: String, skipDamaged: Boolean,
               working: (Boolean) -> Unit, err: (String) -> Unit, damaged: (Int) -> Unit, done: () -> Unit): kotlinx.coroutines.Job {
    working(true)
    return cs.launch {
        try {
            val stream = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("Could not open that file")
            stream.use { model.restore(it, pw.toCharArray(), skipDamaged) }
            done()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: uk.jj.enotes.data.DamagedBackup) {
            damaged(e.count)
        } catch (e: uk.jj.enotes.crypto.BadKeyException) {
            err("Wrong password for this backup.")
        } catch (e: IllegalArgumentException) {
            err(e.message ?: "That is not an ENotes backup file.")
        } catch (e: Exception) {
            err("Could not restore: ${e.message ?: "unknown problem"}")
        } finally { working(false) }
    }
}

fun displayName(ctx: android.content.Context, uri: Uri): String? = runCatching {
    ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
        if (cur.moveToFirst()) cur.getString(0) else null
    }
}.getOrNull()

fun formatWait(ms: Long): String {
    val s = (ms + 999) / 1000
    return when {
        s < 60 -> "$s seconds"
        s < 3600 -> "${(s + 59) / 60} minute${if ((s + 59) / 60 == 1L) "" else "s"}"
        else -> "${(s + 3599) / 3600} hour${if ((s + 3599) / 3600 == 1L) "" else "s"}"
    }
}
