// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.data

import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/** One formatting run or paragraph type. k = kind, s/e = start/end offsets, a = argument (colour, size, number). */
@Serializable
data class SpanRec(val k: String, val s: Int, val e: Int, val a: Int = 0, val v: String? = null)

/** Character that stands in the text where a photo, drawing, recording or file sits. */
const val ATT_CHAR = '\uFFFC'

enum class AttKind(val code: Int, val label: String) {
    Image(1, "Photo"), Drawing(2, "Drawing"), Audio(3, "Voice recording"), Pdf(4, "PDF"), File(5, "File");
    companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } ?: File }
}

/** A photo, drawing, recording or file inside a note. The content is a separate encrypted file. */
@Serializable
data class Attachment(
    val id: String = newId(),
    val kind: Int,
    val name: String,
    val mime: String,
    val size: Long = 0,
    val w: Int = 0,
    val h: Int = 0,
    val durationMs: Long = 0,
    val pages: Int = 0,
    val created: Long = System.currentTimeMillis(),
) {
    val type: AttKind get() = AttKind.of(kind)
}

/** A note body: plain text plus formatting. Text-only so it is easy to search and to export. */
@Serializable
data class RichDoc(val text: String = "", val spans: List<SpanRec> = emptyList()) {
    /** Plain text with list markers, for previews, search snippets and plain export. */
    fun plainWithMarkers(): String {
        if (ATT_CHAR !in text && spans.none { it.k in PARA_KINDS }) return text
        val lines = text.split('\n')
        var pos = 0
        val out = StringBuilder()
        lines.forEachIndexed { i, line ->
            val p = spans.firstOrNull { it.k in PARA_KINDS && it.s == pos }
            val prefix = when (p?.k) {
                "chk" -> "☐ "
                "chkd" -> "☑ "
                "bul" -> "• "
                "num" -> "${p.a}. "
                else -> ""
            }
            out.append(prefix).append(if (ATT_CHAR in line) attLabels(line, pos) else line)
            if (i < lines.size - 1) out.append('\n')
            pos += line.length + 1
        }
        return out.toString()
    }

    private fun attLabels(line: String, lineStart: Int): String = buildString {
        line.forEachIndexed { i, ch ->
            if (ch == ATT_CHAR) {
                val sp = spans.firstOrNull { it.k == "att" && it.s == lineStart + i }
                append("[").append(AttKind.of(sp?.a ?: 5).label).append("]")
            } else append(ch)
        }
    }

    /** Notes this one links to. */
    val linkIds: List<String> get() = spans.filter { it.k == "lnk" && it.v != null }.map { it.v!! }.distinct()

    /** Attachment ids in the order they appear. */
    val attachmentIds: List<String> get() = spans.filter { it.k == "att" && it.v != null }.sortedBy { it.s }.map { it.v!! }

    /**
     * Places an attachment on its own line at [at]. Returns the new doc and the position just after it.
     */
    fun withAttachment(at: Int, att: Attachment): Pair<RichDoc, Int> {
        var pos = at.coerceIn(0, text.length)
        val sb = StringBuilder(text)
        val inserted = StringBuilder()
        if (pos > 0 && text[pos - 1] != '\n') inserted.append('\n')
        val attPos = pos + inserted.length
        inserted.append(ATT_CHAR)
        if (pos >= text.length || text[pos] != '\n') inserted.append('\n')
        sb.insert(pos, inserted)
        val shift = inserted.length
        val moved = spans.map { sp ->
            when {
                sp.s >= pos -> sp.copy(s = sp.s + shift, e = sp.e + shift)
                sp.e > pos -> if (sp.k in PARA_KINDS) sp.copy(e = pos) else sp.copy(e = sp.e + shift)
                else -> sp
            }
        }
        return RichDoc(sb.toString(), moved + SpanRec("att", attPos, attPos + 1, att.kind, att.id)) to (attPos + 2).coerceAtMost(sb.length)
    }

    /** Takes an attachment (and the line it sat on) out of the text. */
    fun withoutAttachment(id: String): RichDoc {
        val sp = spans.firstOrNull { it.k == "att" && it.v == id } ?: return this
        val a = sp.s; var b = sp.e
        if (b < text.length && text[b] == '\n') b++
        val cut = b - a
        val rest = spans.filterNot { it === sp }.mapNotNull { x ->
            when {
                x.e <= a -> x
                x.s >= b -> x.copy(s = x.s - cut, e = x.e - cut)
                else -> { val ns = minOf(x.s, a); val ne = maxOf(a, x.e - cut); if (ne > ns || x.k in PARA_KINDS) x.copy(s = ns, e = ne) else null }
            }
        }
        return RichDoc(text.removeRange(a, b), rest)
    }

    val checklistTotal: Int get() = spans.count { it.k == "chk" || it.k == "chkd" }
    val checklistDone: Int get() = spans.count { it.k == "chkd" }

