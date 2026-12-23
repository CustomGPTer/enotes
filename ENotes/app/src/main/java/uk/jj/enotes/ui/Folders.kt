// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.jj.enotes.data.FOLDER_COLOURS
import uk.jj.enotes.data.Folder

/** Folders as an indented list: (folder, depth). */
fun folderRows(folders: List<Folder>, exclude: Set<String> = emptySet()): List<Pair<Folder, Int>> {
    val out = mutableListOf<Pair<Folder, Int>>()
    fun walk(parent: String?, d: Int) {
        folders.filter { it.parentId == parent && it.id !in exclude }.sortedBy { it.name.lowercase() }.forEach { out += it to d; walk(it.id, d + 1) }
    }
    walk(null, 0)
    return out
}

@Composable
fun FolderPicker(title: String, current: String?, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val model = LocalModel.current
    val c = LocalEN.current
    val folders by model.folders.collectAsState()
    var newName by remember { mutableStateOf<String?>(null) }
    Dialog1(title, onDismiss) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            PickRow(Icons.Rounded.FolderOff, c.muted, "Not in a folder", 0, current == null) { onPick(null) }
            folderRows(folders).forEach { (f, d) -> PickRow(Icons.Rounded.Folder, Color(f.colour), f.name, d, current == f.id) { onPick(f.id) } }
            if (newName == null) PickRow(Icons.Rounded.CreateNewFolder, c.accent, "New folder", 0, false) { newName = "" }
            else Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).background(c.bg).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PrivateField(newName!!, { newName = it }, "Folder name", Modifier.weight(1f), autoFocus = true)
                IconButton(onClick = { val n = newName!!.trim(); if (n.isNotEmpty()) onPick(model.addFolder(n, null, FOLDER_COLOURS[folders.size % FOLDER_COLOURS.size]).id) }) {
                    Icon(Icons.Rounded.Check, "Create", tint = c.accent)
                }
            }
        }
    }
}

@Composable
private fun PickRow(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, label: String, depth: Int, selected: Boolean, onClick: () -> Unit) {
    val c = LocalEN.current
    Row(Modifier.fillMaxWidth().padding(start = (depth * 16).dp).clip(RoundedCornerShape(14.dp)).background(if (selected) c.accentSoft else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f))
        if (selected) Icon(Icons.Rounded.Check, null, tint = c.accent)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagDialog(initial: List<String>, onDismiss: () -> Unit, some: List<String> = emptyList(), onSave: (added: List<String>, removed: List<String>) -> Unit) {
    val model = LocalModel.current
    // Tags that only some of the chosen notes have. Left alone unless the user adds or removes them.
    var partial by remember { mutableStateOf(some) }
    val c = LocalEN.current
    var tags by remember { mutableStateOf(initial) }
    var input by remember { mutableStateOf("") }
    fun add() {
        val t = input.trim().removePrefix("#").replace(" ", "-").take(40)
        if (t.isNotEmpty() && t !in tags) tags = tags + t
        partial = partial - t
        input = ""
    }
    Dialog1("Tags", onDismiss, "Save", { add(); onSave(tags - initial.toSet(), (initial + some) - tags.toSet() - partial.toSet()) }) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.bg).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("#", color = c.accent)
            PrivateField(input, { input = it }, "Add a tag", Modifier.weight(1f).padding(start = 4.dp), onDone = ::add)
            IconButton(onClick = ::add) { Icon(Icons.Rounded.Add, "Add", tint = c.accent) }
        }
        if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tags.forEach { t -> Chip("#$t", true, onClose = { tags = tags - t }) {} }
        }
        if (partial.isNotEmpty()) {
            Text("On some of these notes. Tap to add to all.", style = MaterialTheme.typography.labelMedium, color = c.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                partial.forEach { t -> Chip("#$t", false, onClose = { partial = partial - t }) { partial = partial - t; tags = tags + t } }
            }
        }
        val others = model.allTags.filter { it !in tags && it !in partial }
        if (others.isNotEmpty()) {
            Text("Used before", style = MaterialTheme.typography.labelMedium, color = c.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                others.forEach { t -> Chip("#$t", false) { tags = tags + t } }
            }
        }
    }
}

@Composable
fun Chip(label: String, active: Boolean, onClose: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = LocalEN.current
    Row(Modifier.clip(RoundedCornerShape(12.dp)).background(if (active) c.accentSoft else c.bg).border(1.dp, if (active) c.accent.copy(alpha = 0.4f) else c.cardBorder, RoundedCornerShape(12.dp))
        .clickable(onClick = onClick).padding(start = 12.dp, end = if (onClose != null) 6.dp else 12.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = if (active) c.accent else c.text)
        if (onClose != null) Icon(Icons.Rounded.Close, "Remove", tint = c.muted, modifier = Modifier.padding(start = 4.dp).size(16.dp).clip(CircleShape).clickable(onClick = onClose))
    }
}

