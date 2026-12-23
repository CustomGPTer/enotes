// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.enotes.BuildConfig
import uk.jj.enotes.ENotesApp
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Attachment
import uk.jj.enotes.data.ENoteFile
import uk.jj.enotes.data.Importers
import uk.jj.enotes.data.Markdown
import uk.jj.enotes.data.Note
import uk.jj.enotes.data.NoteVersion
import uk.jj.enotes.data.Template
import uk.jj.enotes.data.Templates
import uk.jj.enotes.data.asMarkdown
import uk.jj.enotes.data.asPlainText
import uk.jj.enotes.media.ImageTools
import uk.jj.enotes.media.PlainFiles
import uk.jj.enotes.security.Integrity
import uk.jj.enotes.system.AppLooks
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---------------- Links ----------------

@Composable
fun LinkPicker(selfId: String, onDismiss: () -> Unit, onPick: (Note) -> Unit) {
    val model = LocalModel.current
    val c = LocalEN.current
    val notes by model.notes.collectAsState()
    var q by remember { mutableStateOf("") }
    // A locked note is not mentioned at all here, not even to say that a title is already taken.
    val pool = notes.filter { !it.isDeleted && it.id != selfId && model.needsExtraUnlock(it) == null }
        .filter { q.isBlank() || it.displayTitle.contains(q, true) }.sortedByDescending { it.modified }.take(40)
    Dialog1("Link to a note", onDismiss) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.bg).padding(14.dp)) {
            PrivateField(q, { q = it }, "Find a note", Modifier.fillMaxWidth(), autoFocus = true)
        }
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            if (q.isNotBlank() && notes.none { it.title.equals(q.trim(), true) && model.needsExtraUnlock(it) == null }) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                val n = Note(title = q.trim()); model.upsert(n); onPick(n)
            }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.NoteAdd, null, tint = c.accent); Text("  New note \"${q.trim()}\"", color = c.accent)
            }
            pool.forEach { n ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(n) }.padding(12.dp)) {
                    Text(n.displayTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(shortDate(n.modified), color = c.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (pool.isEmpty() && q.isBlank()) Note1("No other notes yet.")
        }
    }
}

// ---------------- Reminders ----------------

private val dayFmt = SimpleDateFormat("EEE d MMM", Locale.UK)
private val timeFmt = SimpleDateFormat("HH:mm", Locale.UK)
fun reminderLabel(at: Long, repeat: Int): String {
    val now = Calendar.getInstance(); val c = Calendar.getInstance().apply { timeInMillis = at }
    val day = when {
        c.get(Calendar.YEAR) == now.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) -> "Today"
        c.get(Calendar.YEAR) == now.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) + 1 -> "Tomorrow"
        else -> dayFmt.format(Date(at))
    }
    return "$day ${timeFmt.format(Date(at))}" + when (repeat) { 1 -> " · daily"; 2 -> " · weekly"; 3 -> " · monthly"; else -> "" }
}

