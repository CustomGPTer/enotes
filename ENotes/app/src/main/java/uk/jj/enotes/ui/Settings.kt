// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import uk.jj.enotes.BuildConfig
import uk.jj.enotes.ENotesApp
import uk.jj.enotes.crypto.BioKey
import uk.jj.enotes.data.ACCENTS
import uk.jj.enotes.data.AUTO_LOCK
import uk.jj.enotes.data.HomeView
import uk.jj.enotes.data.ThemeMode
import uk.jj.enotes.security.Integrity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val UPDATES_URL = uk.jj.enotes.TorusLinks.PAGE

@Composable
fun SettingsScreen(nav: Nav, onRestore: () -> Unit) {
    val model = LocalModel.current
    val activity = LocalActivity.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val s by model.settings.flow.collectAsState()
    var pick by remember { mutableStateOf<String?>(null) }
    var bioErr by remember { mutableStateOf<String?>(null) }
    var gate by remember { mutableStateOf<String?>(null) }
    var newCode by remember { mutableStateOf<String?>(null) }
    var confirmWipeOpt by remember { mutableStateOf(false) }
    var confirmShots by remember { mutableStateOf(false) }
    var wipeNow by remember { mutableStateOf(false) }
    val cs = rememberCoroutineScope()
    val bioAvailable = Bio.available(ctx)
    fun update(f: (uk.jj.enotes.data.Settings) -> uk.jj.enotes.data.Settings) = model.settings.update(f)

    var lookDialog by remember { mutableStateOf(false) }
    Page("Settings", { nav.pop() }) {
        Spacer(Modifier.height(6.dp))
        Group { Row1("Security check", "See what's protecting your notes, and anything to fix", Icons.Rounded.Shield, onClick = { nav.push(Route.Security) }) }
        SectionLabel("Appearance")
        Group {
            Row1("Theme", s.theme.label, Icons.Rounded.DarkMode, onClick = { pick = "theme" })
            Divider1()
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                Text("Accent colour", color = c.text, style = MaterialTheme.typography.bodyLarge)
                Text(ACCENTS.firstOrNull { it.second == s.accent }?.first ?: "Custom", color = c.muted, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ACCENTS.forEach { (name, col) ->
                        Box(Modifier.size(28.dp).clip(CircleShape).background(Color(col)).border(if (col == s.accent) 3.dp else 0.dp, c.text, CircleShape)
                            .clickable { update { it.copy(accent = col) } }, contentAlignment = Alignment.Center) {
                            if (col == s.accent) Icon(Icons.Rounded.CheckCircle, name, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            Divider1()
            Row1("Home screen layout", s.homeView.label, Icons.Rounded.GridView, onClick = { pick = "view" })
            Divider1()
            Row1("Name and icon on your phone", uk.jj.enotes.system.AppLooks.all.first { it.key == uk.jj.enotes.system.AppLooks.current(ctx) }.label,
                Icons.Rounded.Apps, trailing = { LookIcon(uk.jj.enotes.system.AppLooks.current(ctx), 32.dp) }, onClick = { lookDialog = true })
        }

        SectionLabel("Security")
        Group {
            if (bioAvailable || s.bioEnabled) {
                SwitchRow("Unlock with fingerprint", "Your password is still needed after a restart and every 72 hours", s.bioEnabled, Icons.Rounded.Fingerprint) { on ->
                    if (!on) model.disableBio() else {
                        val cipher = runCatching { BioKey.encryptCipher() }.getOrNull()
                        if (cipher == null || activity == null) bioErr = "The fingerprint key could not be made on this phone."
                        else Bio.prompt(activity, "Turn on fingerprint", "Touch the sensor to link it to ENotes", cipher,
                            onOk = { authed -> runCatching { model.enableBio(authed!!) }.onFailure { bioErr = "That didn't work. Try again." } }, onError = { bioErr = it })
                    }
                }
                bioErr?.let { Note1(it, warn = true) }
                Divider1()
            }
            Row1("Auto-lock", AUTO_LOCK.firstOrNull { it.first == s.autoLockSecs }?.second ?: "", Icons.Rounded.LockClock, onClick = { pick = "autolock" })
            Divider1()
            SwitchRow("Lock when the screen turns off", null, s.lockOnScreenOff, Icons.Rounded.ScreenLockPortrait) { v -> update { it.copy(lockOnScreenOff = v) } }
            Divider1()
            SwitchRow("Wipe after 10 wrong tries", "Deletes every note if someone keeps guessing. Off by default.", s.wipeAfterFails, Icons.Rounded.Warning) { v ->
                if (v) confirmWipeOpt = true else update { it.copy(wipeAfterFails = false) }
            }
            Divider1()
            ExtraProtectionRows()
            Divider1()
            val tries = remember { model.wrongTryCount() }
            Row1("Wrong tries", when (tries) { 0 -> "None so far. Every wrong try is logged with the time."; 1 -> "1 logged"; else -> "$tries logged" },
                Icons.Rounded.History, onClick = { nav.push(Route.WrongTries) })
            Divider1()
            SwitchRow("Private keyboard", "Asks your keyboard not to learn or remember what you type here", s.privateKeyboard, Icons.Rounded.Keyboard) { v -> update { it.copy(privateKeyboard = v) } }
            Divider1()
            SwitchRow("Block screenshots", "Also hides ENotes in the recent apps view", s.blockScreenshots, Icons.Rounded.PhonelinkLock) { v ->
                if (!v) confirmShots = true else update { it.copy(blockScreenshots = true) }
            }
            Divider1()
            SwitchRow("Clear copied text after 30 seconds", null, s.clearClipboard, Icons.Rounded.ContentPaste) { v -> update { it.copy(clearClipboard = v) } }
        }
        Spacer(Modifier.height(12.dp))
        Group {
            Row1(if (model.lockType == "pin") "Change PIN" else "Change password", "Or switch between a password and a PIN", Icons.Rounded.Password, onClick = { nav.push(Route.ChangePassword) })
            Divider1()
            Row1("Make a new recovery code", "The old code stops working", Icons.Rounded.Key, onClick = { gate = "code" })
            Divider1()
            Row1("How your notes are protected", "Encryption details and checks", Icons.Rounded.Shield, onClick = { nav.push(Route.Encryption) })
        }

        SectionLabel("Search")
        Group {
            SwitchRow("Keep recent searches", "Stored encrypted. Turning this off clears them.", s.recentSearches, Icons.Rounded.History) { v ->
                update { it.copy(recentSearches = v) }; if (!v) model.clearRecentSearches()
            }
        }

        SectionLabel("Backup")
        Group {
            Row1("Back up now", if (s.lastBackup == 0L) "No backup made yet" else "Last backup ${fullDate(s.lastBackup)}", Icons.Rounded.Backup, onClick = { nav.push(Route.Backup) })
            Divider1()
            Row1("Restore from a backup", "Replaces the notes on this phone", Icons.Rounded.Restore, onClick = onRestore)
            Divider1()
            Row1("Import notes", "From Google Keep, text or Markdown files, or a .enote file", Icons.Rounded.Download, onClick = { nav.push(Route.Import) })
        }
        if (s.lastBackup == 0L || System.currentTimeMillis() - s.lastBackup > 30L * 86_400_000) Note1("Uninstalling ENotes deletes your notes. A backup file is the only copy that survives that.", warn = true)

        SectionLabel("About")
        Group {
            Row1("Help", "Answers to common questions", Icons.AutoMirrored.Rounded.HelpOutline, onClick = { nav.push(Route.Help) })
            Divider1()
            Row1("ENotes ${BuildConfig.VERSION_NAME}", uk.jj.enotes.TorusLinks.DEVELOPER, Icons.Rounded.Info)
            Divider1()
            val genuine = remember { Integrity.genuine(ctx) }
            Row1(when (genuine) { true -> "Genuine copy"; false -> "Not the official ENotes"; null -> "Signature not checked" },
                when (genuine) { true -> "Signed with the ENotes release key"; false -> "This copy was signed by someone else. Only install ENotes from the official page."; null -> "Development build" },
                if (genuine == false) Icons.Rounded.Warning else Icons.Rounded.Verified, danger = genuine == false)
            Divider1()
            Row1("Check for updates", "Opens the ENotes page on TorusApps.com. ENotes has no internet access, so it can't check by itself.", Icons.Rounded.SystemUpdate, onClick = { openLink(ctx, uk.jj.enotes.TorusLinks.PAGE) })
            Divider1()
            Row1("Website", uk.jj.enotes.TorusLinks.PAGE.removePrefix("https://"), Icons.Rounded.Language, onClick = { openLink(ctx, uk.jj.enotes.TorusLinks.PAGE) })
            Divider1()
            Row1("More apps", "torusapps.com", Icons.Rounded.Apps, onClick = { openLink(ctx, uk.jj.enotes.TorusLinks.HOME) })
            Divider1()
            Row1("Privacy", uk.jj.enotes.TorusLinks.PRIVACY.removePrefix("https://"), Icons.Rounded.PrivacyTip, onClick = { openLink(ctx, uk.jj.enotes.TorusLinks.PRIVACY) })
            Divider1()
            Row1("Email", uk.jj.enotes.TorusLinks.EMAIL, Icons.Rounded.Email, onClick = { openLink(ctx, "mailto:" + uk.jj.enotes.TorusLinks.EMAIL) })
            Divider1()
            Row1("Open source (GPL-3.0)", "View source and licence", Icons.Rounded.Code, onClick = { openLink(ctx, uk.jj.enotes.TorusLinks.SOURCE) })
            Divider1()
            Row1(uk.jj.enotes.TorusLinks.CREDIT, null, Icons.Rounded.Info)
        }
        Spacer(Modifier.height(12.dp))
        Group { Row1("Delete everything", "Wipes every note, key and setting from this phone", Icons.Rounded.DeleteForever, danger = true, onClick = { gate = "wipe" }) }
        Spacer(Modifier.height(40.dp))
    }

    if (lookDialog) AppLookDialog { lookDialog = false }
    when (pick) {
        "theme" -> ChoiceDialog("Theme", ThemeMode.entries.map { it.label }, s.theme.ordinal, { pick = null }) { i -> update { it.copy(theme = ThemeMode.entries[i]) }; pick = null }
        "view" -> ChoiceDialog("Home screen layout", HomeView.entries.map { it.label }, s.homeView.ordinal, { pick = null }) { i -> update { it.copy(homeView = HomeView.entries[i]) }; pick = null }
        "autolock" -> ChoiceDialog("Auto-lock", AUTO_LOCK.map { it.second }, AUTO_LOCK.indexOfFirst { it.first == s.autoLockSecs }, { pick = null }) { i ->
            update { it.copy(autoLockSecs = AUTO_LOCK[i].first) }; pick = null
        }
    }
    if (confirmWipeOpt) Dialog1("Turn on wipe?", { confirmWipeOpt = false }, "Turn on", { update { it.copy(wipeAfterFails = true) }; confirmWipeOpt = false }, danger = true) {
        Text("After 10 wrong passwords in a row, every note on this phone is deleted for good. A child or a friend playing with your phone could trigger it. Only turn this on if you have a recent backup.", color = c.muted)
    }
    if (confirmShots) Dialog1("Allow screenshots?", { confirmShots = false }, "Allow", { update { it.copy(blockScreenshots = false) }; confirmShots = false }, danger = true) {
        Text("Screenshots of your notes are saved unencrypted in your gallery, and ENotes will show in the recent apps view.", color = c.muted)
    }
    if (gate != null) AuthGate(onOk = {
        when (gate) {
            "code" -> cs.launch { newCode = model.newRecoveryCode() }
            "wipe" -> wipeNow = true
        }
        gate = null
    }, onCancel = { gate = null })
    newCode?.let { code ->
        var saved by remember { mutableStateOf(false) }
        Dialog1("New recovery code", {}, "Done", { newCode = null }, confirmEnabled = saved, dismissText = "") {
            Text("Your old code no longer works. Write this one down.", color = c.muted)
            RecoveryCodeCard(code)
            TickRow("I have written it down", saved) { saved = it }
        }
    }
    if (wipeNow) Dialog1("Delete everything?", { wipeNow = false }, "Delete everything", { wipeNow = false; model.wipeEverything() }, danger = true) {
        Text("Every note, folder, key and setting is wiped from this phone. This cannot be undone. Backup files you saved elsewhere are not touched.", color = c.muted)
    }
}

@Composable
fun ChoiceDialog(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val c = LocalEN.current
    Dialog1(title, onDismiss) {
        options.forEachIndexed { i, o ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onPick(i) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(i == selected, { onPick(i) }, colors = RadioButtonDefaults.colors(selectedColor = c.accent))
                Text(o, color = c.text, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
fun BackupScreen(nav: Nav) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext as ENotesApp
    val c = LocalEN.current
    val cs = rememberCoroutineScope()
    val s by model.settings.flow.collectAsState()
    val pin = model.lockType == "pin"
    var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        app.holdLock = false
        if (uri == null) { working = false; return@rememberLauncherForActivityResult }
        cs.launch {
            val ok = runCatching {
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { out -> model.backup(pw.toCharArray(), out) }
            }.getOrDefault(false)
            if (ok) {
                model.settings.update { it.copy(lastBackup = System.currentTimeMillis()) }
                done = displayName(ctx, uri) ?: "Backup saved"; pw = ""
            } else {
                runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, uri) }
                err = "The backup could not be written. Nothing was saved."
            }
            working = false
        }
    }
    Page("Backup", { nav.pop() }) {
        Text("A backup is a single encrypted file holding every note, folder and tag. It opens only with your ${if (pin) "PIN" else "password"} as it is right now, on any phone with ENotes.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(horizontal = 6.dp))
        Spacer(Modifier.height(18.dp))
        Group {
            Row1("Where to keep it", "Anywhere: a memory card, a computer, a USB stick or a cloud folder. It is unreadable without your ${if (pin) "PIN" else "password"}.", Icons.Rounded.Lock)
            Divider1()
            Row1("Last backup", if (s.lastBackup == 0L) "Never" else fullDate(s.lastBackup), Icons.Rounded.History)
        }
        Spacer(Modifier.height(18.dp))
        if (done != null) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.ok.copy(alpha = 0.12f)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = c.ok)
                Text("Saved: $done", color = c.text, modifier = Modifier.padding(start = 12.dp))
            }
            Spacer(Modifier.height(18.dp))
        }
        SecretField(pw, { pw = it; err = null }, "Confirm your ${if (pin) "PIN" else "password"}", pin, isError = err != null)
        err?.let { Note1(it, warn = true) }
        Spacer(Modifier.height(16.dp))
        if (working) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = c.accent, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(12.dp)); Text("Encrypting your backup…", color = c.muted)
        } else PrimaryButton("Choose where to save", {
            working = true
            cs.launch {
                if (model.verifyPassword(pw.toCharArray())) {
                    val name = "ENotes backup " + SimpleDateFormat("yyyy-MM-dd HHmm", Locale.UK).format(Date()) + ".enotes"
                    app.holdLock = true
                    saver.launch(name)
                } else { err = "That's not right."; working = false }
            }
        }, enabled = pw.isNotEmpty())
        Note1("Tip: make a backup after any big change, and before updating or moving to a new phone.")
    }
}

