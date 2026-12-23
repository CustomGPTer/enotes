// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewHeadline
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import uk.jj.enotes.data.Folder
import uk.jj.enotes.data.HomeView
import uk.jj.enotes.data.Note
import uk.jj.enotes.data.Scope
import uk.jj.enotes.data.SortBy

private sealed interface Cell {
    data class Header(val title: String, val count: Int) : Cell
    data class Group(val name: String) : Cell
    data class Item(val note: Note) : Cell
    data object Empty : Cell
}

/**
 * The home list, in order, with its headings. Sorted by title, notes go under their first letter (accents ignored), with
 * everything that doesn't start with a letter together at the top and locked notes together at the end.
 */
private fun homeCells(title: String, notes: List<Note>, sortBy: SortBy, hidden: (Note) -> Boolean, now: Long = System.currentTimeMillis()): List<Cell> {
    val groups = homeGroups(notes, sortBy, hidden, now)
    val out = mutableListOf<Cell>(Cell.Header(title, notes.size))
    groups.forEach { (name, list) -> out += Cell.Group(name); list.forEach { out += Cell.Item(it) } }
    if (notes.isEmpty()) out += Cell.Empty
    return out
}

/** Heading and notes, in order. No heading ever appears twice. */
fun homeGroups(notes: List<Note>, sortBy: SortBy, hidden: (Note) -> Boolean, now: Long = System.currentTimeMillis()): List<Pair<String, List<Note>>> {
    fun letter(n: Note): String {
        if (hidden(n)) return "Locked"
        val first = java.text.Normalizer.normalize(n.displayTitle, java.text.Normalizer.Form.NFD).firstOrNull() ?: return "#"
        return if (first.isLetter()) first.uppercase().take(1) else "#"
    }
    val sorted = when (sortBy) {
        SortBy.Modified -> notes.sortedByDescending { it.modified }
        SortBy.Created -> notes.sortedByDescending { it.created }
        SortBy.Title -> notes.sortedWith(compareBy<Note>({ if (hidden(it)) 2 else if (letter(it) == "#") 0 else 1 }, { letter(it) }, { if (hidden(it)) "" else it.displayTitle.lowercase() }).thenByDescending { it.modified })
    }
    val groups = LinkedHashMap<String, MutableList<Note>>()
    sorted.forEach { n ->
        val g = if (n.pinned) "Pinned" else when (sortBy) {
            SortBy.Title -> letter(n)
            SortBy.Created -> timelineGroup(n.created, now)
            SortBy.Modified -> timelineGroup(n.modified, now)
        }
        groups.getOrPut(g) { mutableListOf() } += n
    }
    return (groups.entries.filter { it.key == "Pinned" } + groups.entries.filter { it.key != "Pinned" }).map { it.key to it.value }
}