/** The calendar works in UTC, so it is given midnight UTC of the day it is here. Otherwise a late or early time lands on the day next door. */
fun pickerDay(at: Long): Long {
    val here = Calendar.getInstance().apply { timeInMillis = at }
    return Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { clear(); set(here.get(Calendar.YEAR), here.get(Calendar.MONTH), here.get(Calendar.DAY_OF_MONTH)) }.timeInMillis
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReminderDialog(note: Note, onDismiss: () -> Unit, onSet: (Long?, Int) -> Unit) {
    val c = LocalEN.current
    val ctx = LocalContext.current
    val start = note.reminderAt ?: Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0) }.timeInMillis
    var at by remember { mutableStateOf(start) }
    var repeat by remember { mutableStateOf(note.repeat) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    // Asked for before the reminder is set, so a refusal can be shown instead of leaving a reminder that never appears.
    var blocked by remember { mutableStateOf(false) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) onSet(at, repeat) else blocked = true }
    fun at(daysAhead: Int, hour: Int, nextMonday: Boolean = false) = Calendar.getInstance().apply {
        if (nextMonday) { do add(Calendar.DAY_OF_YEAR, 1) while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) } else add(Calendar.DAY_OF_YEAR, daysAhead)
        set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    Dialog1("Remind me", onDismiss, if (blocked) "Set anyway" else "Set", {
        if (blocked) onSet(at, repeat)
        else if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        else if (!uk.jj.enotes.system.AndroidReminders.canNotify(ctx)) blocked = true
        else onSet(at, repeat)
    }, confirmEnabled = at > System.currentTimeMillis() || repeat != 0) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tonight = at(0, 18)
            if (tonight > System.currentTimeMillis()) Chip("This evening", false) { at = tonight }
            Chip("Tomorrow morning", false) { at = at(1, 9) }
            Chip("Next Monday", false) { at = at(0, 9, nextMonday = true) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.bg).clickable { pickDate = true }.padding(14.dp)) { Text(dayFmt.format(Date(at)), color = c.text) }
            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.bg).clickable { pickTime = true }.padding(14.dp)) { Text(timeFmt.format(Date(at)), color = c.text) }
        }
        Text("Repeat", color = c.muted, style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Never", "Daily", "Weekly", "Monthly").forEachIndexed { i, l -> Chip(l, repeat == i) { repeat = i } }
        }
        if (blocked || (note.reminderAt != null && !uk.jj.enotes.system.AndroidReminders.canNotify(ctx))) {
            Note1("Notifications from ENotes are turned off on this phone, so the reminder will not appear.", warn = true)
            TextButton(onClick = { runCatching { ctx.startActivity(uk.jj.enotes.system.AndroidReminders.notificationSettings(ctx)) }; blocked = false }) { Text("Turn notifications on", color = c.accent) }
        }
        Note1("The notification only says \"ENotes reminder\". It never shows what the note says.")
        if (note.reminderAt != null) TextButton(onClick = { onSet(null, 0) }) { Text("Remove reminder", color = c.danger) }
    }
    if (pickDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = pickerDay(at))
        DatePickerDialog(onDismissRequest = { pickDate = false }, confirmButton = {
            TextButton(onClick = {
                st.selectedDateMillis?.let { d ->
                    val old = Calendar.getInstance().apply { timeInMillis = at }
                    val utc = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = d }
                    at = Calendar.getInstance().apply { set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), old.get(Calendar.HOUR_OF_DAY), old.get(Calendar.MINUTE), 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
                }
                pickDate = false
            }) { Text("OK", color = c.accent) }
        }) { DatePicker(st) }
    }
    if (pickTime) {
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        val st = rememberTimePickerState(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true)
        Dialog1("Time", { pickTime = false }, "OK", {
            at = Calendar.getInstance().apply { timeInMillis = at; set(Calendar.HOUR_OF_DAY, st.hour); set(Calendar.MINUTE, st.minute); set(Calendar.SECOND, 0) }.timeInMillis
            pickTime = false
        }) { TimePicker(st) }
    }
}

