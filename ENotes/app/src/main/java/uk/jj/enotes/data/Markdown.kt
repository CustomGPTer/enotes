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
        Pat(Regex("""(?<![*\w])\*(?![*\s])(.+?)(?<![*\s])\*(?!\*)"""), "i"),
        Pat(Regex("""(?<![_\w])_(?![_\s])(.+?)(?<![_\s])_(?![_\w])"""), "i"),
        Pat(Regex("""\[\[(.+?)]]"""), "lnk"),
    )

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
            out += SpanRec(p.kind, start, base + sb.length, p.arg, if (p.kind == "lnk") m.groupValues[1] else null)
            i = m.range.last + 1
        }
        return sb.toString()
    }

    fun toDoc(md: String): RichDoc {
        val spans = mutableListOf<SpanRec>()
        val text = StringBuilder()
        md.replace("\r\n", "\n").split('\n').forEachIndexed { idx, raw ->
            if (idx > 0) text.append('\n')
            val start = text.length
            var line = raw
            var kind: String? = null
            Regex("""^\s*(#{1,6})\s+(.*)$""").find(line)?.let { kind = if (it.groupValues[1].length == 1) "h1" else "h2"; line = it.groupValues[2] }
            if (kind == null) Regex("""^\s*[-*+]\s+\[([ xX])]\s?(.*)$""").find(line)?.let { kind = if (it.groupValues[1].isBlank()) "chk" else "chkd"; line = it.groupValues[2] }
            if (kind == null) Regex("""^\s*[-*+]\s+(.*)$""").find(line)?.let { kind = "bul"; line = it.groupValues[1] }
            if (kind == null) Regex("""^\s*\d+[.)]\s+(.*)$""").find(line)?.let { kind = "num"; line = it.groupValues[1] }
            if (kind == null) Regex("""^\s*>\s?(.*)$""").find(line)?.let { kind = "quote"; line = it.groupValues[1] }
            val body = inline(line, start, spans)
            text.append(body)
            if (kind != null) spans += SpanRec(kind!!, start, text.length + 1, 0)
        }
        // Paragraph spans end at the line end (or the end of the text).
        val len = text.length
        return RichDoc(text.toString(), spans.map { if (it.e > len) it.copy(e = len) else it })
    }

    fun fromDoc(doc: RichDoc): String {
        val text = doc.text
        val out = StringBuilder()
        var pos = 0
        val lines = text.split('\n')
        var number = 0
        lines.forEachIndexed { li, line ->
            val lineStart = pos; val lineEnd = pos + line.length
            val para = doc.spans.firstOrNull { it.k in RichDoc.PARA_KINDS && it.s == lineStart }
            number = if (para?.k == "num") number + 1 else 0
            out.append(when (para?.k) { "h1" -> "# "; "h2" -> "## "; "chk" -> "- [ ] "; "chkd" -> "- [x] "; "bul" -> "- "; "num" -> "$number. "; "quote" -> "> "; else -> "" })
            // Inline markers at their boundaries.
            val opens = mutableMapOf<Int, MutableList<String>>(); val closes = mutableMapOf<Int, MutableList<String>>()
            doc.spans.filter { it.s >= lineStart && it.e <= lineEnd && it.e > it.s }.forEach { sp ->
                val (o, c) = when (sp.k) {
                    "b" -> "**" to "**"; "i" -> "*" to "*"; "s" -> "~~" to "~~"; "u" -> "<u>" to "</u>"; "hi" -> "==" to "=="
                    "lnk" -> "[[" to "]]"
                    else -> return@forEach
                }
                opens.getOrPut(sp.s) { mutableListOf() } += o; closes.getOrPut(sp.e) { mutableListOf() }.add(0, c)
            }
            for (i in lineStart..lineEnd) {
                closes[i]?.forEach { out.append(it) }
                opens[i]?.forEach { out.append(it) }
                if (i < lineEnd) {
                    val ch = text[i]
                    val att = if (ch == ATT_CHAR) doc.spans.firstOrNull { it.k == "att" && it.s == i } else null
                    if (att != null) out.append("[").append(AttKind.of(att.a).label).append("]")
                    else out.append(ch)
                }
            }
            if (li < lines.size - 1) out.append('\n')
            pos = lineEnd + 1
        }
        return out.toString()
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