fun scopeTitle(scope: Scope, folders: List<Folder>): String = when (scope) {
    Scope.All -> "All notes"
    Scope.Favourites -> "Favourites"
    Scope.Unfiled -> "Not in a folder"
    is Scope.InFolder -> folders.firstOrNull { it.id == scope.folderId }?.name ?: "Folder"
    is Scope.WithTag -> "#${scope.tag}"
    is Scope.Smart -> scope.kind.label
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(nav: Nav, scope: Scope, onScope: (Scope) -> Unit, onOpen: (Note) -> Unit, onNew: (uk.jj.enotes.data.Template?) -> Unit) {
    val model = LocalModel.current
    val c = LocalEN.current
    val notes by model.notes.collectAsState()
    val folders by model.folders.collectAsState()
    val settings by model.settings.flow.collectAsState()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val cs = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var moveDialog by remember { mutableStateOf(false) }
    var tagDialog by remember { mutableStateOf(false) }
    var viewMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var templates by remember { mutableStateOf(false) }

    // An action on notes that are still locked: ask first, then do it.
    var locked by remember { mutableStateOf<Pair<Set<String>, () -> Unit>?>(null) }
    fun unlocked(ids: Set<String>, then: () -> Unit) { val l = model.locksOn(ids); if (l.isEmpty()) then() else locked = l to then }
    val opened by model.openedLocked.collectAsState()

    val visible = remember(notes, scope, folders, opened) {
        notes.filter { !it.isDeleted }.filter { n ->
            when (scope) {
                Scope.All -> true
                Scope.Favourites -> n.favourite
                Scope.Unfiled -> n.folderId == null
                is Scope.InFolder -> n.folderId in model.folderAndChildren(scope.folderId)
                // A locked note is not listed under its tags, because that would give the tag away.
                is Scope.WithTag -> scope.tag in n.tags && model.needsExtraUnlock(n) == null
                is Scope.Smart -> scope.kind.matches(n)
            }
        }
    }
    val cells = remember(visible, scope, folders, settings.sortBy, opened) {
        homeCells(scopeTitle(scope, folders), visible, settings.sortBy, { model.needsExtraUnlock(it) != null })
    }

    val cols = when (settings.homeView) { HomeView.Grid -> 3; else -> 1 }
    val grid = rememberLazyGridState()
    val scrolled by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 340 } }
    val selecting = selected.isNotEmpty()
    BackHandler(enabled = selecting) { selected = emptySet() }
    BackHandler(enabled = drawer.isOpen) { cs.launch { drawer.close() } }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            DrawerBody(scope, notes, folders,
                onPick = { cs.launch { drawer.close() }; onScope(it) },
                onBin = { cs.launch { drawer.close() }; nav.push(Route.Bin) },
                onFolders = { cs.launch { drawer.close() }; nav.push(Route.Folders) },
                onSettings = { cs.launch { drawer.close() }; nav.push(Route.Settings) },
                onSecurity = { cs.launch { drawer.close() }; nav.push(Route.Security) },
                onHelp = { cs.launch { drawer.close() }; nav.push(Route.Help) },
                onLock = { model.lock() })
        },
    ) {
        Box(Modifier.fillMaxSize().background(c.bg)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                state = grid,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(if (settings.homeView == HomeView.Grid) 4.dp else 8.dp),
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
            ) {
                items(cells, key = { when (it) { is Cell.Header -> "h"; is Cell.Group -> "g:" + it.name; is Cell.Item -> it.note.id; Cell.Empty -> "e" } },
                    span = { if (it is Cell.Item) androidx.compose.foundation.lazy.grid.GridItemSpan(1) else GridItemSpan(maxLineSpan) }) { cell ->
                    when (cell) {
                        is Cell.Header -> Column {
                            Column(Modifier.fillMaxWidth().height(230.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Text(cell.title, style = MaterialTheme.typography.displaySmall, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp))
                                Text("${cell.count} note${if (cell.count == 1) "" else "s"}", style = MaterialTheme.typography.bodyLarge, color = c.muted, modifier = Modifier.padding(top = 6.dp))
                            }
                            ToolRow(selecting, selected.size,
                                onMenu = { cs.launch { drawer.open() } }, onSearch = { nav.push(Route.Search) }, onView = { viewMenu = true },
                                viewMenu = viewMenu, onViewDismiss = { viewMenu = false },
                                onCancelSelect = { selected = emptySet() }, onSelectAll = { selected = visible.map { it.id }.toSet() })
                            if (!selecting) { NotebookNotices(); TriesBanner(onSee = { nav.push(Route.WrongTries) }) }
                        }
                        is Cell.Group -> Text(cell.name, style = MaterialTheme.typography.titleMedium, color = c.text,
                            modifier = Modifier.padding(start = 8.dp, top = 22.dp, bottom = 8.dp))
                        is Cell.Item -> {
                            val n = cell.note
                            val hidden = model.needsExtraUnlock(n) != null
                            val folder = folders.firstOrNull { it.id == n.folderId }
                            val isSel = n.id in selected
                            val click = { if (selecting) selected = if (isSel) selected - n.id else selected + n.id else onOpen(n) }
                            val long = { selected = if (isSel) selected - n.id else selected + n.id }
                            Box(Modifier.animateItem()) {
                                when (settings.homeView) {
                                    HomeView.Grid -> GridCard(n, hidden, isSel, selecting, settings.previewLines, click, long)
                                    HomeView.List -> ListCard(n, hidden, folder, isSel, selecting, click, long)
                                    HomeView.Compact -> CompactRow(n, hidden, isSel, selecting, click, long)
                                }
                            }
                        }
                        Cell.Empty -> EmptyState(scope)
                    }
                }
            }

            // Small bar that appears once the big title has scrolled away.
            AnimatedVisibility(scrolled, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                Column(Modifier.fillMaxWidth().background(c.bg).statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (selecting) "${selected.size} selected" else scopeTitle(scope, folders), style = MaterialTheme.typography.titleLarge, color = c.text,
                            modifier = Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!selecting) {
                            IconButton(onClick = { nav.push(Route.Search) }) { Icon(Icons.Rounded.Search, "Search", tint = c.text) }
                            IconButton(onClick = { cs.launch { drawer.open() } }) { Icon(Icons.Rounded.Menu, "Menu", tint = c.text) }
                        } else IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Rounded.Close, "Cancel", tint = c.text) }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.cardBorder))
                }
            }

            // New note button, or the selection action bar.
            AnimatedVisibility(!selecting, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut(),
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(22.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(46.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(c.card).clickable { templates = true },
                        contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Dashboard, "New from a template", tint = c.accent, modifier = Modifier.size(22.dp)) }
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.size(64.dp).shadow(10.dp, CircleShape, spotColor = c.accent).clip(CircleShape).background(c.accentFill)
                        .combinedClickable(onClick = { onNew(null) }, onLongClick = { templates = true }),
                        contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Edit, "New note", tint = c.onAccent, modifier = Modifier.size(28.dp)) }
                }
            }
            AnimatedVisibility(selecting, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                val sel = notes.filter { it.id in selected }
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(14.dp).shadow(12.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp)).background(c.card).padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly) {
                    val allPinned = sel.all { it.pinned }; val allFav = sel.all { it.favourite }
                    BarAction(Icons.Rounded.PushPin, if (allPinned) "Unpin" else "Pin") { sel.forEach { n -> model.upsert(n.copy(pinned = !allPinned)) }; selected = emptySet() }
                    BarAction(if (allFav) Icons.Rounded.StarBorder else Icons.Rounded.Star, if (allFav) "Unstar" else "Favourite") { sel.forEach { n -> model.upsert(n.copy(favourite = !allFav)) }; selected = emptySet() }
                    BarAction(Icons.AutoMirrored.Rounded.DriveFileMove, "Move") { unlocked(selected) { moveDialog = true } }
                    BarAction(Icons.AutoMirrored.Rounded.Label, "Tags") { unlocked(selected) { tagDialog = true } }
                    BarAction(Icons.Rounded.Delete, "Delete", danger = true) { confirmDelete = true }
                }
            }
        }
    }

    if (templates) TemplatePicker({ templates = false }) { t -> templates = false; onNew(t) }
    if (moveDialog) FolderPicker("Move ${selected.size} note${if (selected.size == 1) "" else "s"} to", null, onDismiss = { moveDialog = false }) { fid ->
        val ids = selected
        moveDialog = false
        unlocked(ids) { model.moveNotes(ids, fid); selected = emptySet() }
    }
    if (tagDialog) {
        val chosen = notes.filter { it.id in selected }
        val all = chosen.flatMap { it.tags }.distinct()
        val every = all.filter { t -> chosen.all { t in it.tags } }
        TagDialog(initial = every, onDismiss = { tagDialog = false }, some = all - every.toSet()) { added, removed ->
            model.changeTags(selected, added, removed)
            tagDialog = false; selected = emptySet()
        }
    }
    locked?.let { (locks, then) -> UnlockFirst(locks, { locked = null }) { locked = null; then() } }
    if (confirmDelete) Dialog1("Move to recycle bin?", { confirmDelete = false }, "Move", {
        model.moveToBin(selected); selected = emptySet(); confirmDelete = false
    }, danger = true) { Text("${selected.size} note${if (selected.size == 1) "" else "s"} will be kept in the recycle bin for 30 days, then deleted for good.", color = c.muted) }
}