// ---------------- Export ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(note: Note, onDismiss: () -> Unit) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val cs = rememberCoroutineScope()
    val app = ctx.applicationContext as ENotesApp
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var warn by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var protect by remember { mutableStateOf(false) }
    // Written straight into the file the user picks, so nothing big has to be held in memory while they choose.
    var pending by remember { mutableStateOf<(suspend (java.io.OutputStream) -> Unit)?>(null) }
    val base = note.displayTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60)

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        app.holdLock = false
        val p = pending; pending = null
        if (uri == null || p == null) return@rememberLauncherForActivityResult
        busy = true
        cs.launch {
            val ok = runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { p(it) } } }.isSuccess
            if (!ok) runCatching { android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri) }
            msg = if (ok) "Saved." else "Could not save."; busy = false
        }
    }
    fun save(name: String, write: suspend (java.io.OutputStream) -> Unit) { pending = write; app.holdLock = true; saver.launch(name) }
    fun save(bytes: ByteArray, name: String) = save(name) { it.write(bytes) }
    fun share(f: java.io.File, mime: String) {
        val uri = FileProvider.getUriForFile(ctx, "uk.jj.enotes.files", f)
        app.holdLock = true
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Send").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    fun run(block: suspend () -> Unit) { busy = true; cs.launch { runCatching { block() }.onFailure { msg = "That didn't work: ${it.message}" }; busy = false } }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
            Text("Export or share", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.padding(horizontal = 12.dp))
            msg?.let { Note1(it) }
            if (busy) Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(color = c.accent, modifier = Modifier.size(20.dp)); Text("  Preparing…", color = c.muted) }
            SectionLabel("Stays encrypted")
            Row1("Protected ENotes file (.enote)", "Locked with a password you choose. Opens in ENotes on any phone, with its pictures and files.", Icons.Rounded.Lock, onClick = { protect = true })
            SectionLabel("Leaves the encryption")
            Row1("PDF", "Looks like the note, with pictures", Icons.Rounded.Description, onClick = {
                warn = "Making a PDF" to { run { val b = NotePdf.build(ctx, model, note); save(b, "$base.pdf") } }
            })
            Row1("Print", "Through your phone's print service", Icons.Rounded.Print, onClick = {
                warn = "Printing" to { run { val b = NotePdf.build(ctx, model, note); app.holdLock = true; NotePdf.print(ctx, base, b) } }
            })
            Row1("Markdown (.md)", "Keeps headings, lists and checklists; works in most notes apps", Icons.AutoMirrored.Rounded.Article, onClick = {
                warn = "Saving as Markdown" to { save(note.asMarkdown().toByteArray(), "$base.md") }
            })
            Row1("Plain text (.txt)", "Just the words", Icons.Rounded.TextSnippet, onClick = {
                warn = "Saving as text" to { save(note.asPlainText().toByteArray(), "$base.txt") }
            })
            Row1("Share as text", "Send the words to another app", Icons.Rounded.Share, onClick = {
                warn = "Sharing" to {
                    app.holdLock = true
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, note.asPlainText()), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            })
        }
    }
    warn?.let { (what, go) -> LeaveWarning(what, { warn = null; go() }, { warn = null }) }
    if (protect) PasswordForFile("Protect this note", "Anyone you send it to needs this password. It is not your ENotes password unless you choose it.",
        confirmTwice = true, onDismiss = { protect = false }) { pw, toShare ->
        protect = false
        if (toShare) run {
            val f = PlainFiles.shared("$base.enote")
            withContext(Dispatchers.IO) { f.outputStream().buffered().use { ENoteFile.write(model, note, pw, it) } }
            share(f, "application/octet-stream")
        } else save("$base.enote") { ENoteFile.write(model, note, pw, it) }
    }
}

/** Asks for a password for a .enote file. */
@Composable
fun PasswordForFile(title: String, sub: String, confirmTwice: Boolean, onDismiss: () -> Unit, onOk: (CharArray, Boolean) -> Unit) {
    val c = LocalEN.current
    var p1 by remember { mutableStateOf("") }; var p2 by remember { mutableStateOf("") }
    val ok = p1.length >= (if (confirmTwice) 8 else 1) && (!confirmTwice || p1 == p2)
    Dialog1(title, onDismiss, if (confirmTwice) "Save" else "Open", { onOk(p1.toCharArray(), false) }, confirmEnabled = ok) {
        Text(sub, color = c.muted, style = MaterialTheme.typography.bodySmall)
        SecretField(p1, { p1 = it }, "Password", pin = false)
        if (confirmTwice) {
            SecretField(p2, { p2 = it }, "Type it again", pin = false, isError = p2.isNotEmpty() && p1 != p2)
            if (p1.isNotEmpty() && p1.length < 8) Text("At least 8 characters.", color = c.danger, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { onOk(p1.toCharArray(), true) }, enabled = ok) { Icon(Icons.Rounded.Share, null, tint = c.accent); Text("  Send instead of saving", color = c.accent) }
        }
    }
}

// ---------------- Templates ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatePicker(onDismiss: () -> Unit, onPick: (Template) -> Unit) {
    val model = LocalModel.current
    val c = LocalEN.current
    val state by model.privateState.collectAsState()
    var del by remember { mutableStateOf<Template?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 30.dp)) {
            Text("Start from a template", style = MaterialTheme.typography.titleMedium, color = c.text)
            if (state.templates.isNotEmpty()) {
                SectionLabel("Yours")
                state.templates.forEach { t -> TemplateRow(t, onClick = { onPick(t) }, onDelete = { del = t }) }
            }
            SectionLabel("Ready-made")
            Templates.builtIn.forEach { t -> TemplateRow(t, onClick = { onPick(t) }, onDelete = null) }
            Note1("To make your own, open a note, tap ⋮ and choose Save as template.")
        }
    }
    del?.let { t -> Dialog1("Delete \"${t.name}\"?", { del = null }, "Delete", { model.deleteTemplate(t.id); del = null }, danger = true) { Text("Notes made from it are not affected.", color = c.muted) } }
}

