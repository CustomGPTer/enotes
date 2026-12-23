// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.editor

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import uk.jj.enotes.data.RichDoc
import uk.jj.enotes.data.SpanRec
import uk.jj.enotes.security.ClipboardGuard

/**
 * The note editor: a normal Android text box with our own formatting, checklists and lists.
 * Formatting is saved as [RichDoc]; pasted text always arrives as plain text.
 */
@SuppressLint("AppCompatCustomView")
class RichEditText(context: Context, val look: EditorLook) : EditText(context) {

    /** Called after every change (typing or formatting) so the screen can save and refresh the toolbar. */
    var onChange: (() -> Unit)? = null
    var onSelection: (() -> Unit)? = null

    private var busy = false
    private var pendingNewlineAt = -1
    private var pendingInsert: IntRange? = null
    /** Styles switched on or off with nothing selected: they apply to what you type next. */
    private val pendingOn = mutableMapOf<String, Int>()
    private val pendingOff = mutableSetOf<String>()
    private var insertOn: Map<String, Int> = emptyMap()
    private var insertOff: Set<String> = emptySet()

    val history = History()
    /** False while the base class is still being built (it calls back into us before our fields exist). */
    private var ready = false

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        isSingleLine = false
        setHorizontallyScrolling(false)
        setLineSpacing(look.dp(6f), 1f)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (busy) return
                if (count == 1 && before == 0 && s[start] == '\n') pendingNewlineAt = start
                pendingInsert = if (count > 0) start until start + count else null
                insertOn = pendingOn.toMap(); insertOff = pendingOff.toSet()
            }
            override fun afterTextChanged(s: Editable) {
                if (busy) return
                busy = true
                try {
                    pendingInsert?.let { r -> applyPendingTo(s, r.first, r.last + 1) }
                    pendingInsert?.let { r ->
                        if (r.first == r.last && r.first > 0 && s[r.first] == '[' && s[r.first - 1] == '[') post { onLinkTrigger?.invoke(r.first - 1) }
                    }
                    pendingInsert = null
                    val inherit = if (pendingNewlineAt >= 0) handleNewline(s, pendingNewlineAt) else null
                    pendingNewlineAt = -1
                    normalise(s, inherit)
                } finally { busy = false }
                history.noteTyping(snapshot())
                onChange?.invoke()
            }
        })
        ready = true
    }

    fun setPrivateKeyboard(on: Boolean) {
        imeOptions = if (on) imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        else imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING.inv()
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        if (!ready) return
        if (!busy) { pendingOn.clear(); pendingOff.clear() }
        onSelection?.invoke()
    }

    // ---------------- Loading and saving ----------------

    fun load(doc: RichDoc, resetHistory: Boolean = true) {
        busy = true
        val sb = SpannableStringBuilder(doc.text)
        val len = sb.length
        doc.spans.forEach { r ->
            val s = r.s.coerceIn(0, len); val e = r.e.coerceIn(s, len)
            inlineFor(r.k, r.a)?.let { sb.setSpan(it, s, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE) }
            paraFor(look, r.k, r.a)?.let { sb.setSpan(it, s, e, Spanned.SPAN_EXCLUSIVE_INCLUSIVE) }
            if (r.k == "att" && r.v != null && e > s) sb.setSpan(AttachS(look, r.v, r.a), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (r.k == "lnk" && r.v != null && e > s) sb.setSpan(LinkS(look, r.v), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        setText(sb)
        normalise(editableText, null)
        busy = false
        if (resetHistory) history.reset(snapshot())
    }

    fun toDoc(): RichDoc = docOf(editableText)

    /** Shows a newer version of the note, keeping the cursor where it was. Undo still goes back to what was here. */
    fun reload(doc: RichDoc, cursor: Int) {
        history.push(snapshot())
        load(doc, resetHistory = false)
        setSelection(cursor.coerceIn(0, text.length))
        history.push(snapshot())
    }

    private fun docOf(t: Spanned): RichDoc {
        val out = mutableListOf<SpanRec>()
        t.getSpans(0, t.length, InlineSpan::class.java).forEach { sp ->
            val s = t.getSpanStart(sp); val e = t.getSpanEnd(sp)
            if (e > s) out += SpanRec(sp.kind, s, e, sp.arg)
        }
        t.getSpans(0, t.length, ParaS::class.java).forEach { sp ->
            out += SpanRec(sp.kind, t.getSpanStart(sp), t.getSpanEnd(sp), sp.arg)
        }
        t.getSpans(0, t.length, LinkS::class.java).forEach { sp ->
            val s = t.getSpanStart(sp); val e = t.getSpanEnd(sp)
            if (e > s) out += SpanRec("lnk", s, e, 0, sp.noteId)
        }
        t.getSpans(0, t.length, AttachS::class.java).forEach { sp ->
            val s = t.getSpanStart(sp); val e = t.getSpanEnd(sp)
            if (e > s) out += SpanRec("att", s, e, sp.kind, sp.id)
        }
        return RichDoc(t.toString(), out.sortedWith(compareBy({ it.s }, { it.k })))
    }

    data class Snap(val doc: RichDoc, val selStart: Int, val selEnd: Int)
    fun snapshot() = Snap(toDoc(), selectionStart, selectionEnd)

    private fun restore(s: Snap) {
        load(s.doc, resetHistory = false)
        val len = text.length
        setSelection(s.selStart.coerceIn(0, len), s.selEnd.coerceIn(0, len))
        onChange?.invoke()
    }

    fun undo() { history.undo(snapshot())?.let { restore(it) } }
    fun redo() { history.redo()?.let { restore(it) } }

    // ---------------- Paragraph handling ----------------

    private fun lineBounds(t: CharSequence, pos: Int): IntRange {
        var a = pos.coerceIn(0, t.length)
        while (a > 0 && t[a - 1] != '\n') a--
        var b = pos.coerceIn(0, t.length)
        while (b < t.length && t[b] != '\n') b++
        return a..b // b = index of '\n' or length
    }

    private fun paraAt(t: Spanned, lineStart: Int, lineEnd: Int): ParaS? {
        // Ignore the line above's span, which only touches this line's start.
        val spans = t.getSpans(lineStart, maxOf(lineStart, lineEnd), ParaS::class.java)
            .filter { t.getSpanEnd(it) > lineStart || t.getSpanStart(it) == lineStart }.toTypedArray()
        // The span that covers the start of the line wins; spans starting mid-line come from merged lines.
        return spans.filter { t.getSpanStart(it) <= lineStart }.minByOrNull { t.getSpanStart(it) }
            ?: spans.firstOrNull { t.getSpanStart(it) == lineStart }
    }

    /** Enter at the end of a list item continues the list; Enter on an empty item ends it. */
    private fun handleNewline(s: Editable, at: Int): Pair<Int, String>? {
        val prev = lineBounds(s, at)
        val p = paraAt(s, prev.first, prev.last) ?: return null
        val kind = when (p.kind) { "chk", "chkd" -> "chk"; "bul", "num", "quote" -> p.kind; else -> return null }
        val emptyItem = prev.first == prev.last
        if (emptyItem) {
            s.removeSpan(p)
            s.delete(at, at + 1)
            post { setSelection(prev.first.coerceAtMost(text.length)) }
            return null
        }
        return (at + 1) to kind
    }

    /** Makes every line carry at most one paragraph type, spanning exactly that line, and renumbers lists. */
    private fun normalise(s: Editable, inherit: Pair<Int, String>?) {
        val types = mutableListOf<Triple<Int, Int, String>>() // start, end, kind
        var pos = 0
        val len = s.length
        while (pos <= len) {
            val lb = lineBounds(s, pos)
            val p = paraAt(s, lb.first, lb.last)
            var kind = p?.kind
            if (inherit != null && inherit.first == lb.first) kind = inherit.second
            if (lb.last > lb.first && s.subSequence(lb.first, lb.last).contains(uk.jj.enotes.data.ATT_CHAR)) kind = null
            if (kind != null) types += Triple(lb.first, lb.last, kind)
            if (lb.last >= len) break
            pos = lb.last + 1
        }
        s.getSpans(0, len, ParaS::class.java).forEach { s.removeSpan(it) }
        s.getSpans(0, len, DoneTextS::class.java).forEach { s.removeSpan(it) }
        s.getSpans(0, len, HeadingTextS::class.java).forEach { s.removeSpan(it) }
        var n = 0
        var lastNumEnd = -2
        types.forEach { (a, b, kind) ->
            val num = if (kind == "num") { n = if (lastNumEnd == a - 1) n + 1 else 1; lastNumEnd = b; n } else 0
            if (kind != "num") lastNumEnd = -2
            val end = if (b < len) b + 1 else b
            val span = paraFor(look, kind, num) ?: return@forEach
            s.setSpan(span, a, end, if (end == a) Spanned.SPAN_INCLUSIVE_INCLUSIVE else Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
            if (kind == "chkd" && b > a) s.setSpan(DoneTextS(look), a, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
            if ((kind == "h1" || kind == "h2") && b > a) s.setSpan(HeadingTextS(if (kind == "h1") 1 else 2), a, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
        }
    }

    /** Sets (or clears, when already set on every selected line) a paragraph type on the selected lines. */
    fun toggleParagraph(kind: String) {
        history.push(snapshot())
        val s = editableText
        val first = lineBounds(s, selectionStart)
        val last = lineBounds(s, selectionEnd)
        val lines = mutableListOf<IntRange>()
        var pos = first.first
        while (true) {
            val lb = lineBounds(s, pos); lines += lb
            if (lb.last >= last.last || lb.last >= s.length) break
            pos = lb.last + 1
        }
        val sameKind = { k: String? -> if (kind == "chk") k == "chk" || k == "chkd" else k == kind }
        val allSet = lines.all { sameKind(paraAt(s, it.first, it.last)?.kind) }
        busy = true
        lines.forEach { lb ->
            paraAt(s, lb.first, lb.last)?.let { s.removeSpan(it) }
            if (!allSet) {
                val end = if (lb.last < s.length) lb.last + 1 else lb.last
                paraFor(look, kind)?.let { s.setSpan(it, lb.first, end, if (end == lb.first) Spanned.SPAN_INCLUSIVE_INCLUSIVE else Spanned.SPAN_EXCLUSIVE_INCLUSIVE) }
            }
        }
        normalise(s, null)
        busy = false
        history.push(snapshot()); onChange?.invoke(); onSelection?.invoke()
    }

    fun currentParagraph(): String? = editableText.let { s ->
        val lb = lineBounds(s, selectionStart); paraAt(s, lb.first, lb.last)?.kind
    }

    /** Ticks or unticks the checklist item the cursor is on. */
    fun toggleCheckAt(offset: Int): Boolean {
        val s = editableText
        val lb = lineBounds(s, offset)
        val p = paraAt(s, lb.first, lb.last) as? CheckS ?: return false
        history.push(snapshot())
        busy = true
        val a = s.getSpanStart(p); val b = s.getSpanEnd(p)
        s.removeSpan(p)
        s.setSpan(CheckS(look, !p.checked), a, b, if (a == b) Spanned.SPAN_INCLUSIVE_INCLUSIVE else Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
        normalise(s, null)
        busy = false
        history.push(snapshot()); onChange?.invoke()
        return true
    }

    /** Called with the position of "[[" when it is typed, to pick a note to link to. */
    var onLinkTrigger: ((Int) -> Unit)? = null
    var onLinkTap: ((String) -> Unit)? = null

    /** Replaces [from]..cursor (the typed "[[" or a selection) with a link to a note. */
    fun insertLink(from: Int, title: String, noteId: String) {
        history.push(snapshot())
        val s = editableText
        val a = from.coerceIn(0, s.length); val b = selectionEnd.coerceIn(a, s.length)
        busy = true
        s.replace(a, b, title)
        s.setSpan(LinkS(look, noteId), a, a + title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (a + title.length >= s.length || s[a + title.length] != ' ') s.insert(a + title.length, " ")
        busy = false
        setSelection((a + title.length + 1).coerceAtMost(s.length))
        history.push(snapshot()); onChange?.invoke()
    }

    var readOnly = false
        set(v) {
            field = v
            isFocusable = !v; isFocusableInTouchMode = !v; isCursorVisible = !v
            if (v) { clearFocus(); (context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(windowToken, 0) }
        }

    private fun linkAt(x: Float, y: Float): LinkS? {
        if (layout == null) return null
        val off = getOffsetForPosition(x, y)
        val s = editableText
        return s.getSpans(maxOf(0, off - 1), minOf(s.length, off + 1), LinkS::class.java).firstOrNull { s.getSpanStart(it) <= off && s.getSpanEnd(it) >= off }
    }

    /** Called when a photo, drawing, recording or file in the text is tapped. */
    var onAttachmentTap: ((String) -> Unit)? = null
    private var downX = 0f; private var downY = 0f; private var downAt = 0L

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cw = w - totalPaddingLeft - totalPaddingRight
        if (cw > 0 && cw != look.contentWidth) { look.contentWidth = cw; post { relayoutAttachments() } }
    }

    /** Makes the text re-measure the attachment cards (after a width change or a picture loading). */
    fun relayoutAttachments() {
        val s = editableText
        busy = true
        s.getSpans(0, s.length, AttachS::class.java).forEach { sp ->
            val a = s.getSpanStart(sp); val b = s.getSpanEnd(sp)
            if (a >= 0 && b > a) { s.removeSpan(sp); s.setSpan(sp, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        }
        busy = false
    }

    private fun attachmentAt(x: Float, y: Float): AttachS? {
        val l = layout ?: return null
        val line = l.getLineForVertical((y - totalPaddingTop + scrollY).toInt())
        val s = editableText
        return s.getSpans(l.getLineStart(line), l.getLineEnd(line), AttachS::class.java).firstOrNull()
    }

    /** Puts an attachment on its own line at the cursor. */
    fun insertAttachment(id: String, kind: Int) {
        history.push(snapshot())
        val s = editableText
        var pos = selectionEnd.coerceAtLeast(0)
        busy = true
        if (pos > 0 && s[pos - 1] != '\n') { s.insert(pos, "\n"); pos++ }
        s.insert(pos, uk.jj.enotes.data.ATT_CHAR.toString())
        s.setSpan(AttachS(look, id, kind), pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (pos + 1 >= s.length || s[pos + 1] != '\n') s.insert(pos + 1, "\n")
        normalise(s, null)
        busy = false
        setSelection((pos + 2).coerceAtMost(s.length))
        history.push(snapshot()); onChange?.invoke()
    }

    /** Removes an attachment from the text. */
    fun removeAttachment(id: String) {
        val s = editableText
        val sp = s.getSpans(0, s.length, AttachS::class.java).firstOrNull { it.id == id } ?: return
        history.push(snapshot())
        val a = s.getSpanStart(sp); var b = s.getSpanEnd(sp)
        if (b < s.length && s[b] == '\n') b++
        busy = true
        s.removeSpan(sp); s.delete(a, b)
        normalise(s, null)
        busy = false
        history.push(snapshot()); onChange?.invoke()
    }


    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) { downX = event.x; downY = event.y; downAt = event.eventTime }
        if (event.action == MotionEvent.ACTION_UP) {
            val moved = kotlin.math.hypot(event.x - downX, event.y - downY) > look.dp(12f)
            if (!moved && event.eventTime - downAt < 500) {
                if (onAttachmentTap != null) attachmentAt(event.x, event.y)?.let { onAttachmentTap?.invoke(it.id); cancelLongPress(); return true }
                if (onLinkTap != null) linkAt(event.x, event.y)?.let { onLinkTap?.invoke(it.noteId); cancelLongPress(); return true }
            }
        }
        if (event.action == MotionEvent.ACTION_UP && layout != null) {
            val x = event.x - totalPaddingLeft + scrollX
            val y = event.y - totalPaddingTop + scrollY
            val line = layout.getLineForVertical(y.toInt())
            val off = layout.getLineStart(line)
            val s = editableText
            val lb = lineBounds(s, off)
            val p = paraAt(s, lb.first, lb.last)
            if (p is CheckS && x < p.margin && line == layout.getLineForOffset(lb.first)) {
                toggleCheckAt(off)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    // ---------------- Inline styles ----------------

    private fun spansOf(s: Spanned, kind: String, a: Int, b: Int): List<InlineSpan> =
        s.getSpans(a, b, InlineSpan::class.java).filter { it.kind == kind }

    fun isActive(kind: String): Boolean {
        val s = editableText
        val a = selectionStart; val b = selectionEnd
        if (a < 0) return false
        if (a == b) {
            if (kind in pendingOn) return true
            if (kind in pendingOff) return false
            return spansOf(s, kind, maxOf(0, a - 1), a).any { s.getSpanStart(it) < a && s.getSpanEnd(it) >= a }
        }
        return coverage(s, kind, a, b)
    }

    private fun coverage(s: Spanned, kind: String, a: Int, b: Int): Boolean {
        val covered = BooleanArray(b - a)
        spansOf(s, kind, a, b).forEach { sp ->
            for (i in maxOf(a, s.getSpanStart(sp)) until minOf(b, s.getSpanEnd(sp))) covered[i - a] = true
        }
        return covered.all { it }
    }

    private fun removeStyle(s: Editable, kind: String, a: Int, b: Int) {
        spansOf(s, kind, a, b).forEach { sp ->
            val ss = s.getSpanStart(sp); val se = s.getSpanEnd(sp)
            if (se <= a || ss >= b) return@forEach
            s.removeSpan(sp)
            if (ss < a) s.setSpan(sp.copy(), ss, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (se > b) s.setSpan(sp.copy(), b, se, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
        }
    }

    private fun applyStyle(s: Editable, kind: String, arg: Int, a: Int, b: Int) {
        if (b <= a) return
        removeStyle(s, kind, a, b)
        var start = a; var end = b
        // Join with touching runs of the same style so the saved data stays small.
        spansOf(s, kind, maxOf(0, a - 1), minOf(s.length, b + 1)).filter { it.arg == arg }.forEach { sp ->
            val ss = s.getSpanStart(sp); val se = s.getSpanEnd(sp)
            if (se >= a && ss <= b) { start = minOf(start, ss); end = maxOf(end, se); s.removeSpan(sp) }
        }
        inlineFor(kind, arg)?.let { s.setSpan(it, start, end, Spanned.SPAN_EXCLUSIVE_INCLUSIVE) }
    }

    private fun applyPendingTo(s: Editable, a: Int, b: Int) {
        insertOff.forEach { removeStyle(s, it, a, b) }
        insertOn.forEach { (k, arg) -> applyStyle(s, k, arg, a, b) }
        insertOn = emptyMap(); insertOff = emptySet()
    }

    /** Bold, italic, underline or strikethrough on/off. */
    fun toggleStyle(kind: String) = setStyle(kind, 0, !isActive(kind))

    /** Highlight, text colour or size. arg = 0 clears it. */
    fun setValueStyle(kind: String, arg: Int) = setStyle(kind, arg, arg != 0)

    private fun setStyle(kind: String, arg: Int, on: Boolean) {
        val s = editableText
        val a = selectionStart; val b = selectionEnd
        if (a == b) {
            if (on) { pendingOn[kind] = arg; pendingOff.remove(kind) } else { pendingOff += kind; pendingOn.remove(kind) }
            onSelection?.invoke(); return
        }
        history.push(snapshot())
        busy = true
        if (on) applyStyle(s, kind, arg, a, b) else removeStyle(s, kind, a, b)
        busy = false
        history.push(snapshot()); onChange?.invoke(); onSelection?.invoke()
    }

    fun clearFormatting() {
        val s = editableText
        val a = selectionStart; val b = selectionEnd
        if (a == b) { pendingOn.clear(); pendingOff += listOf("b", "i", "u", "s", "hi", "fg", "sz"); return }
        history.push(snapshot())
        busy = true
        listOf("b", "i", "u", "s", "hi", "fg", "sz").forEach { removeStyle(s, it, a, b) }
        busy = false
        history.push(snapshot()); onChange?.invoke(); onSelection?.invoke()
    }

    // ---------------- Clipboard ----------------

    override fun onTextContextMenuItem(id: Int): Boolean {
        when (id) {
            android.R.id.copy, android.R.id.cut -> {
                val a = selectionStart; val b = selectionEnd
                if (b > a) {
                    val clip = ClipData.newPlainText("ENotes", text.subSequence(a, b).toString().replace(uk.jj.enotes.data.ATT_CHAR.toString(), ""))
                    if (Build.VERSION.SDK_INT >= 33) {
                        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                    }
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
                    ClipboardGuard.copiedNow(context)
                    if (id == android.R.id.cut) editableText.delete(a, b)
                }
                return true
            }
            android.R.id.paste -> return super.onTextContextMenuItem(android.R.id.pasteAsPlainText)
        }
        return super.onTextContextMenuItem(id)
    }

    /** Undo and redo: up to 100 steps, captured when typing pauses and around every formatting change. */
    class History {
        private val undo = ArrayDeque<Snap>()
        private val redo = ArrayDeque<Snap>()
        private var base: Snap? = null
        private var lastTyping = 0L
        val canUndo get() = undo.isNotEmpty() || (base != null && pendingTyping)
        val canRedo get() = redo.isNotEmpty()
        private var pendingTyping = false

        fun reset(s: Snap) { undo.clear(); redo.clear(); base = s; pendingTyping = false }

        fun noteTyping(now: Snap) {
            val t = System.currentTimeMillis()
            if (!pendingTyping || t - lastTyping > 1200) {
                base?.let { pushUndo(it) }
                pendingTyping = true
            }
            lastTyping = t
            base = now
            redo.clear()
        }

        fun push(s: Snap) {
            if (undo.lastOrNull()?.doc != s.doc) pushUndo(s)
            base = s; pendingTyping = false; redo.clear()
        }

        private fun pushUndo(s: Snap) {
            if (undo.lastOrNull()?.doc == s.doc) return
            undo.addLast(s); while (undo.size > 100) undo.removeFirst()
        }

        fun undo(current: Snap): Snap? {
            while (undo.isNotEmpty()) {
                val s = undo.removeLast()
                if (s.doc != current.doc) { redo.addLast(current); base = s; pendingTyping = false; return s }
            }
            return null
        }

        fun redo(): Snap? = redo.removeLastOrNull()?.also { base = it; pendingTyping = false }
    }

    companion object {
        /** Plain helper used by tests: builds a doc from text with checklist lines. */
        fun spannable(t: CharSequence): Spannable = SpannableStringBuilder(t)
    }
}