@Composable
private fun ToolRow(selecting: Boolean, count: Int, onMenu: () -> Unit, onSearch: () -> Unit, onView: () -> Unit, viewMenu: Boolean, onViewDismiss: () -> Unit,
                    onCancelSelect: () -> Unit, onSelectAll: () -> Unit) {
    val c = LocalEN.current
    val model = LocalModel.current
    val settings by model.settings.flow.collectAsState()
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selecting) {
            IconButton(onClick = onCancelSelect) { Icon(Icons.Rounded.Close, "Cancel", tint = c.text) }
            Text("$count selected", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
            IconButton(onClick = onSelectAll) { Icon(Icons.Rounded.SelectAll, "Select all", tint = c.text) }
            return
        }
        IconButton(onClick = onMenu) { Icon(Icons.Rounded.Menu, "Folders and menu", tint = c.text) }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, "Search", tint = c.text) }
        Box {
            IconButton(onClick = onView) {
                Icon(when (settings.homeView) { HomeView.Grid -> Icons.Rounded.GridView; HomeView.List -> Icons.Rounded.ViewAgenda; HomeView.Compact -> Icons.Rounded.ViewHeadline }, "View", tint = c.text)
            }
            DropdownMenu(expanded = viewMenu, onDismissRequest = onViewDismiss, containerColor = c.card, shape = RoundedCornerShape(18.dp)) {
                Text("VIEW", style = MaterialTheme.typography.labelMedium, color = c.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                HomeView.entries.forEach { v ->
                    DropdownMenuItem(text = { Text(v.label, color = c.text) }, onClick = { model.settings.update { it.copy(homeView = v) }; onViewDismiss() },
                        trailingIcon = { if (settings.homeView == v) Icon(Icons.Rounded.CheckCircle, null, tint = c.accent) })
                }
                Text("SORT BY", style = MaterialTheme.typography.labelMedium, color = c.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                SortBy.entries.forEach { s ->
                    DropdownMenuItem(text = { Text(s.label, color = c.text) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, null, tint = c.muted) },
                        onClick = { model.settings.update { it.copy(sortBy = s) }; onViewDismiss() },
                        trailingIcon = { if (settings.sortBy == s) Icon(Icons.Rounded.CheckCircle, null, tint = c.accent) })
                }
            }
        }
    }
}