@Composable
private fun TemplateRow(t: Template, onClick: () -> Unit, onDelete: (() -> Unit)?) {
    val c = LocalEN.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(c.bg).clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t.name, color = c.text, style = MaterialTheme.typography.titleMedium)
            Text(Markdown.fill(t.doc.plainWithMarkers()).lines().filter { it.isNotBlank() }.take(3).joinToString("  ·  ").take(90), color = c.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onDelete != null) androidx.compose.material3.IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Delete template", tint = c.muted) }
    }
}

fun noteFromTemplate(t: Template): Note {
    val now = System.currentTimeMillis()
    // Placeholders in the body: fill them in and keep the formatting lined up.
    var doc = t.doc
    listOf("{date}", "{time}").forEach { ph ->
        while (true) {
            val i = doc.text.indexOf(ph); if (i < 0) break
            val rep = Markdown.fill(ph, now); val d = rep.length - ph.length
            doc = uk.jj.enotes.data.RichDoc(doc.text.replaceRange(i, i + ph.length, rep), doc.spans.map { sp ->
                when { sp.s > i -> sp.copy(s = sp.s + d, e = sp.e + d); sp.e > i -> sp.copy(e = sp.e + d); else -> sp }
            })
        }
    }
    return Note(title = Markdown.fill(t.title, now), doc = doc)
}

// ---------------- Version history ----------------

@Composable
fun VersionsScreen(noteId: String, nav: Nav) {
    val model = LocalModel.current
    val c = LocalEN.current
    val list by produceState<List<NoteVersion>?>(null, noteId) { value = model.versions(noteId).reversed() }
    var view by remember { mutableStateOf<NoteVersion?>(null) }
    Page("Version history", { nav.pop() }) {
        Text("ENotes keeps an earlier version whenever you come back to a note and change it, up to the last 40. They are encrypted like everything else.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
        when {
            list == null -> CircularProgressIndicator(color = c.accent)
            list!!.isEmpty() -> Note1("No earlier versions yet.")
            else -> Group {
                list!!.forEachIndexed { i, v ->
                    if (i > 0) Divider1()
                    val words = v.doc.text.split(Regex("\\s+")).count { it.isNotBlank() }
                    Row1(fullDate(v.t), "${v.title.ifBlank { "Untitled" }} · $words words", Icons.Rounded.Restore, onClick = { view = v })
                }
            }
        }
        Spacer(Modifier.height(30.dp))
    }
    view?.let { v ->
        Dialog1(fullDate(v.t), { view = null }, "Restore this version", {
            model.restoreVersion(noteId, v); view = null; nav.pop()
        }) {
            Text(v.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleMedium, color = c.text)
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                Text(v.doc.plainWithMarkers(), color = c.text, style = MaterialTheme.typography.bodyMedium)
            }
            Note1("What the note says now is kept as a version too, so nothing is lost.")
        }
    }
}

// ---------------- Security check ----------------

private data class Check(val title: String, val detail: String, /** null = could not be checked, which is neither good nor bad. */ val ok: Boolean?, val action: String? = null, val go: (() -> Unit)? = null)

