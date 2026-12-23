// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.layout.FlowRow
import android.util.TypedValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatClear
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.runtime.rememberCoroutineScope
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Attachment
import uk.jj.enotes.media.ImageTools
import uk.jj.enotes.media.Thumbs
import uk.jj.enotes.data.NOTE_COLOURS
import uk.jj.enotes.data.Note
import uk.jj.enotes.editor.EditorLook
import uk.jj.enotes.editor.RichEditText

private val HIGHLIGHTS = listOf(0x66FFE14D, 0x6655D68A, 0x6670A7FF, 0x66FF7AB6, 0x66FFA94D).map { it.toInt() }
private val TEXT_COLOURS = listOf(0xFFE5484D, 0xFFF08A24, 0xFF2BAA5C, 0xFF3D6BFF, 0xFF8E5CF7, 0xFF8A919E).map { it.toInt() }
private val SIZES = listOf(85 to "Small", 0 to "Normal", 125 to "Large", 160 to "Huge")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(id: String, nav: Nav, onOpenNote: (Note) -> Unit = {}) {
    val model = LocalModel.current
    val c = LocalEN.current
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val notes by model.notes.collectAsState()
    val settings by model.settings.flow.collectAsState()
    val start = remember { model.note(id) }
    if (start == null) { LaunchedEffect(Unit) { nav.pop() }; return }
    val note = notes.firstOrNull { it.id == id } ?: start
    val folders by model.folders.collectAsState()

    var title by remember { mutableStateOf(start.title) }
    /** The note as this editor last loaded or saved it. If the stored one differs, something else has changed it. */
    val known = remember { arrayOf(start) }
    /** Set while one of the note's own screens (camera, drawing, a photo) is opening on top. */
    val stepping = remember { booleanArrayOf(false) }
    var dirty by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var moveDialog by remember { mutableStateOf(false) }
    var tagDialog by remember { mutableStateOf(false) }
    var colourDialog by remember { mutableStateOf(false) }
    var infoDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var reminderDialog by remember { mutableStateOf(false) }
    var exportSheet by remember { mutableStateOf(false) }
    var linkFrom by remember { mutableStateOf<Int?>(null) }
    var backlinksDialog by remember { mutableStateOf(false) }
    var templateSaved by remember { mutableStateOf(false) }
    var pop by remember { mutableStateOf<String?>(null) }

    val cs = rememberCoroutineScope()
    val app = ctx.applicationContext as uk.jj.enotes.ENotesApp
    var insertMenu by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (model.editorStart == "voice") { model.editorStart = null; recording = true } }
    var audio by remember { mutableStateOf<Attachment?>(null) }
    var fileSheet by remember { mutableStateOf<Attachment?>(null) }
    var importing by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val loading = remember { mutableSetOf<String>() }
    val look = remember { EditorLook(density, c.accent.toArgb(), c.text.toArgb(), c.muted.toArgb()) }
    look.accent = c.accent.toArgb(); look.text = c.text.toArgb(); look.muted = c.muted.toArgb()
    look.card = c.card.toArgb(); look.border = c.cardBorder.toArgb()
    val editor = remember {
        RichEditText(ctx, look).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            hint = "Start writing…"
            load(start.doc)
            onChange = { dirty++ }
            onSelection = { tick++ }
            look.attachment = { aid -> model.note(id)?.attachments?.firstOrNull { it.id == aid } }
            if (start.isEmpty) post { requestFocus(); showKeyboard(this) }
        }
    }
    editor.setPrivateKeyboard(settings.privateKeyboard)
    look.thumb = { a ->
        val key = "${a.id}:1080"
        Thumbs.cache.get(key) ?: run {
            if (loading.add(a.id)) cs.launch { loadThumb(model, a, 1080); editor.post { loading.remove(a.id); editor.relayoutAttachments(); editor.invalidate() } }
            null
        }
    }
    /** What is on screen, joined with anything added to the note from elsewhere since it was loaded. */
    fun current(): Note {
        val n = model.note(id) ?: note
        if (dirty == 0) return n
        val doc = editor.toDoc()
        return n.copy(title = title.trim(), doc = if (n.doc == known[0].doc) doc else joinDocs(doc, n, known[0]), modified = System.currentTimeMillis())
    }
    /** Shows what is stored, when something other than this editor has changed it. */
    fun reload(n: Note) {
        val at = editor.selectionEnd
        title = n.title
        editor.reload(n.doc, at)
        known[0] = n; dirty = 0
    }
    /** Saves [n] as the note's new state. */
    fun store(n: Note, leaving: Boolean = false) {
        val outside = model.note(id)?.doc.let { it != null && it != known[0].doc }
        model.saveFromEditor(n, leaving)
        val now = model.note(id) ?: return
        if (outside) reload(now) else { known[0] = now; dirty = 0 }
    }
    fun save() { if (dirty > 0) store(current()) }
    fun change(f: (Note) -> Note) = store(f(current()))
    fun go(r: Route) { model.cursors[id] = editor.selectionEnd.coerceAtLeast(0); save(); stepping[0] = true; nav.push(r) }
    fun close() { save(); nav.pop() }
    androidx.activity.compose.BackHandler { close() }
    editor.onAttachmentTap = { aid ->
        model.note(id)?.attachments?.firstOrNull { it.id == aid }?.let { a ->
            when (a.type) {
                AttKind.Image -> go(Route.Image(id, a.id))
                AttKind.Drawing -> go(Route.Drawing(id, a.id))
                AttKind.Audio -> audio = a
                else -> fileSheet = a
            }
        }
    }
    fun addPlaced(att: Attachment) {
        editor.insertAttachment(att.id, att.kind)
        // The attachment and its place in the text are saved together, so neither is ever stored without the other.
        change { n -> n.copy(attachments = n.attachments + att) }
        editor.relayoutAttachments(); editor.invalidate()
    }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        app.holdLock = false
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        cs.launch {
            var failed = 0
            uris.forEachIndexed { i, u ->
                importing = "Encrypting photo ${i + 1} of ${uris.size}…"
                runCatching {
                    val raw = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { uk.jj.enotes.data.Importers.readUpTo(it, uk.jj.enotes.data.Importers.MAX_PICTURE) } }
                    val im = withContext(Dispatchers.Default) { ImageTools.importImage(raw, ctx.contentResolver.getType(u)) }
                    raw.fill(0)
                    val att = Attachment(kind = AttKind.Image.code, name = (displayName(ctx, u) ?: noteName("Photo")).substringBeforeLast('.') + if (im.mime == "image/png") ".png" else if (im.mime == "image/gif") ".gif" else ".jpg",
                        mime = im.mime, size = im.bytes.size.toLong(), w = im.w, h = im.h)
                    model.putBlobBytes(att.id, im.bytes)
                    addPlaced(att)
                }.onFailure { failed++ }
            }
            importing = null
            if (failed > 0) problem = if (uris.size == 1) "That photo could not be added. It may be damaged, or no longer on the phone." else "$failed of ${uris.size} photos could not be added. They may be damaged, or no longer on the phone."
        }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        app.holdLock = false
        if (u == null) return@rememberLauncherForActivityResult
        cs.launch {
            importing = "Encrypting file…"
            runCatching {
                val mime = ctx.contentResolver.getType(u) ?: "application/octet-stream"
                val name = displayName(ctx, u) ?: "File"
                if (mime.startsWith("image/")) {
                    val raw = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { uk.jj.enotes.data.Importers.readUpTo(it, uk.jj.enotes.data.Importers.MAX_PICTURE) } }
                    val im = withContext(Dispatchers.Default) { ImageTools.importImage(raw, mime) }
                    val att = Attachment(kind = AttKind.Image.code, name = name, mime = im.mime, size = im.bytes.size.toLong(), w = im.w, h = im.h)
                    model.putBlobBytes(att.id, im.bytes); addPlaced(att)
                } else {
                    val kind = when { mime == "application/pdf" || name.endsWith(".pdf", true) -> AttKind.Pdf; mime.startsWith("audio/") -> AttKind.Audio; else -> AttKind.File }
                    val pages = if (kind == AttKind.Pdf) withContext(Dispatchers.IO) {
                        runCatching { ctx.contentResolver.openFileDescriptor(u, "r")!!.use { android.graphics.pdf.PdfRenderer(it).use { r -> r.pageCount } } }.getOrDefault(0)
                    } else 0
                    val dur = if (kind == AttKind.Audio) withContext(Dispatchers.IO) {
                        runCatching { android.media.MediaMetadataRetriever().run { setDataSource(ctx, u); val d = extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L; release(); d } }.getOrDefault(0L)
                    } else 0L
                    val att0 = Attachment(kind = kind.code, name = name, mime = if (kind == AttKind.Pdf) "application/pdf" else mime, pages = pages, durationMs = dur)
                    val size = ctx.contentResolver.openInputStream(u)!!.use { model.putBlob(att0.id, it) }
                    addPlaced(att0.copy(size = size))
                }
            }.onFailure { problem = "That file could not be added." }
            importing = null
        }
    }

    editor.typeface = fontFor(note.font)
    editor.readOnly = reading
    editor.onLinkTrigger = { pos -> linkFrom = pos }
    editor.onLinkTap = { nid -> model.note(nid)?.takeIf { !it.isDeleted }?.let { save(); onOpenNote(it) } }
    // Full screen while reading.
    val activity = LocalActivity.current
    DisposableEffect(reading) {
        val w = activity?.window
        val ctl = w?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        if (reading) ctl?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()) else ctl?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { ctl?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }

    LaunchedEffect(dirty) { if (dirty > 0) { delay(600); save() } }
    // Shared text, a finished drawing or anything else added while this note is open shows up straight away.
    LaunchedEffect(note.doc, note.title) {
        val n = model.note(id) ?: return@LaunchedEffect
        if (n.doc != known[0].doc || n.title != known[0].title) { if (dirty > 0) save() else reload(n) }
    }
    DisposableEffect(Unit) {
        val remove = model.onBeforeLock { save() }
        val removeCommit = model.onCommit { save() }
        onDispose {
            remove(); removeCommit()
            if (model.note(id) == null) return@onDispose
            // Only what was typed is written back. If nothing was, the stored note may already be newer than this.
            model.saveFromEditor(if (dirty > 0) current() else model.note(id)!!, leaving = !stepping[0])
            dirty = 0
            model.pruneAttachments(id)
        }
    }

    Column(Modifier.fillMaxSize().background(cardTint(note, c.bg, c.dark)).statusBarsPadding().navigationBarsPadding().imePadding()) {
        // Top bar
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { close() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = c.text) }
            if (reading) Text(title.ifBlank { note.displayTitle }, style = MaterialTheme.typography.titleLarge, color = c.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
            else PrivateField(title, { title = it; dirty++ }, "Title", Modifier.weight(1f).padding(start = 4.dp), private = settings.privateKeyboard, textSizeSp = 20f, bold = true)
            IconButton(onClick = { save(); reading = !reading }) {
                Icon(if (reading) Icons.Rounded.Edit else Icons.AutoMirrored.Rounded.MenuBook, if (reading) "Edit" else "Reading mode", tint = if (reading) c.accent else c.text)
            }
            if (!reading) Box {
                IconButton(onClick = { insertMenu = true }) { Icon(Icons.Rounded.Add, "Insert", tint = c.text) }
                DropdownMenu(insertMenu, { insertMenu = false }, containerColor = c.card, shape = RoundedCornerShape(18.dp)) {
                    MenuRow(Icons.Rounded.AddPhotoAlternate, "Photos") { insertMenu = false; app.holdLock = true; pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    MenuRow(Icons.Rounded.PhotoCamera, "Take a photo") { insertMenu = false; save(); go(Route.Camera(id, scan = false)) }
                    MenuRow(Icons.Rounded.DocumentScanner, "Scan a document") { insertMenu = false; save(); go(Route.Camera(id, scan = true)) }
                    MenuRow(Icons.Rounded.Draw, "Drawing") { insertMenu = false; save(); go(Route.Drawing(id, null)) }
                    MenuRow(Icons.Rounded.Mic, "Voice recording") { insertMenu = false; recording = true }
                    MenuRow(Icons.Rounded.AttachFile, "PDF or other file") { insertMenu = false; app.holdLock = true; pickFile.launch(arrayOf("*/*")) }
                }
            }
            IconButton(onClick = { change { it.copy(favourite = !note.favourite) } }) {
                Icon(if (note.favourite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (note.favourite) "Remove from favourites" else "Add to favourites",
                    tint = if (note.favourite) Color(0xFFF5B400) else c.text)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = c.text) }
                DropdownMenu(menu, { menu = false }, containerColor = c.card, shape = RoundedCornerShape(18.dp)) {
                    MenuRow(Icons.Rounded.PushPin, if (note.pinned) "Unpin" else "Pin to top") { change { it.copy(pinned = !note.pinned) }; menu = false }
                    MenuRow(if (note.locked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, if (note.locked) "Remove its own lock" else "Give it its own lock") {
                        if (!note.locked) model.markOpened(id); change { it.copy(locked = !note.locked) }; menu = false
                    }
                    MenuRow(Icons.AutoMirrored.Rounded.DriveFileMove, "Move to folder") { moveDialog = true; menu = false }
                    MenuRow(Icons.AutoMirrored.Rounded.Label, "Tags") { tagDialog = true; menu = false }
                    MenuRow(Icons.Rounded.Alarm, if (note.reminderAt != null) "Change reminder" else "Remind me") { reminderDialog = true; menu = false }
                    MenuRow(Icons.Rounded.Palette, "Note style") { colourDialog = true; menu = false }
                    MenuRow(Icons.Rounded.History, "Version history") { save(); menu = false; go(Route.Versions(id)) }
                    MenuRow(Icons.Rounded.IosShare, "Export or share") { save(); exportSheet = true; menu = false }
                    MenuRow(Icons.Rounded.Bookmarks, "Save as template") {
                        save(); val n = current()
                        model.saveTemplate(uk.jj.enotes.data.Template(name = n.displayTitle, title = n.title, doc = n.doc.let { d -> d.attachmentIds.fold(d) { acc, a -> acc.withoutAttachment(a) } }))
                        templateSaved = true; menu = false
                    }
                    MenuRow(Icons.Rounded.Info, "Note info") { infoDialog = true; menu = false }
                    MenuRow(Icons.Rounded.Delete, "Delete", danger = true) { deleteDialog = true; menu = false }
                }
            }
        }
        // Folder and tags line
        val folder = folders.firstOrNull { it.id == note.folderId }
        val backlinks = remember(notes) { model.backlinks(id) }
        if (folder != null || note.tags.isNotEmpty() || note.locked || note.reminderAt != null || backlinks.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            note.reminderAt?.let {
                val shows = uk.jj.enotes.system.AndroidReminders.canNotify(ctx)
                MetaChip(if (shows) Icons.Rounded.Alarm else Icons.Rounded.NotificationsOff, reminderLabel(it, note.repeat) + if (shows) "" else " · notifications are off", if (shows) c.accent else c.danger) { reminderDialog = true }
            }
            if (backlinks.isNotEmpty()) MetaChip(Icons.Rounded.Link, "Linked from ${backlinks.size}", c.accent) { backlinksDialog = true }
            if (note.locked) MetaChip(Icons.Rounded.Lock, "Own lock", c.accent) {}
            if (folder != null) MetaChip(Icons.Rounded.Folder, folder.name, Color(folder.colour)) { moveDialog = true }
            note.tags.forEach { t -> MetaChip(null, "#$t", c.accent) { tagDialog = true } }
        }
        importing?.let { msg ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(c.accentSoft).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.CircularProgressIndicator(color = c.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(10.dp))
                Text(msg, style = MaterialTheme.typography.bodySmall, color = c.text)
            }
        }
        problem?.let { msg ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(c.danger.copy(alpha = 0.12f)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(msg, style = MaterialTheme.typography.bodySmall, color = c.text, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                IconButton(onClick = { problem = null }) { Icon(Icons.Rounded.Close, "Dismiss", tint = c.muted) }
            }
        }
        // Body
        AndroidView(factory = { editor }, update = { e ->
            e.setTextColor(c.text.toArgb()); e.setHintTextColor(c.faint.toArgb())
            e.highlightColor = c.accent.copy(alpha = 0.3f).toArgb()
            val p = (18 * density).toInt(); e.setPadding(p, (10 * density).toInt(), p, (40 * density).toInt())
            e.invalidate()
        }, modifier = Modifier.fillMaxWidth().weight(1f))

        // Formatting toolbar
        @Suppress("UNUSED_EXPRESSION") tick
        val para = editor.currentParagraph()
        if (!reading) Box(Modifier.fillMaxWidth().height(1.dp).background(c.cardBorder))
        if (!reading) Row(Modifier.fillMaxWidth().background(c.card).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Tool(Icons.AutoMirrored.Rounded.Undo, "Undo", false, enabled = editor.history.canUndo) { editor.undo() }
            Tool(Icons.AutoMirrored.Rounded.Redo, "Redo", false, enabled = editor.history.canRedo) { editor.redo() }
            Sep()
            Tool(Icons.Rounded.CheckBox, "Checklist", para == "chk" || para == "chkd") { editor.toggleParagraph("chk") }
            Tool(Icons.AutoMirrored.Rounded.FormatListBulleted, "Bullets", para == "bul") { editor.toggleParagraph("bul") }
            Tool(Icons.Rounded.FormatListNumbered, "Numbers", para == "num") { editor.toggleParagraph("num") }
            Box {
                Tool(Icons.Rounded.Title, "Heading", para == "h1" || para == "h2" || para == "quote") { pop = "head" }
                DropdownMenu(pop == "head", { pop = null }, containerColor = c.card, shape = RoundedCornerShape(18.dp)) {
                    DropdownMenuItem(text = { Text("Big heading", color = c.text, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge) }, onClick = { editor.toggleParagraph("h1"); pop = null })
                    DropdownMenuItem(text = { Text("Small heading", color = c.text, fontWeight = FontWeight.Bold) }, onClick = { editor.toggleParagraph("h2"); pop = null })
                    DropdownMenuItem(leadingIcon = { Icon(Icons.Rounded.FormatQuote, null, tint = c.accent) }, text = { Text("Quote", color = c.text) }, onClick = { editor.toggleParagraph("quote"); pop = null })
                }
            }
            Sep()
            Tool(Icons.Rounded.FormatBold, "Bold", editor.isActive("b")) { editor.toggleStyle("b") }
            Tool(Icons.Rounded.FormatItalic, "Italic", editor.isActive("i")) { editor.toggleStyle("i") }
            Tool(Icons.Rounded.FormatUnderlined, "Underline", editor.isActive("u")) { editor.toggleStyle("u") }
            Tool(Icons.Rounded.FormatStrikethrough, "Strikethrough", editor.isActive("s")) { editor.toggleStyle("s") }
            Box {
                Tool(Icons.Rounded.BorderColor, "Highlight", editor.isActive("hi")) { pop = "hi" }
                SwatchMenu(pop == "hi", { pop = null }, HIGHLIGHTS, listOf("Yellow", "Green", "Blue", "Pink", "Orange")) { editor.setValueStyle("hi", it); pop = null }
            }
            Box {
                Tool(Icons.Rounded.FormatColorText, "Text colour", editor.isActive("fg")) { pop = "fg" }
                SwatchMenu(pop == "fg", { pop = null }, TEXT_COLOURS, listOf("Red", "Orange", "Green", "Blue", "Violet", "Grey")) { editor.setValueStyle("fg", it); pop = null }
            }
            Box {
                Tool(Icons.Rounded.FormatSize, "Text size", editor.isActive("sz")) { pop = "sz" }
                DropdownMenu(pop == "sz", { pop = null }, containerColor = c.card, shape = RoundedCornerShape(18.dp)) {
                    SIZES.forEach { (pct, label) ->
                        DropdownMenuItem(text = { Text(label, color = c.text, fontSize = MaterialTheme.typography.bodyLarge.fontSize * ((if (pct == 0) 100 else pct) / 100f)) },
                            onClick = { editor.setValueStyle("sz", pct); pop = null })
                    }
                }
            }
            Tool(Icons.Rounded.Link, "Link to a note", false) { editor.setSelection(editor.selectionEnd); linkFrom = editor.selectionEnd }
            Tool(Icons.Rounded.FormatClear, "Clear formatting", false) { editor.clearFormatting() }
        }
    }

    if (recording) RecorderSheet(id, onDismiss = { recording = false }) { att -> recording = false; addPlaced(att) }
    audio?.let { a ->
        val saveCopy = SaveCopyLauncher(a) {}
        AudioPlayerSheet(a, onDismiss = { audio = null }, onDelete = { editor.removeAttachment(a.id); audio = null }, onSave = { saveCopy() })
    }
    fileSheet?.let { a -> FileSheet(id, a, nav, onDismiss = { fileSheet = null }, onRemove = { editor.removeAttachment(a.id); fileSheet = null }) }
    if (reminderDialog) ReminderDialog(note, { reminderDialog = false }) { at, rep -> change { it.copy(reminderAt = at, repeat = if (at == null) 0 else rep) }; reminderDialog = false }
    if (exportSheet) ExportSheet(current(), { exportSheet = false })
    linkFrom?.let { from ->
        LinkPicker(id, { linkFrom = null }) { target ->
            val typed = from + 2 <= editor.text.length && editor.text.substring(from, minOf(from + 2, editor.text.length)) == "[["
            if (typed) editor.setSelection(from + 2)
            editor.insertLink(from, target.displayTitle, target.id)
            linkFrom = null
        }
    }
    if (backlinksDialog) Dialog1("Linked from", { backlinksDialog = false }, dismissText = "Close") {
        model.backlinks(id).forEach { b -> Text(b.shownTitle(model.needsExtraUnlock(b) != null, settings.lockedTitles), color = c.accent, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { backlinksDialog = false; save(); onOpenNote(b) }.padding(12.dp)) }
    }
    if (templateSaved) Dialog1("Saved as a template", { templateSaved = false }, dismissText = "OK") {
        Text("Find it under Templates when you start a new note (hold the pencil button). Photos and files are not copied into templates.", color = c.muted)
    }
    if (moveDialog) FolderPicker("Move to", note.folderId, { moveDialog = false }) { fid -> change { it.copy(folderId = fid) }; moveDialog = false }
    if (tagDialog) TagDialog(note.tags, { tagDialog = false }) { added, removed -> change { it.copy(tags = (it.tags - removed.toSet() + added).distinct()) }; tagDialog = false }
    if (colourDialog) Dialog1("Note style", { colourDialog = false }, dismissText = "Done") {
        Text("Lettering", color = c.muted, style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FONT_NAMES.forEachIndexed { i, f ->
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(if (note.font == i) c.accentSoft else c.bg)
                    .border(1.dp, if (note.font == i) c.accent else c.cardBorder, RoundedCornerShape(12.dp))
                    .clickable { change { it.copy(font = i) } }.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(f, color = c.text, fontFamily = when (i) { 1 -> androidx.compose.ui.text.font.FontFamily.Serif; 2 -> androidx.compose.ui.text.font.FontFamily.Monospace; 3 -> androidx.compose.ui.text.font.FontFamily.Cursive; else -> androidx.compose.ui.text.font.FontFamily.SansSerif })
                }
            }
        }
        Text("Colour", color = c.muted, style = MaterialTheme.typography.labelMedium)
        Swatches(NOTE_COLOURS, uk.jj.enotes.data.NOTE_COLOUR_NAMES, note.colour) { col -> change { it.copy(colour = col) } }
    }
    if (infoDialog) {
        val doc = editor.toDoc()
        val words = doc.text.split(Regex("\\s+")).count { it.isNotBlank() }
        Dialog1("Note info", { infoDialog = false }, dismissText = "Close") {
            InfoLine("Created", fullDate(note.created))
            InfoLine("Last edited", fullDate(note.modified))
            InfoLine("Words", "$words")
            InfoLine("Characters", "${doc.text.length}")
            if (doc.checklistTotal > 0) InfoLine("Checklist", "${doc.checklistDone} of ${doc.checklistTotal} done")
            InfoLine("Stored as", "One AES-256-GCM encrypted file, tied to this note")
        }
    }
    if (deleteDialog) Dialog1("Move to recycle bin?", { deleteDialog = false }, "Move", {
        save(); model.moveToBin(listOf(id)); known[0] = model.note(id) ?: known[0]; deleteDialog = false; nav.pop()
    }, danger = true) { Text("You can restore it from the recycle bin for 30 days.", color = c.muted) }
}