@Composable
private fun BarAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = LocalEN.current
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, tint = if (danger) c.danger else c.text)
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (danger) c.danger else c.muted, modifier = Modifier.padding(top = 2.dp))
    }
}

fun cardTint(n: Note, base: Color, dark: Boolean): Color =
    if (n.colour == 0) base else Color(n.colour).copy(alpha = if (dark) 0.28f else 0.55f).compositeOver(base)

private val ATT_LABELS = uk.jj.enotes.data.AttKind.entries.map { "[${it.label}]" }.toSet()

@Composable
fun NotePreview(n: Note, lines: Int, sizeSp: Int = 11, skipLabels: Boolean = false) {
    val c = LocalEN.current
    val doc = n.doc
    val text = buildAnnotatedString {
        val plain = doc.plainWithMarkers()
        // The picture itself is already on the card, so its "[Photo]" line would only take up room.
        plain.lineSequence().filterNot { skipLabels && it in ATT_LABELS }.take(lines + 2).forEachIndexed { i, line ->
            if (i > 0) append('\n')
            when {
                line.startsWith("☑ ") -> withStyle(SpanStyle(color = c.muted, textDecoration = TextDecoration.LineThrough)) { append(line) }
                line.startsWith("☐ ") || line.startsWith("• ") -> { withStyle(SpanStyle(color = c.accent)) { append(line.take(2)) }; append(line.drop(2)) }
                else -> append(line)
            }
        }
    }
    Text(text, style = MaterialTheme.typography.bodySmall.copy(fontSize = sizeSp.sp, lineHeight = (sizeSp + 5).sp), color = c.text.copy(alpha = 0.82f),
        maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridCard(n: Note, hidden: Boolean, isSel: Boolean, selecting: Boolean, lines: Int, onClick: () -> Unit, onLong: () -> Unit) {
    val c = LocalEN.current
    val name = n.shownTitle(hidden, LocalModel.current.settings.value.lockedTitles)
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = onClick, onLongClick = onLong),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.86f)
                .shadow(if (c.dark) 0.dp else 3.dp, RoundedCornerShape(20.dp), ambientColor = Color.Black.copy(alpha = 0.06f), spotColor = Color.Black.copy(alpha = 0.08f))
                .clip(RoundedCornerShape(20.dp)).background(cardTint(n, c.card, c.dark))
                .border(if (isSel) 2.dp else 1.dp, if (isSel) c.accent else c.cardBorder, RoundedCornerShape(20.dp))
                .padding(12.dp),
        ) {
            if (hidden) Icon(Icons.Rounded.Lock, "Locked", tint = c.faint, modifier = Modifier.align(Alignment.Center).size(28.dp))
            else Column(Modifier.fillMaxSize()) {
                val total = n.doc.checklistTotal
                val visual = n.placedAttachments.firstOrNull { it.type == uk.jj.enotes.data.AttKind.Image || it.type == uk.jj.enotes.data.AttKind.Drawing || it.type == uk.jj.enotes.data.AttKind.Pdf }
                val textOnly = n.doc.text.replace(uk.jj.enotes.data.ATT_CHAR.toString(), "").isBlank()
                if (visual != null) {
                    val model = LocalModel.current
                    val thumb by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(uk.jj.enotes.media.Thumbs.cache.get("${visual.id}:360"), visual.id) { value = loadThumb(model, visual, 360) }
                    Box(Modifier.fillMaxWidth().weight(if (textOnly) 1f else 0.62f).clip(RoundedCornerShape(12.dp)).background(c.bg)) {
                        thumb?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                    if (!textOnly) Spacer(Modifier.height(6.dp))
                }
                if (visual == null || !textOnly) Box(Modifier.weight(if (visual != null) 0.38f else 1f).fillMaxWidth().padding(end = if (n.pinned || n.favourite || n.reminderAt != null) 14.dp else 0.dp)) {
                    NotePreview(n, if (visual != null) 2 else if (total > 0) lines - 1 else lines, skipLabels = visual != null)
                }
                if (total > 0) ChecklistChip(n.doc.checklistDone, total)
            }
            Row(Modifier.align(Alignment.TopEnd)) {
                if (n.reminderAt != null) Icon(Icons.Rounded.Alarm, "Reminder", tint = c.accent, modifier = Modifier.size(14.dp))
                if (n.pinned) Icon(Icons.Rounded.PushPin, "Pinned", tint = c.accent, modifier = Modifier.size(14.dp))
                if (n.favourite) Icon(Icons.Rounded.Star, "Favourite", tint = Color(0xFFF5B400), modifier = Modifier.size(14.dp))
            }
            if (selecting) Icon(if (isSel) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                tint = if (isSel) c.accent else c.faint, modifier = Modifier.align(Alignment.BottomEnd).size(22.dp))
        }
        Text(name, style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp))
        Text(shortDate(n.modified), style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun ChecklistChip(done: Int, total: Int) {
    val c = LocalEN.current
    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(c.accentSoft).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.CheckBox, null, tint = c.accent, modifier = Modifier.size(12.dp))
        Text(" $done/$total", style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp), color = c.accent)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListCard(n: Note, hidden: Boolean, folder: Folder?, isSel: Boolean, selecting: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val c = LocalEN.current
    val name = n.shownTitle(hidden, LocalModel.current.settings.value.lockedTitles)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cardTint(n, c.card, c.dark))
            .border(if (isSel) 2.dp else 1.dp, if (isSel) c.accent else c.cardBorder, RoundedCornerShape(20.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLong).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) {
            Icon(if (isSel) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (isSel) c.accent else c.faint)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                if (n.pinned) Icon(Icons.Rounded.PushPin, null, tint = c.accent, modifier = Modifier.padding(start = 6.dp).size(14.dp))
                if (n.favourite) Icon(Icons.Rounded.Star, null, tint = Color(0xFFF5B400), modifier = Modifier.padding(start = 4.dp).size(14.dp))
            }
            if (hidden) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, tint = c.faint, modifier = Modifier.size(14.dp)); Text(" Locked", color = c.faint, style = MaterialTheme.typography.bodySmall)
            } else Box(Modifier.padding(top = 4.dp)) { NotePreview(n, 2, 13) }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(shortDate(n.modified), style = MaterialTheme.typography.bodySmall, color = c.muted)
                if (folder != null) {
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.Rounded.Folder, null, tint = Color(folder.colour), modifier = Modifier.size(13.dp))
                    Text(" ${folder.name}", style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1)
                }
                if (!hidden) n.tags.take(2).forEach { Text("  #$it", style = MaterialTheme.typography.bodySmall, color = c.accent, maxLines = 1) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactRow(n: Note, hidden: Boolean, isSel: Boolean, selecting: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val c = LocalEN.current
    val name = n.shownTitle(hidden, LocalModel.current.settings.value.lockedTitles)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (isSel) c.accentSoft else Color.Transparent)
        .combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (n.colour == 0) c.accent else Color(n.colour)))
        Spacer(Modifier.width(12.dp))
        if (hidden) Icon(Icons.Rounded.Lock, null, tint = c.faint, modifier = Modifier.padding(end = 6.dp).size(14.dp))
        Text(name, style = MaterialTheme.typography.bodyLarge, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (n.pinned) Icon(Icons.Rounded.PushPin, null, tint = c.accent, modifier = Modifier.size(14.dp))
        Text(shortDate(n.modified), style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun EmptyState(scope: Scope) {
    val c = LocalEN.current
    Column(Modifier.fillMaxWidth().padding(top = 50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.Notes, null, tint = c.accent, modifier = Modifier.size(46.dp))
        }
        Text(when (scope) { Scope.Favourites -> "No favourites yet"; is Scope.WithTag -> "Nothing tagged yet"; else -> "No notes yet" },
            style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.padding(top = 18.dp))
        Text(if (scope == Scope.Favourites) "Tap the star in a note to add it here." else "Tap the pencil to write one. It's encrypted the moment it's saved.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 30.dp, end = 30.dp))
    }
}

@Composable
private fun DrawerBody(scope: Scope, notes: List<Note>, folders: List<Folder>, onPick: (Scope) -> Unit, onBin: () -> Unit, onFolders: () -> Unit,
                       onSettings: () -> Unit, onSecurity: () -> Unit, onHelp: () -> Unit, onLock: () -> Unit) {
    val c = LocalEN.current
    val model = LocalModel.current
    val live = notes.filter { !it.isDeleted }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    ModalDrawerSheet(drawerContainerColor = c.bg, drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp), modifier = Modifier.width(318.dp)) {
        Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppMark(38.dp)
                Text("ENotes", style = MaterialTheme.typography.titleLarge, color = c.text, modifier = Modifier.padding(start = 12.dp).weight(1f))
                IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings", tint = c.text) }
            }
            DrawerItem(Icons.AutoMirrored.Rounded.Notes, "All notes", live.size, scope == Scope.All) { onPick(Scope.All) }
            DrawerItem(Icons.Rounded.Star, "Favourites", live.count { it.favourite }, scope == Scope.Favourites) { onPick(Scope.Favourites) }
            DrawerItem(Icons.Rounded.FolderOff, "Not in a folder", live.count { it.folderId == null }, scope == Scope.Unfiled) { onPick(Scope.Unfiled) }
            DrawerItem(Icons.Rounded.Delete, "Recycle bin", notes.count { it.isDeleted }, false, onBin)
            DashedLine()
            Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("FOLDERS", style = MaterialTheme.typography.labelMedium, color = c.muted, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = onFolders) { Icon(Icons.Rounded.CreateNewFolder, "Manage folders", tint = c.muted, modifier = Modifier.size(20.dp)) }
            }
            val rows = mutableListOf<Pair<Folder, Int>>()
            fun walk(parent: String?, depth: Int) {
                folders.filter { it.parentId == parent }.sortedBy { it.name.lowercase() }.forEach { f ->
                    rows += f to depth
                    if (f.id in expanded) walk(f.id, depth + 1)
                }
            }
            walk(null, 0)
            if (folders.isEmpty()) Text("No folders yet. Tap the folder button to make one.", style = MaterialTheme.typography.bodySmall, color = c.faint,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            rows.forEach { (f, depth) ->
                val hasKids = folders.any { it.parentId == f.id }
                val count = live.count { it.folderId in model.folderAndChildren(f.id) }
                Row(Modifier.fillMaxWidth().padding(start = (depth * 18).dp).clip(RoundedCornerShape(16.dp))
                    .background(if ((scope as? Scope.InFolder)?.folderId == f.id) c.accentSoft else Color.Transparent)
                    .clickable { onPick(Scope.InFolder(f.id)) }.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, null, tint = Color(f.colour), modifier = Modifier.size(22.dp))
                    Text(f.name, style = MaterialTheme.typography.bodyLarge, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 14.dp).weight(1f))
                    if (f.locked) Icon(Icons.Rounded.Lock, "Locked", tint = c.faint, modifier = Modifier.size(14.dp))
                    Text("$count", style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(horizontal = 8.dp))
                    if (hasKids) Icon(if (f.id in expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, "Show subfolders", tint = c.muted,
                        modifier = Modifier.clip(CircleShape).clickable { expanded = if (f.id in expanded) expanded - f.id else expanded + f.id }.padding(4.dp))
                    else Spacer(Modifier.width(32.dp))
                }
            }
            DashedLine()
            Text("SMART FOLDERS", style = MaterialTheme.typography.labelMedium, color = c.muted, letterSpacing = 1.sp, modifier = Modifier.padding(start = 14.dp, bottom = 6.dp))
            uk.jj.enotes.data.SmartKind.entries.forEach { k ->
                val n = live.count { k.matches(it) }
                if (n > 0 || k == uk.jj.enotes.data.SmartKind.Todo) DrawerItem(smartIcon(k), k.label, n, (scope as? Scope.Smart)?.kind == k) { onPick(Scope.Smart(k)) }
            }
            val tags = model.allTags
            if (tags.isNotEmpty()) {
                DashedLine()
                Text("TAGS", style = MaterialTheme.typography.labelMedium, color = c.muted, letterSpacing = 1.sp, modifier = Modifier.padding(start = 14.dp, bottom = 6.dp))
                tags.forEach { t ->
                    DrawerItem(Icons.AutoMirrored.Rounded.Label, "#$t", live.count { t in it.tags && model.needsExtraUnlock(it) == null }, (scope as? Scope.WithTag)?.tag == t) { onPick(Scope.WithTag(t)) }
                }
            }
            DashedLine()
            DrawerItem(Icons.Rounded.Shield, "Security check", null, false, onSecurity)
            DrawerItem(Icons.AutoMirrored.Rounded.HelpOutline, "Help", null, false, onHelp)
            DrawerItem(Icons.Rounded.Lock, "Lock now", null, false, onLock)
        }
    }
}