@Composable
fun SecurityScreen(nav: Nav) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val s by model.settings.flow.collectAsState()
    val notes by model.notes.collectAsState()
    val protection = remember { model.vault.keyProtection() }
    val damaged by model.damaged.collectAsState()
    val genuine = remember { Integrity.genuine(ctx) }
    val deviceSecure = remember { (ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure }
    val patchAgeDays = remember {
        runCatching { (System.currentTimeMillis() - SimpleDateFormat("yyyy-MM-dd", Locale.UK).parse(Build.VERSION.SECURITY_PATCH)!!.time) / 86_400_000L }.getOrDefault(0L)
    }
    val backupAge = if (s.lastBackup == 0L) -1 else (System.currentTimeMillis() - s.lastBackup) / 86_400_000L
    val checks = listOf(
        Check("Encryption key in secure hardware", protection, protection.contains("StrongBox") || protection.contains("TEE") || protection.contains("Secure")),
        Check(if (model.lockType == "pin") "Unlocking with a PIN" else "Unlocking with a password",
            if (model.lockType == "pin") "A password is much harder to guess than a PIN." else "Good. Keep it long and only for ENotes.", model.lockType != "pin",
            if (model.lockType == "pin") "Switch" else null) { nav.push(Route.ChangePassword) },
        Check("Backup", when { backupAge < 0 -> "You have never made a backup. Uninstalling would lose everything."; backupAge > 30 -> "Last backup $backupAge days ago."; else -> "Last backup ${fullDate(s.lastBackup)}." },
            backupAge in 0..30, if (backupAge !in 0..30) "Back up" else null) { nav.push(Route.Backup) },
        Check("Auto-lock", uk.jj.enotes.data.AUTO_LOCK.firstOrNull { it.first == s.autoLockSecs }?.second ?: "", s.autoLockSecs <= 60, if (s.autoLockSecs > 60) "Change" else null) { nav.push(Route.Settings) },
        Check("Lock when the screen turns off", if (s.lockOnScreenOff) "On" else "Off", s.lockOnScreenOff, if (!s.lockOnScreenOff) "Turn on" else null) { model.settings.update { it.copy(lockOnScreenOff = true) } },
        Check("Screenshots blocked", if (s.blockScreenshots) "On, and hidden in recent apps" else "Off", s.blockScreenshots, if (!s.blockScreenshots) "Turn on" else null) { model.settings.update { it.copy(blockScreenshots = true) } },
        Check("Private keyboard", if (s.privateKeyboard) "On" else "Off", s.privateKeyboard, if (!s.privateKeyboard) "Turn on" else null) { model.settings.update { it.copy(privateKeyboard = true) } },
        Check("Copied text cleared", if (s.clearClipboard) "After 30 seconds" else "Off", s.clearClipboard, if (!s.clearClipboard) "Turn on" else null) { model.settings.update { it.copy(clearClipboard = true) } },
        Check("Phone screen lock", if (deviceSecure) "Set" else "Your phone has no screen lock, so anyone holding it can use it.", deviceSecure,
            if (!deviceSecure) "Set up" else null) { runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
        Check("Phone security updates", "Security patch ${Build.VERSION.SECURITY_PATCH}" + if (patchAgeDays > 120) " — over 4 months old" else "", patchAgeDays <= 120,
            if (patchAgeDays > 120) "Check" else null) { runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
        Check("Genuine ENotes", when (genuine) { true -> "Signed with the ENotes release key"; false -> "This copy was signed by someone else"; null -> "Could not be checked, so it doesn't count either way" }, genuine),
        *(if (damaged > 0) arrayOf(Check("Damaged files", "$damaged file${if (damaged == 1) "" else "s"} in your notebook could not be opened. Nothing was deleted. Make a new backup of what is here, and look for an older one.", false, "Back up") { nav.push(Route.Backup) }) else emptyArray()),
        Check("No internet access", "ENotes cannot send anything anywhere", true),
    )
    val known = checks.count { it.ok != null }
    val good = checks.count { it.ok == true }
    Page("Security check", { nav.pop() }) {
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            val frac = good.toFloat() / known
            val ring = if (frac >= 0.9f) c.ok else if (frac >= 0.7f) Color(0xFFF08A24) else c.danger
            Canvas(Modifier.size(150.dp)) {
                drawArc(c.cardBorder, -90f, 360f, false, style = Stroke(14.dp.toPx(), cap = StrokeCap.Round), topLeft = Offset(7.dp.toPx(), 7.dp.toPx()), size = Size(size.width - 14.dp.toPx(), size.height - 14.dp.toPx()))
                drawArc(ring, -90f, 360f * frac, false, style = Stroke(14.dp.toPx(), cap = StrokeCap.Round), topLeft = Offset(7.dp.toPx(), 7.dp.toPx()), size = Size(size.width - 14.dp.toPx(), size.height - 14.dp.toPx()))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$good/$known", style = MaterialTheme.typography.headlineSmall, color = c.text)
                Text(when { good < known -> "${known - good} to look at"; known < checks.size -> "${checks.size - known} not checked"; else -> "All good" }, style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
        }
        Group {
            checks.sortedBy { when (it.ok) { false -> 0; null -> 1; true -> 2 } }.forEachIndexed { i, ch ->
                if (i > 0) Divider1()
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(when (ch.ok) { true -> Icons.Rounded.CheckCircle; false -> Icons.Rounded.Warning; null -> Icons.AutoMirrored.Rounded.HelpOutline },
                        when (ch.ok) { true -> "Good"; false -> "To look at"; null -> "Not checked" }, tint = when (ch.ok) { true -> c.ok; false -> Color(0xFFF08A24); null -> c.muted }, modifier = Modifier.size(22.dp))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(ch.title, color = c.text, style = MaterialTheme.typography.bodyLarge)
                        Text(ch.detail, color = c.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    if (ch.action != null && ch.go != null) TextButton(onClick = ch.go) { Text(ch.action, color = c.accent) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Group {
            Row1("Notes with their own lock", "${notes.count { it.locked && !it.isDeleted }}", Icons.Rounded.Lock)
            Divider1()
            val tries = remember { model.wrongTryCount() }
            Row1("Wrong tries logged", if (tries == 0) "None" else "$tries", Icons.Rounded.Lock, onClick = { nav.push(Route.WrongTries) })
            Divider1()
            Row1("How your notes are protected", "Encryption details", Icons.Rounded.Lock, onClick = { nav.push(Route.Encryption) })
        }
        Spacer(Modifier.height(30.dp))
    }
}

// ---------------- Import ----------------

@Composable
fun ImportScreen(nav: Nav) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val cs = rememberCoroutineScope()
    val app = ctx.applicationContext as ENotesApp
    var busy by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var enoteUri by remember { mutableStateOf<Uri?>(null) }

    fun read(u: Uri) = ctx.contentResolver.openInputStream(u)!!.use { Importers.readUpTo(it, Importers.MAX_TEXT) }
    val keep = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        app.holdLock = false; u ?: return@rememberLauncherForActivityResult
        busy = "Reading Google Keep notes…"
        cs.launch {
            runCatching {
                val list = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { Importers.fromKeepTakeout(it) } }
                list.forEach { k -> model.upsert(k.note) }
                // Then the pictures, one at a time, so a big export never has to fit in memory.
                var lost = list.sumOf { it.missing }
                val users = list.flatMap { k -> k.images.map { (mime, path) -> path to (k.note.id to mime) } }.groupBy({ it.first }, { it.second })
                var done = 0
                if (users.isNotEmpty()) withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { z -> Importers.keepImages(z, users.keys) { path, bytes ->
                    busy = "Adding photo ${++done} of ${users.size}…"
                    users.getValue(path).forEach { (id, mime) ->
                        val ok = bytes != null && runCatching {
                            val im = ImageTools.importImage(bytes, mime)
                            val ext = if (im.mime == "image/png") "png" else if (im.mime == "image/gif") "gif" else "jpg"
                            val att = Attachment(kind = AttKind.Image.code, name = "Keep photo.$ext", mime = im.mime, size = im.bytes.size.toLong(), w = im.w, h = im.h)
                            model.putBlobBytes(att.id, im.bytes)
                            withContext(Dispatchers.Main) {
                                val n = model.note(id)!!
                                model.cursors[id] = n.doc.text.length
                                model.attachToNote(id, att)
                                model.update(id) { it.copy(modified = n.modified) }
                            }
                        }.isSuccess
                        if (!ok) lost++
                    }
                } } }
                lost += users.size - done
                list.size to lost
            }.onSuccess { (n, lost) ->
                msg = when { n == 0 -> "There were no Google Keep notes in that file."
                    lost > 0 -> "Imported $n note${if (n == 1) "" else "s"} from Google Keep. $lost picture${if (lost == 1) " was" else "s were"} missing from the export or could not be read."
                    else -> "Imported $n note${if (n == 1) "" else "s"} from Google Keep." }
            }.onFailure { msg = "That file could not be read as a Google Keep export." }
            busy = null
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        app.holdLock = false; if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = "Importing…"
        cs.launch {
            var count = 0
            uris.forEach { u ->
                runCatching {
                    val name = displayName(ctx, u) ?: "Note.txt"
                    val text = withContext(Dispatchers.IO) { String(read(u)) }
                    val n = if (name.endsWith(".md", true) || name.endsWith(".markdown", true)) Importers.fromMarkdown(name, text, model.notes.value) else Importers.fromText(name, text)
                    model.upsert(n); count++
                }
            }
            val failed = uris.size - count
            msg = "Imported $count note${if (count == 1) "" else "s"}." + if (failed > 0) " $failed file${if (failed == 1) "" else "s"} could not be read or ${if (failed == 1) "was" else "were"} too big." else ""; busy = null
        }
    }
    val enote = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> app.holdLock = false; enoteUri = u }

    Page("Import notes", { nav.pop() }) {
        Text("Bring notes in from elsewhere. Everything imported is encrypted straight away. The files you pick are not changed or deleted.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
        busy?.let { Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(color = c.accent, modifier = Modifier.size(20.dp)); Text("  $it", color = c.muted) } }
        msg?.let { Note1(it) }
        Group {
            Row1("ENotes file (.enote)", "A note someone sent you, or that you exported", Icons.Rounded.Lock, onClick = { app.holdLock = true; enote.launch(arrayOf("*/*")) })
            Divider1()
            Row1("Text or Markdown files", "Pick one or many .txt or .md files. Headings, lists and checklists come across.", Icons.AutoMirrored.Rounded.Notes, onClick = { app.holdLock = true; files.launch(arrayOf("text/*", "application/octet-stream")) })
            Divider1()
            Row1("Google Keep", "Your Google Takeout zip of Keep. Notes, checklists, labels, colours, pins and photos.", Icons.Rounded.Download, onClick = { app.holdLock = true; keep.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) })
        }
        SectionLabel("From Samsung Notes")
        Text("In Samsung Notes, open a note, tap ⋮ then Save as file and choose Text or PDF. Import a text file here, or add a PDF to a note with the + button.",
            style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(horizontal = 6.dp))
        Spacer(Modifier.height(30.dp))
    }
    enoteUri?.let { u ->
        PasswordForFile("Open protected note", "Type the password it was protected with.", confirmTwice = false, onDismiss = { enoteUri = null }) { pw, _ ->
            enoteUri = null; busy = "Opening…"
            cs.launch {
                runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!! }.use { ENoteFile.read(model, it, pw) } }
                    .onSuccess { msg = "Added \"${it.displayTitle}\"." }
                    .onFailure { msg = if (it is uk.jj.enotes.crypto.BadKeyException) "Wrong password for that file." else (it.message ?: "That file could not be opened.") }
                busy = null
            }
        }
    }
}

