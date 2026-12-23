// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Converts between notes and Markdown (for templates, import and export). */
object Markdown {
    private val HIGHLIGHT = 0x66FFE14D

    private data class Pat(val re: Regex, val kind: String, val arg: Int = 0)
    private val PATTERNS = listOf(
        Pat(Regex("""\*\*(.+?)\*\*"""), "b"),
        Pat(Regex("""__(.+?)__"""), "b"),
        Pat(Regex("""~~(.+?)~~"""), "s"),
        Pat(Regex("""==(.+?)=="""), "hi", HIGHLIGHT),
        Pat(Regex("""<u>(.+?)</u>"""), "u"),
        Pat(Regex("""<b>(.+?)</b>"""), "b"),
        Pat(Regex("""<i>(.+?)</i>"""), "i"),
        Pat(Regex("""<s>(.+?)</s>"""), "s"),
        Pat(Regex("""(?<![*\w])\*(?![*\s])(.+?)(?<![*\s])\*(?!\*)"""), "i"),
        Pat(Regex("""(?<![_\w])_(?![_\s])(.+?)(?<![_\s])_(?![_\w])"""), "i"),
        Pat(Regex("""\[\[(.+?)]]"""), "lnk"),
    )

    // "\*" in Markdown means a plain star. While a line is being read, each such pair is stood in for by one private
    // character, so it can neither open nor close anything, and is turned back into the plain character at the end.
    private const val HELD = 0xF700
    private val ESCAPED = Regex("""\\([!-/:-@\[-`\{-~])""")
    private fun hold(s: String) = ESCAPED.replace(s) { (HELD + it.groupValues[1][0].code).toChar().toString() }
    private fun release(s: String) = buildString { s.forEach { ch -> append(if (ch.code in HELD + 0x21..HELD + 0x7E) (ch.code - HELD).toChar() else ch) } }