@Composable
fun ChangePasswordScreen(nav: Nav) {
    val model = LocalModel.current
    val c = LocalEN.current
    val cs = rememberCoroutineScope()
    val oldPin = model.lockType == "pin"
    var cur by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf(oldPin) }
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var ok by remember { mutableStateOf(false) }
    Page(if (oldPin) "Change PIN" else "Change password", { nav.pop() }) {
        if (ok) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.ok.copy(alpha = 0.12f)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = c.ok)
                Text("Changed. Backups you made before still open with the old one.", color = c.text, modifier = Modifier.padding(start = 12.dp))
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton("Done", { nav.pop() })
            return@Page
        }
        SecretField(cur, { cur = it; err = null }, if (oldPin) "Current PIN" else "Current password", oldPin)
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { ChoiceCard("Password", "Recommended", Icons.Rounded.Password, !pin) { pin = false; p1 = ""; p2 = "" } }
            Box(Modifier.weight(1f)) { ChoiceCard("PIN", "6+ digits", Icons.Rounded.Dialpad, pin) { pin = true; p1 = ""; p2 = "" } }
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
                        if (model.changePassword(cur.toCharArray(), p1.toCharArray(), if (pin) "pin" else "password")) { ok = true; cur = ""; p1 = ""; p2 = "" }
                        else err = "Your current ${if (oldPin) "PIN" else "password"} is not right."
                        working = false
                    }
                }
            }
        }, enabled = cur.isNotEmpty() && p1.isNotEmpty())
    }
}