// ---------------- Share into ENotes ----------------

@Composable
fun ShareInDialog(share: uk.jj.enotes.data.PendingAction.Share, onDone: (Note?) -> Unit) {
    val model = LocalModel.current
    val ctx = LocalContext.current
    val c = LocalEN.current
    val cs = rememberCoroutineScope()
    var pickExisting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val notes by model.notes.collectAsState()
    var trouble by remember { mutableStateOf<Pair<String, Note?>?>(null) }
    var q by remember { mutableStateOf("") }
    fun into(target: Note?) {
        busy = true
        cs.launch {
            // If the note is open, save what has been typed in it first. The open editor then picks up what is added here.
            model.commitEditors()
            val id = target?.id ?: Note(title = share.subject ?: "").also { model.newDraft(it) }.id
            share.text?.takeIf { it.isNotBlank() }?.let { t ->
                model.update(id) { n -> n.copy(doc = n.doc.copy(text = if (n.doc.text.isEmpty()) t else n.doc.text.trimEnd('\n') + "\n" + t), modified = System.currentTimeMillis()) }
            }
            val failed = mutableListOf<String>()
            share.uris.forEach { u ->
                val name = displayName(ctx, u) ?: "File"
                runCatching {
                    val mime = ctx.contentResolver.getType(u) ?: "application/octet-stream"
                    val att = if (mime.startsWith("image/")) {
                        val raw = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { Importers.readUpTo(it, Importers.MAX_PICTURE) } }
                        val im = withContext(Dispatchers.Default) { ImageTools.importImage(raw, mime) }
                        Attachment(kind = AttKind.Image.code, name = name, mime = im.mime, size = im.bytes.size.toLong(), w = im.w, h = im.h).also { model.putBlobBytes(it.id, im.bytes) }
                    } else {
                        val kind = when { mime == "application/pdf" -> AttKind.Pdf; mime.startsWith("audio/") -> AttKind.Audio; else -> AttKind.File }
                        val pages = if (kind == AttKind.Pdf) runCatching { ctx.contentResolver.openFileDescriptor(u, "r")!!.use { android.graphics.pdf.PdfRenderer(it).use { r -> r.pageCount } } }.getOrDefault(0) else 0
                        val a = Attachment(kind = kind.code, name = name, mime = mime, pages = pages)
                        val size = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { model.putBlob(a.id, it) } }
                        a.copy(size = size)
                    }
                    model.commitEditors()
                    model.cursors[id] = model.note(id)!!.doc.text.length
                    model.attachToNote(id, att)
                }.onFailure { failed += name }
            }
            busy = false
            // A new note that ended up with nothing in it is not kept.
            val n = model.note(id)
            val kept = if (target == null && n?.isEmpty == true) { model.saveFromEditor(n); null } else n
            if (failed.isEmpty()) onDone(kept)
            else trouble = (if (failed.size == share.uris.size && share.text.isNullOrBlank()) "Nothing was added. " else "The rest was added. ") +
                "Could not read: ${failed.take(5).joinToString(", ")}${if (failed.size > 5) " and ${failed.size - 5} more" else ""}. Try sharing ${if (failed.size == 1) "it" else "them"} again." to kept
        }
    }
    val t = trouble
    if (t != null) Dialog1("Some files could not be added", { onDone(t.second) }, dismissText = "OK") { Text(t.first, color = c.muted) }
    else if (pickExisting) Dialog1("Add to which note?", { pickExisting = false }) {
        val open = notes.filter { !it.isDeleted && model.needsExtraUnlock(it) == null }
        val found = if (q.isBlank()) open.sortedByDescending { it.modified } else searchNotes(open, q).map { it.note }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.bg).padding(14.dp)) { PrivateField(q, { q = it }, "Find a note", Modifier.fillMaxWidth()) }
        if (found.isEmpty()) Note1("No notes match.")
        androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 320.dp)) {
            items(found.size, key = { found[it].id }) { i ->
                val n = found[i]
                Text(n.displayTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { pickExisting = false; into(n) }.padding(12.dp))
            }
        }
    } else Dialog1("Add to ENotes", { onDone(null) }, "New note", { into(null) }, confirmEnabled = !busy) {
        val what = listOfNotNull(share.text?.takeIf { it.isNotBlank() }?.let { "some text" }, share.uris.size.takeIf { it > 0 }?.let { "$it file${if (it == 1) "" else "s"}" }).joinToString(" and ")
        Text("You shared $what. It will be encrypted as soon as it is added.", color = c.muted)
        if (busy) CircularProgressIndicator(color = c.accent) else TextButton(onClick = { pickExisting = true }) { Text("Add to an existing note", color = c.accent) }
    }
}

