// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import uk.jj.enotes.data.Note

data class Hit(val note: Note, val score: Int, val snippet: String)

/** Searches title, text and tags. Every word must match somewhere. Title matches rank first. */
fun searchNotes(notes: List<Note>, query: String): List<Hit> {
    val words = query.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    return notes.mapNotNull { n ->
        // Compared without changing case first: in some languages that changes how long the text is, and every position after it.
        val body = n.doc.plainWithMarkers()
        val tags = (n.tags + n.attachments.map { it.name }).joinToString(" ")
        var score = 0
        for (w in words) {
            val s = (if (n.title.contains(w, true)) 10 else 0) + (if (tags.contains(w, true)) 6 else 0) + (if (body.contains(w, true)) 2 else 0)
            if (s == 0) return@mapNotNull null
            score += s
        }
        val first = words.map { body.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull()
        val snippet = if (first == null) body.take(120) else {
            val a = (first - 40).coerceAtLeast(0)
            (if (a > 0) "…" else "") + body.substring(a, (first + 100).coerceAtMost(body.length)).replace('\n', ' ')
        }
        Hit(n, score, snippet)
    }.sortedWith(compareByDescending<Hit> { it.score }.thenByDescending { it.note.modified })
}

fun highlight(text: String, query: String, colour: Color): AnnotatedString = buildAnnotatedString {
    val words = query.split(Regex("\\s+")).filter { it.isNotBlank() }
    var i = 0
    while (i < text.length) {
        val m = words.mapNotNull { w -> text.indexOf(w, i, ignoreCase = true).takeIf { it >= 0 }?.let { it to w.length } }.minByOrNull { it.first }
        if (m == null) { append(text.substring(i)); break }
        append(text.substring(i, m.first))
        withStyle(SpanStyle(background = colour, fontWeight = FontWeight.SemiBold)) { append(text.substring(m.first, m.first + m.second)) }
        i = m.first + m.second
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(nav: Nav, onOpen: (Note) -> Unit) {
    val model = LocalModel.current
    val c = LocalEN.current
    val notes by model.notes.collectAsState()
    val folders by model.folders.collectAsState()
    val state by model.privateState.collectAsState()
    val settings by model.settings.flow.collectAsState()
    var q by remember { mutableStateOf("") }
    var fav by remember { mutableStateOf(false) }
    var checklist by remember { mutableStateOf(false) }
    var tag by remember { mutableStateOf<String?>(null) }

    val live = notes.filter { !it.isDeleted }
    val searchable = live.filter { model.needsExtraUnlock(it) == null }
    val hidden = live.size - searchable.size
    val pool = searchable.filter { (!fav || it.favourite) && (!checklist || it.doc.checklistTotal > 0) && (tag == null || tag in it.tags) }
    val filtering = fav || checklist || tag != null
    val hits = remember(q, pool) {
        if (q.isBlank()) pool.sortedByDescending { it.modified }.map { Hit(it, 0, it.doc.plainWithMarkers().take(120).replace('\n', ' ')) } else searchNotes(pool, q)
    }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = c.text) }
            Row(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(c.card).border(1.dp, c.cardBorder, RoundedCornerShape(26.dp))
                .padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                PrivateField(q, { q = it }, "Search notes", Modifier.weight(1f).padding(vertical = 14.dp), private = settings.privateKeyboard, autoFocus = true,
                    onDone = { model.addRecentSearch(q) })
                if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Rounded.Close, "Clear", tint = c.muted) }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Favourites", fav) { fav = !fav }
            Chip("Has checklist", checklist) { checklist = !checklist }
            model.allTags.take(12).forEach { t -> Chip("#$t", tag == t) { tag = if (tag == t) null else t } }
        }
        if (q.isBlank() && !filtering) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                if (settings.recentSearches && state.recentSearches.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.card).padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Recent searches", color = c.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { model.clearRecentSearches() }) { Text("Clear all", color = c.accent) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.recentSearches.forEach { r -> Chip(r, false, onClose = { model.removeRecentSearch(r) }) { q = r } }
                        }
                    }
                }
                Text(
                    "Searching happens on this phone, inside the encrypted notebook. " +
                        if (settings.recentSearches) "Recent searches are kept encrypted too, and you can turn them off in Settings." else "Recent searches are off.",
                    style = MaterialTheme.typography.bodySmall, color = c.faint, modifier = Modifier.padding(8.dp, 14.dp),
                )
            }
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("${hits.size} result${if (hits.size == 1) "" else "s"}" + if (hidden > 0) " · $hidden locked note${if (hidden == 1) "" else "s"} not searched" else "",
                    style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
            }
            if (hits.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.SearchOff, null, tint = c.faint, modifier = Modifier.size(48.dp))
                    Text("Nothing found", color = c.muted, modifier = Modifier.padding(top = 10.dp))
                }
            }
            items(hits, key = { it.note.id }) { h ->
                val folder = folders.firstOrNull { it.id == h.note.folderId }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.card).border(1.dp, c.cardBorder, RoundedCornerShape(20.dp))
                    .clickable { model.addRecentSearch(q); onOpen(h.note) }.padding(16.dp)) {
                    Text(highlight(h.note.displayTitle, q, c.accent.copy(alpha = 0.25f)), style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (h.snippet.isNotBlank()) Text(highlight(h.snippet, q, c.accent.copy(alpha = 0.25f)), style = MaterialTheme.typography.bodyMedium, color = c.muted,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(shortDate(h.note.modified), style = MaterialTheme.typography.bodySmall, color = c.faint)
                        if (folder != null) {
                            Spacer(Modifier.size(10.dp)); Icon(Icons.Rounded.Folder, null, tint = Color(folder.colour), modifier = Modifier.size(13.dp))
                            Text(" ${folder.name}", style = MaterialTheme.typography.bodySmall, color = c.faint)
                        }
                        if (h.note.locked) { Spacer(Modifier.size(8.dp)); Icon(Icons.Rounded.Lock, null, tint = c.faint, modifier = Modifier.size(13.dp)) }
                    }
                }
            }
        }
    }
}
