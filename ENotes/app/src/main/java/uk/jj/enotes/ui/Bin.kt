// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestoreFromTrash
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.Note

@Composable
fun BinScreen(nav: Nav) {
    val model = LocalModel.current
    val c = LocalEN.current
    val notes by model.notes.collectAsState()
    val binned = notes.filter { it.isDeleted }.sortedByDescending { it.deletedAt }
    var forever by remember { mutableStateOf<Note?>(null) }
    var emptyAll by remember { mutableStateOf(false) }

    Page("Recycle bin", { nav.pop() }, actions = {
        if (binned.isNotEmpty()) TextButton(onClick = { emptyAll = true }) { Text("Empty", color = c.danger) }
    }) {
        Text("Deleted notes stay here, still encrypted, for ${AppModel.BIN_DAYS} days. Then they are wiped for good.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 16.dp))
        if (binned.isEmpty()) Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(90.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = c.accent, modifier = Modifier.size(44.dp))
            }
            Text("The recycle bin is empty", color = c.muted, modifier = Modifier.padding(top = 16.dp))
        }
        binned.forEach { n ->
            val days = (AppModel.BIN_DAYS - ((System.currentTimeMillis() - (n.deletedAt ?: 0)) / 86_400_000L)).coerceAtLeast(0)
            val hidden = model.needsExtraUnlock(n) != null
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(20.dp)).background(c.card).border(1.dp, c.cardBorder, RoundedCornerShape(20.dp))
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(n.shownTitle(hidden, model.settings.value.lockedTitles), style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (hidden) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Lock, null, tint = c.faint, modifier = Modifier.size(13.dp)); Text(" Locked", color = c.faint, style = MaterialTheme.typography.bodySmall) }
                    else Text(n.doc.plainWithMarkers().replace('\n', ' ').take(90), style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$days day${if (days == 1L) "" else "s"} left", style = MaterialTheme.typography.labelMedium, color = if (days <= 3) c.danger else c.accent, modifier = Modifier.padding(top = 4.dp))
                }
                IconButton(onClick = { model.restore(listOf(n.id)) }) { Icon(Icons.Rounded.RestoreFromTrash, "Restore", tint = c.accent) }
                IconButton(onClick = { forever = n }) { Icon(Icons.Rounded.DeleteForever, "Delete for good", tint = c.danger) }
            }
        }
        Spacer(Modifier.size(30.dp))
    }
    forever?.let { n ->
        Dialog1("Delete for good?", { forever = null }, "Delete", { model.removeForever(n.id); forever = null }, danger = true) {
            Text("\"${n.shownTitle(model.needsExtraUnlock(n) != null, model.settings.value.lockedTitles)}\" will be wiped and cannot be brought back.", color = c.muted)
        }
    }
    if (emptyAll) Dialog1("Empty the recycle bin?", { emptyAll = false }, "Empty", { model.emptyBin(); emptyAll = false }, danger = true) {
        Text("${binned.size} note${if (binned.size == 1) "" else "s"} will be wiped and cannot be brought back.", color = c.muted)
    }
}