@Composable
private fun InfoLine(k: String, v: String) {
    val c = LocalEN.current
    Row { Text(k, color = c.muted, modifier = Modifier.width(110.dp)); Text(v, color = c.text) }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = LocalEN.current
    DropdownMenuItem(leadingIcon = { Icon(icon, null, tint = if (danger) c.danger else c.muted) }, text = { Text(label, color = if (danger) c.danger else c.text) }, onClick = onClick)
}

@Composable
private fun MetaChip(icon: ImageVector?, label: String, tint: Color, onClick: () -> Unit) {
    val c = LocalEN.current
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(c.card).border(1.dp, c.cardBorder, RoundedCornerShape(10.dp)).clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = tint, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(5.dp)) }
        Text(label, style = MaterialTheme.typography.bodySmall, color = if (icon == null) tint else c.text)
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, active: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalEN.current
    Box(Modifier.padding(horizontal = 2.dp).size(44.dp).clip(RoundedCornerShape(13.dp)).background(if (active) c.accentSoft else Color.Transparent)
        .clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = when { !enabled -> c.faint; active -> c.accent; else -> c.text }, modifier = Modifier.size(23.dp))
    }
}

@Composable
private fun Sep() {
    Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(24.dp).background(LocalEN.current.cardBorder))
}