// ---------------- App name and icon ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppLookDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalEN.current
    var current by remember { mutableStateOf(AppLooks.current(ctx)) }
    var confirm by remember { mutableStateOf<String?>(null) }
    Dialog1("Name and icon on your phone", onDismiss, dismissText = "Close") {
        Text("Choose how ENotes appears on your home screen and app list. Your notes are not affected.", color = c.muted, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            AppLooks.all.forEach { l ->
                Column(Modifier.width(78.dp).clip(RoundedCornerShape(16.dp)).background(if (l.key == current) c.accentSoft else Color.Transparent)
                    .border(if (l.key == current) 2.dp else 0.dp, c.accent, RoundedCornerShape(16.dp)).clickable { if (l.key != current) confirm = l.key }.padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    LookIcon(l.key)
                    Text(l.label, color = c.text, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
    confirm?.let { key ->
        Dialog1("Change to \"${AppLooks.all.first { it.key == key }.label}\"?", { confirm = null }, "Change", {
            AppLooks.apply(ctx, key); current = key; confirm = null
        }) { Text("Your launcher may take a few seconds to update, and any home-screen shortcut to ENotes may need adding again.", color = c.muted) }
    }
}

/** Draws a launcher icon (background and picture layers) the way the home screen shows it. */
@Composable
fun LookIcon(key: String, size: androidx.compose.ui.unit.Dp = 52.dp) {
    val (bg, fg) = when (key) {
        "Notes" -> uk.jj.enotes.R.drawable.ic_alias_notes_bg to uk.jj.enotes.R.drawable.ic_alias_notes_fg
        "Notepad" -> uk.jj.enotes.R.drawable.ic_alias_notepad_bg to uk.jj.enotes.R.drawable.ic_alias_notepad_fg
        "Memo" -> uk.jj.enotes.R.drawable.ic_alias_memo_bg to uk.jj.enotes.R.drawable.ic_alias_memo_fg
        "Lists" -> uk.jj.enotes.R.drawable.ic_alias_lists_bg to uk.jj.enotes.R.drawable.ic_alias_lists_fg
        "Journal" -> uk.jj.enotes.R.drawable.ic_alias_journal_bg to uk.jj.enotes.R.drawable.ic_alias_journal_fg
        else -> uk.jj.enotes.R.drawable.ic_launcher_background to uk.jj.enotes.R.drawable.ic_launcher_foreground
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.27f)), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(bg), null, modifier = Modifier.requiredSize(size * 1.5f))
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(fg), null, modifier = Modifier.requiredSize(size * 1.5f))
    }
}