    /** Inline formatting inside one line. Links become "lnk" spans holding the title in v (resolved later). */
    private fun inline(s: String, base: Int, out: MutableList<SpanRec>): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val hit = PATTERNS.mapNotNull { p -> p.re.find(s, i)?.let { p to it } }.minByOrNull { it.second.range.first }
            if (hit == null) { sb.append(s.substring(i)); break }
            val (p, m) = hit
            sb.append(s.substring(i, m.range.first))
            val start = base + sb.length
            val innerText = if (p.kind == "lnk") m.groupValues[1] else inline(m.groupValues[1], start, out)
            sb.append(innerText)
            out += SpanRec(p.kind, start, base + sb.length, p.arg, if (p.kind == "lnk") release(m.groupValues[1]) else null)
            i = m.range.last + 1
        }
        return sb.toString()
    }

    fun toDoc(md: String): RichDoc {
        val spans = mutableListOf<SpanRec>()
        val text = StringBuilder()
        var number = 0
        md.replace("\r\n", "\n").split('\n').forEachIndexed { idx, raw ->
            if (idx > 0) text.append('\n')
            val start = text.length
            var line = hold(raw)
            var kind: String? = null
            Regex("""^\s*(#{1,6})\s+(.*)$""").find(line)?.let { kind = if (it.groupValues[1].length == 1) "h1" else "h2"; line = it.groupValues[2] }
            if (kind == null) Regex("""^\s*[-*+]\s+\[([ xX])]\s?(.*)$""").find(line)?.let { kind = if (it.groupValues[1].isBlank()) "chk" else "chkd"; line = it.groupValues[2] }
            if (kind == null) Regex("""^\s*[-*+]\s+(.*)$""").find(line)?.let { kind = "bul"; line = it.groupValues[1] }
            if (kind == null) Regex("""^\s*\d+[.)]\s+(.*)$""").find(line)?.let { kind = "num"; line = it.groupValues[1] }
            if (kind == null) Regex("""^\s*>\s?(.*)$""").find(line)?.let { kind = "quote"; line = it.groupValues[1] }
            val body = inline(line, start, spans)
            text.append(release(body))
            number = if (kind == "num") number + 1 else 0
            if (kind != null) spans += SpanRec(kind!!, start, text.length + 1, number)
        }
        // Paragraph spans end at the line end (or the end of the text).
        val len = text.length
        return RichDoc(text.toString(), spans.map { if (it.e > len) it.copy(e = len) else it })
    }

    private val STYLES = listOf("b", "i", "s", "u", "hi", "lnk")

    fun fromDoc(doc: RichDoc): String {
        val out = StringBuilder()
        var pos = 0
        val lines = doc.text.split('\n')
        val inline = doc.spans.filter { it.k in STYLES && it.e > it.s }
        var number = 0
        lines.forEachIndexed { li, line ->
            val para = doc.spans.firstOrNull { it.k in RichDoc.PARA_KINDS && it.s == pos }?.k
            number = if (para == "num") number + 1 else 0
            out.append(when (para) { "h1" -> "# "; "h2" -> "## "; "chk" -> "- [ ] "; "chkd" -> "- [x] "; "bul" -> "- "; "num" -> "$number. "; "quote" -> "> "; else -> "" })
            out.append(lineOut(doc, line, pos, inline, para))
            if (li < lines.size - 1) out.append('\n')
            pos += line.length + 1
        }
        return out.toString()
    }

    /**
     * One line with its styles. A style that runs over several lines is closed and opened again on each, because Markdown
     * works a line at a time. Styles that overlap are split so that they always sit neatly inside each other.
     */
    private fun lineOut(doc: RichDoc, line: String, lineStart: Int, inline: List<SpanRec>, para: String?): String {
        if (line.isEmpty()) return ""
        val here = inline.mapNotNull { sp ->
            val s = maxOf(sp.s, lineStart) - lineStart; val e = minOf(sp.e, lineStart + line.length) - lineStart
            if (e > s) Triple(sp.k, s, e) else null
        }
        val links = here.filter { it.first == "lnk" }
        // Which styles cover each character. A link is one piece, so its first character speaks for all of it.
        val on = Array(line.length) { i ->
            val at = links.firstOrNull { i in it.second until it.third }?.second ?: i
            here.filter { it.first != "lnk" && at in it.second until it.third }.map { it.first }.toSortedSet(compareBy { STYLES.indexOf(it) }) as Set<String>
        }
        // Spaces at the edge of a style are left outside it: "** word**" is not bold in Markdown.
        for (k in STYLES) {
            var i = 0
            while (i < line.length) {
                if (k !in on[i]) { i++; continue }
                var j = i; while (j < line.length && k in on[j]) j++
                var a = i; while (a < j && line[a].isWhitespace()) { on[a] = on[a] - k; a++ }
                var b = j - 1; while (b >= a && line[b].isWhitespace()) { on[b] = on[b] - k; b-- }
                i = j
            }
        }
        val sb = StringBuilder()
        val open = ArrayDeque<Pair<String, Boolean>>() // style, and whether it was opened with stars
        fun close(p: Pair<String, Boolean>) { sb.append(when (p.first) { "b" -> if (p.second) "**" else "</b>"; "i" -> if (p.second) "*" else "</i>"; "s" -> "~~"; "u" -> "</u>"; else -> "==" }) }
        fun runEnd(k: String, from: Int): Int { var j = from; while (j < line.length && k in on[j]) j++; return j }
        var i = 0
        while (i < line.length) {
            // Close from the inside out until everything still open belongs here.
            while (open.any { it.first !in on[i] }) close(open.removeLast())
            // Longest first, so what ends last is outermost.
            on[i].filter { k -> open.none { it.first == k } }.sortedByDescending { runEnd(it, i) }.forEach { k ->
                val end = runEnd(k, i)
                // Stars only where nothing next to them could be mistaken for part of the marker. Otherwise the HTML tag.
                val clear = (i == 0 || (line[i - 1] != '*' && !line[i - 1].isLetterOrDigit() && line[i - 1] != '_')) && (end == line.length || (line[end] != '*' && !line[end].isLetterOrDigit() && line[end] != '_')) &&
                    sb.lastOrNull() != '*' && (if (k == "b") "i" else "b").let { other -> (i until end).none { other in on[it] } } && (end == line.length || on[end].none { it == "b" || it == "i" }) && (i == 0 || on[i - 1].none { it == "b" || it == "i" })
                sb.append(when (k) { "b" -> if (clear) "**" else "<b>"; "i" -> if (clear) "*" else "<i>"; "s" -> "~~"; "u" -> "<u>"; else -> "==" })
                open.addLast(k to clear)
            }
            val link = links.firstOrNull { it.second == i }
            if (link != null) { sb.append("[[").append(line, link.second, link.third).append("]]"); i = link.third; continue }
            val ch = line[i]
            if (ch == ATT_CHAR) {
                val att = doc.spans.firstOrNull { it.k == "att" && it.s == lineStart + i }
                sb.append("[").append(AttKind.of(att?.a ?: 5).label).append("]")
            } else {
                if (needsEscape(line, i, para, ((i - 1)..(i + 1)).any { on.getOrNull(it)?.isNotEmpty() == true })) sb.append('\\')
                sb.append(ch)
            }
            i++
        }
        while (open.isNotEmpty()) close(open.removeLast())
        return sb.toString()
    }

    private val TAG = Regex("""</?[ubis]>""")
    private val LINE_MARK = Regex("""^\s*(?:(#){1,6}\s|([-+*])\s|(>)|\d+([.)])\s)""")

    /** True if this character would be read back as Markdown rather than as itself. Only those are escaped, so ordinary text stays readable. */
    private fun needsEscape(line: String, i: Int, para: String?, styled: Boolean): Boolean {
        val ch = line[i]
        val prev = line.getOrNull(i - 1); val next = line.getOrNull(i + 1)
        // Something at the start of a plain line that would turn it into a list, heading or quote.
        if (para == null) LINE_MARK.find(line)?.let { m -> if ((1..4).any { g -> m.groups[g]?.range?.first == i }) return true }
        // "[ ]" at the start of a bullet would turn it into a checklist.
        if (para == "bul" && ch == '[' && line.substring(0, i).isBlank() && Regex("""^\[[ xX]]""").containsMatchIn(line.substring(i))) return true
        return when (ch) {
            '\\' -> next != null && next.code in 0x21..0x7E && !next.isLetterOrDigit() || styled
            '*' -> !(prev == ' ' && next == ' ') || styled
            '_' -> next == '_' || prev == '_' || styled || !(prev?.isLetterOrDigit() == true && next?.isLetterOrDigit() == true)
            '~', '=' -> next == ch || prev == ch || styled
            '[' -> next == '[' || prev == '['
            '<' -> TAG.matchesAt(line, i)
            else -> false
        }
    }

    fun fill(s: String, now: Long = System.currentTimeMillis()): String =
        s.replace("{date}", SimpleDateFormat("EEE d MMM yyyy", Locale.UK).format(Date(now)))
            .replace("{time}", SimpleDateFormat("HH:mm", Locale.UK).format(Date(now)))
}