@Composable
fun EncryptionScreen(nav: Nav) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val s by model.settings.flow.collectAsState()
    val meta = remember { runCatching { model.vault.meta() }.getOrNull() }
    val protection = remember { model.vault.keyProtection() }
    Page("How your notes are protected", { nav.pop() }) {
        Text("In plain words: everything you write is scrambled on this phone before it is saved. The key that unscrambles it is locked by your ${if (model.lockType == "pin") "PIN" else "password"} and by this phone's security hardware, so a copy of the files is useless anywhere else.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(horizontal = 6.dp))
        SectionLabel("This phone")
        Group {
            Check("Hardware key", protection, protection.contains("StrongBox") || protection.contains("TEE") || protection.contains("Secure"))
            Divider1()
            Check("Internet access", "None. ENotes has no internet permission.", true)
            Divider1()
            Check("Android cloud backup", "Turned off for ENotes, so Google never gets a copy", true)
            Divider1()
            Check("Screenshots", if (s.blockScreenshots) "Blocked" else "Allowed", s.blockScreenshots)
            Divider1()
            Check("Private keyboard", if (s.privateKeyboard) "On" else "Off", s.privateKeyboard)
            Divider1()
            Check("Fingerprint", if (s.bioEnabled) "On, tied to the phone's current fingerprints" else "Off", true)
            Divider1()
            Check("Wrong tries", "Slowed after 3, up to 3 hours between tries, and every one logged", true)
            Divider1()
            Check("Wipe after 10 wrong tries", if (s.wipeAfterFails) "On" else "Off (growing waits instead)", true)
            Divider1()
            Check("Photo on a wrong try", if (s.tryPhoto) "On" else "Off", true)
            Divider1()
            Check("Lock when face down or shaken", listOfNotNull("face down".takeIf { s.lockFaceDown }, "shaken".takeIf { s.lockShake }).joinToString(" and ").ifEmpty { "Off" }.replaceFirstChar { it.uppercase() }, true)
            Divider1()
            val genuine = remember { Integrity.genuine(ctx) }
            Check("App signature", when (genuine) { true -> "Genuine ENotes"; false -> "Not genuine"; null -> "Not checked" }, genuine != false)
        }
        SectionLabel("The technical detail")
        Group {
            Row1("Note encryption", "AES-256-GCM, a fresh random nonce every save, each file bound to its note ID")
            Divider1()
            Row1("Password to key", meta?.let { "Argon2id, ${it.m / 1024} MiB memory, ${it.t} passes, ${it.p} lanes" } ?: "Argon2id")
            Divider1()
            Row1("Key layers", "A random 256-bit master key, wrapped by your password key and again by the hardware key. Separate keys for notes and for folders, made with HKDF-SHA256.")
            Divider1()
            Row1("Recovery code", "120 bits. The code itself is never stored; it unlocks a second wrapped copy of the master key.")
            Divider1()
            Row1("Fingerprint", "A separate hardware key that only works straight after a strong fingerprint check, and is erased if fingerprints are added or removed.")
            Divider1()
            Row1("Wrong-try log", "Each wrong try (and its photo, if that is on) is locked with a public key (X25519, then AES-256-GCM) the moment it happens. The matching private key sits inside the encryption, so the log can be written while ENotes is locked but only read once it is unlocked.")
            Divider1()
            Row1("Waits after wrong tries", "Free for 3 tries, then 30 seconds, 1, 5, 15 and 30 minutes, 1 hour, then 3 hours each time. Timed by the phone's running clock, so changing the date and time doesn't shorten a wait, and restarting the phone starts it again in full.")
            Divider1()
            Row1("Photos, drawings, recordings and files", "Each is its own file, encrypted in 64 KiB pieces with AES-256-GCM. Every piece is tied to its file and position, so nothing can be swapped, reordered or cut short unnoticed.")
            Divider1()
            Row1("Camera and microphone", "Photos and scans go straight from ENotes' own camera into memory and are encrypted; they never reach your gallery. Recordings are encrypted the moment you stop, and the temporary file is wiped.")
            Divider1()
            Row1("Hidden photo details", "Location, camera and date details are removed from photos you add.")
            Divider1()
            Row1("Reminders, widget and quick tile", "A reminder stores only the note's random number and the time outside the encryption, so it can go off while ENotes is locked. Notifications, the widget and the tile never show any note.")
            Divider1()
            Row1("Version history", "Earlier versions are kept in their own encrypted files, with their own key.")
            Divider1()
            Row1("Encrypted files", "${model.vault.noteFileCount()} note files, plus attachments, folders and private settings")
        }
        Note1("No app can promise to be unhackable. The weak points left are a guessable password and harmful software already on the phone. Use a strong password and keep your phone updated.")
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
private fun Check(title: String, value: String, good: Boolean) {
    val c = LocalEN.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (good) Icons.Rounded.CheckCircle else Icons.Rounded.Warning, null, tint = if (good) c.ok else Color(0xFFF08A24), modifier = Modifier.size(22.dp))
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, color = c.text, style = MaterialTheme.typography.bodyLarge)
            Text(value, color = c.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Opens a TorusApps.com page (or the email app) outside ENotes. Nothing about your notes is sent. */
fun openLink(ctx: Context, url: String) {
    val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(i) }.onFailure {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("ENotes", url))
        android.widget.Toast.makeText(ctx, "No app to open it. Link copied.", android.widget.Toast.LENGTH_SHORT).show()
    }
}