@Composable
private fun SwatchMenu(open: Boolean, onDismiss: () -> Unit, colours: List<Int>, names: List<String>, onPick: (Int) -> Unit) {
    val c = LocalEN.current
    DropdownMenu(open, onDismiss, containerColor = c.card, shape = RoundedCornerShape(18.dp)) {
        Swatches(colours, names, null, Modifier.padding(horizontal = 8.dp).width(224.dp)) { onPick(it) }
        DropdownMenuItem(leadingIcon = { Icon(Icons.Rounded.FormatClear, null, tint = c.muted) }, text = { Text("None", color = c.text) }, onClick = { onPick(0) })
    }
}

/**
 * What to keep when a note was added to from elsewhere while it was being typed in. [mine] is what is on screen, [stored]
 * is the note as it now is, [base] is where both started. Text added at the end of the stored note goes at the end of
 * mine, and any new attachment is kept.
 */
fun joinDocs(mine: uk.jj.enotes.data.RichDoc, stored: Note, base: Note): uk.jj.enotes.data.RichDoc {
    var out = mine
    val from = base.doc.text.length
    if (stored.doc.text.length > from && stored.doc.text.startsWith(base.doc.text)) {
        val gap = if (out.text.isEmpty() || out.text.endsWith("\n") || stored.doc.text[from] == '\n') "" else "\n"
        val shift = out.text.length + gap.length - from
        out = uk.jj.enotes.data.RichDoc(out.text + gap + stored.doc.text.substring(from),
            out.spans + stored.doc.spans.filter { it.s >= from && it.e > it.s }.map { it.copy(s = it.s + shift, e = it.e + shift) })
    }
    val had = base.doc.attachmentIds.toSet()
    stored.doc.attachmentIds.filter { it !in had && it !in out.attachmentIds }.forEach { a ->
        stored.attachments.firstOrNull { it.id == a }?.let { out = out.withAttachment(out.text.length, it).first }
    }
    return out
}