/** Ready-made templates. */
object Templates {
    private fun t(name: String, title: String, md: String) = Template(id = "builtin-" + name.lowercase().replace(' ', '-'), name = name, title = title, doc = Markdown.toDoc(md), builtIn = true)

    val builtIn: List<Template> = listOf(
        t("Daily to-do", "To do {date}", "- [ ] \n- [ ] \n- [ ] "),
        t("Shopping list", "Shopping", "- [ ] Milk\n- [ ] Bread\n- [ ] "),
        t("Meeting notes", "Meeting {date}", "**Time:** {time}\n**Who:** \n\n## Agenda\n1. \n\n## Notes\n\n## Actions\n- [ ] "),
        t("Site diary", "Site diary {date}", "**Weather:** \n**Labour on site:** \n**Plant on site:** \n\n## Work done today\n- \n\n## Deliveries\n- \n\n## Visitors\n- \n\n## Issues and delays\n- \n\n## Tomorrow\n- [ ] "),
        t("Toolbox talk record", "Toolbox talk {date}", "**Topic:** \n**Given by:** \n**Time:** {time}\n\n## Key points\n- \n\n## Questions raised\n- \n\n## Attended\n- [ ] "),
        t("Weekly plan", "Week of {date}", "## Top 3 this week\n1. \n2. \n3. \n\n## Monday\n- [ ] \n\n## Tuesday\n- [ ] \n\n## Wednesday\n- [ ] \n\n## Thursday\n- [ ] \n\n## Friday\n- [ ] \n\n## Weekend\n- [ ] "),
        t("Project plan", "Project: ", "**Goal:** \n**Deadline:** \n\n## Steps\n- [ ] \n\n## People\n- \n\n## Risks\n- \n\n## Notes\n"),
        t("Journal", "{date}", "## Three good things\n1. \n2. \n3. \n\n## What happened today\n\n## Tomorrow I will\n- [ ] "),
        t("Packing list", "Packing", "## Clothes\n- [ ] \n\n## Wash bag\n- [ ] Toothbrush\n- [ ] \n\n## Documents\n- [ ] Passport\n- [ ] Tickets\n\n## Tech\n- [ ] Phone charger\n- [ ] "),
        t("Recipe", "Recipe: ", "**Serves:** \n**Time:** \n\n## Ingredients\n- \n\n## Method\n1. \n\n## Notes\n"),
        t("Book notes", "Book: ", "**Author:** \n**Started:** {date}\n\n## Key ideas\n- \n\n## Quotes\n> \n\n## My thoughts\n"),
    )
}