@Composable
private fun DrawerItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, count: Int?, active: Boolean, onClick: () -> Unit) {
    val c = LocalEN.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (active) c.accentSoft else Color.Transparent).clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (active) c.accent else c.text, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = c.text, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(start = 14.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text("$count", style = MaterialTheme.typography.bodySmall, color = c.muted)
    }
}

private fun smartIcon(k: uk.jj.enotes.data.SmartKind) = when (k) {
    uk.jj.enotes.data.SmartKind.Todo -> Icons.Rounded.Checklist
    uk.jj.enotes.data.SmartKind.Pictures -> Icons.Rounded.Image
    uk.jj.enotes.data.SmartKind.Recordings -> Icons.Rounded.Mic
    uk.jj.enotes.data.SmartKind.Files -> Icons.Rounded.AttachFile
    uk.jj.enotes.data.SmartKind.Reminders -> Icons.Rounded.Alarm
    uk.jj.enotes.data.SmartKind.Week -> Icons.Rounded.Update
    uk.jj.enotes.data.SmartKind.Linked -> Icons.Rounded.Link
    uk.jj.enotes.data.SmartKind.OwnLock -> Icons.Rounded.Lock
}

@Composable
private fun DashedLine() {
    val c = LocalEN.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
        repeat(40) { Box(Modifier.weight(1f).height(1.5.dp).padding(end = 3.dp).background(c.cardBorder)) }
    }
}