    companion object {
        val PARA_KINDS = setOf("chk", "chkd", "bul", "num", "h1", "h2", "quote")
    }
}

@Serializable
data class Note(
    val id: String = newId(),
    val title: String = "",
    val doc: RichDoc = RichDoc(),
    val folderId: String? = null,
    val tags: List<String> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val pinned: Boolean = false,
    val favourite: Boolean = false,
    val locked: Boolean = false,
    val colour: Int = 0,
    /** 0 sans, 1 serif, 2 mono, 3 rounded handwriting-style. */
    val font: Int = 0,
    /** When to remind (milliseconds), and 0 none, 1 daily, 2 weekly, 3 monthly. */
    val reminderAt: Long? = null,
    val repeat: Int = 0,
    val created: Long = System.currentTimeMillis(),
    val modified: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
) {
    val isDeleted: Boolean get() = deletedAt != null
    val displayTitle: String
        get() = title.ifBlank {
            doc.text.lineSequence().map { it.replace(ATT_CHAR.toString(), "").trim() }.firstOrNull { it.isNotEmpty() }?.take(60)
                ?: attachments.firstOrNull()?.let { AttKind.of(it.kind).label } ?: "Untitled"
        }
    /** What to call the note on a list. A note that is still locked never gives away what it says. */
    fun shownTitle(hidden: Boolean, showTyped: Boolean = false): String = when {
        !hidden -> displayTitle
        showTyped && title.isNotBlank() -> title
        else -> "Locked note"
    }
    val isEmpty: Boolean get() = title.isBlank() && doc.text.isBlank() && attachments.isEmpty()
    /** Attachments still placed in the text, in order. */
    val placedAttachments: List<Attachment> get() = doc.attachmentIds.mapNotNull { id -> attachments.firstOrNull { it.id == id } }
}

@Serializable
data class Folder(
    val id: String = newId(),
    val name: String,
    val parentId: String? = null,
    val colour: Int = 0,
    val locked: Boolean = false,
    val order: Int = 0,
    val created: Long = System.currentTimeMillis(),
)

/** A past version of a note, kept encrypted (text and formatting; attachments are not copied). */
@Serializable
data class NoteVersion(val t: Long, val title: String, val doc: RichDoc)

/** A starting point for a new note. {date} and {time} are filled in when used. */
@Serializable
data class Template(val id: String = newId(), val name: String, val title: String, val doc: RichDoc, val builtIn: Boolean = false)

/** Small private things kept encrypted alongside the notes. */
@Serializable
data class PrivateState(
    val recentSearches: List<String> = emptyList(),
    val templates: List<Template> = emptyList(),
)

/** Folders that fill themselves. */
enum class SmartKind(val label: String) {
    Todo("Unfinished to-do lists"), Pictures("With photos or drawings"), Recordings("With recordings"),
    Files("With PDFs or files"), Reminders("With reminders"), Week("Edited this week"), Linked("Linked notes"), OwnLock("With their own lock");

    fun matches(n: Note, now: Long = System.currentTimeMillis()): Boolean = when (this) {
        Todo -> n.doc.checklistTotal > n.doc.checklistDone
        Pictures -> n.attachments.any { it.type == AttKind.Image || it.type == AttKind.Drawing }
        Recordings -> n.attachments.any { it.type == AttKind.Audio }
        Files -> n.attachments.any { it.type == AttKind.Pdf || it.type == AttKind.File }
        Reminders -> n.reminderAt != null
        Week -> now - n.modified < 7L * 86_400_000
        Linked -> n.doc.spans.any { it.k == "lnk" }
        OwnLock -> n.locked
    }
}

/** What the home list is showing. */
sealed interface Scope {
    data object All : Scope
    data object Favourites : Scope
    data object Unfiled : Scope
    data class InFolder(val folderId: String) : Scope
    data class WithTag(val tag: String) : Scope
    data class Smart(val kind: SmartKind) : Scope
}

/** Note card colours (index 0 = default card colour). */
val NOTE_COLOURS = listOf(0x00000000, 0xFFFFE08A, 0xFFFFB4A2, 0xFFB8E0D2, 0xFFA8C8FF, 0xFFD7BCF5, 0xFFF5C2DD, 0xFFCFD8DC)
    .map { it.toInt() }

val NOTE_COLOUR_NAMES = listOf("Default", "Yellow", "Coral", "Mint", "Blue", "Lilac", "Pink", "Grey")

/** Folder colours. */
val FOLDER_COLOURS = listOf(0xFF3D6BFF, 0xFF0FA3B1, 0xFF2BAA5C, 0xFF8E5CF7, 0xFFE0559B, 0xFFF08A24, 0xFFE5484D, 0xFF6B7280)
    .map { it.toInt() }

val FOLDER_COLOUR_NAMES = listOf("Blue", "Teal", "Green", "Violet", "Pink", "Orange", "Red", "Grey")