@Composable
fun FoldersScreen(nav: Nav) {
    val model = LocalModel.current
    val c = LocalEN.current
    val folders by model.folders.collectAsState()
    val notes by model.notes.collectAsState()
    var edit by remember { mutableStateOf<Folder?>(null) }
    var newParent by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Folder?>(null) }
    // Anything that would take a lock off is asked for first, and the model refuses it otherwise.
    var locked by remember { mutableStateOf<Pair<List<String>, () -> Unit>?>(null) }
    fun unlocked(f: Folder, then: () -> Unit) { val l = model.folderLocks(f.id); if (l.isEmpty()) then() else locked = l to then }

    Page("Folders", { nav.pop() }, actions = {
        IconButton(onClick = { newParent = null; creating = true }) { Icon(Icons.Rounded.CreateNewFolder, "New folder", tint = c.accent) }
    }) {
        if (folders.isEmpty()) Note1("Folders keep related notes together. Folders can hold other folders, and any folder can have its own lock.")
        Spacer(Modifier.size(8.dp))
        Group {
            folderRows(folders).forEachIndexed { i, (f, d) ->
                if (i > 0) Divider1()
                val count = notes.count { !it.isDeleted && it.folderId == f.id }
                Row(Modifier.fillMaxWidth().padding(start = (14 + d * 18).dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, null, tint = Color(f.colour), modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(f.name, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$count note${if (count == 1) "" else "s"}${if (f.locked) " · own lock" else ""}", style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                    IconButton(onClick = { if (f.locked) unlocked(f) { model.editFolder(f.copy(locked = false)) } else { model.markOpened(f.id); model.editFolder(f.copy(locked = true)) } }) {
                        Icon(if (f.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (f.locked) "Remove lock" else "Add lock", tint = if (f.locked) c.accent else c.muted)
                    }
                    IconButton(onClick = { newParent = f.id; creating = true }) { Icon(Icons.Rounded.CreateNewFolder, "Add subfolder", tint = c.muted) }
                    IconButton(onClick = { edit = f }) { Icon(Icons.Rounded.Edit, "Edit", tint = c.muted) }
                    IconButton(onClick = { deleting = f }) { Icon(Icons.Rounded.Delete, "Delete", tint = c.danger) }
                }
            }
            if (folders.isEmpty()) Row1("New folder", icon = Icons.Rounded.CreateNewFolder, onClick = { newParent = null; creating = true })
        }
        Note1("A folder's own lock asks for your password or fingerprint each time you open it after unlocking ENotes. Its notes stay hidden on the home screen until then.")
    }

    if (creating) FolderEditDialog(null, newParent, onDismiss = { creating = false }) { name, colour, parent ->
        model.addFolder(name, parent, colour); creating = false
    }
    edit?.let { f ->
        FolderEditDialog(f, f.parentId, onDismiss = { edit = null }) { name, colour, parent ->
            edit = null
            val changed = f.copy(name = name, colour = colour, parentId = parent)
            if (parent == f.parentId) model.editFolder(changed) else unlocked(f) { model.editFolder(changed) }
        }
    }
    deleting?.let { f ->
        Dialog1("Delete \"${f.name}\"?", { deleting = null }, "Delete", { deleting = null; unlocked(f) { model.deleteFolder(f.id) } }, danger = true) {
            Text("The folder goes, but no notes are deleted. Its notes and subfolders move up one level.", color = c.muted)
        }
    }
    locked?.let { (locks, then) -> UnlockFirst(locks, { locked = null }) { locked = null; then() } }
}

@Composable
fun FolderEditDialog(f: Folder?, parent: String?, onDismiss: () -> Unit, onSave: (String, Int, String?) -> Unit) {
    val model = LocalModel.current
    val c = LocalEN.current
    val folders by model.folders.collectAsState()
    var name by remember { mutableStateOf(f?.name ?: "") }
    var colour by remember { mutableStateOf(f?.colour ?: FOLDER_COLOURS[folders.size % FOLDER_COLOURS.size]) }
    var par by remember { mutableStateOf(parent) }
    var pickParent by remember { mutableStateOf(false) }
    Dialog1(if (f == null) "New folder" else "Edit folder", onDismiss, "Save", { onSave(name.trim(), colour, par) }, confirmEnabled = name.isNotBlank()) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.bg).padding(14.dp)) {
            PrivateField(name, { name = it }, "Folder name", Modifier.fillMaxWidth(), autoFocus = f == null)
        }
        Swatches(FOLDER_COLOURS, uk.jj.enotes.data.FOLDER_COLOUR_NAMES, colour) { colour = it }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { pickParent = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Inside: ", color = c.muted)
            Text(folders.firstOrNull { it.id == par }?.name ?: "Top level", color = c.accent)
        }
    }
    if (pickParent) {
        val exclude = if (f != null) model.folderAndChildren(f.id) else emptySet()
        Dialog1("Put inside", { pickParent = false }) {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                PickRow(Icons.Rounded.FolderOff, c.muted, "Top level", 0, par == null) { par = null; pickParent = false }
                folderRows(folders, exclude).forEach { (x, d) -> PickRow(Icons.Rounded.Folder, Color(x.colour), x.name, d, par == x.id) { par = x.id; pickParent = false } }
            }
        }
    }
}
