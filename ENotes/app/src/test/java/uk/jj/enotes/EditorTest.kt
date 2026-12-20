// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.enotes.data.RichDoc
import uk.jj.enotes.data.SpanRec
import uk.jj.enotes.editor.EditorLook
import uk.jj.enotes.editor.RichEditText

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditorTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun ed() = RichEditText(ctx, EditorLook(2f, 0xFF3D6BFF.toInt(), 0xFF000000.toInt(), 0xFF888888.toInt()))
    private fun RichEditText.paras() = toDoc().spans.filter { it.k in RichDoc.PARA_KINDS }.map { it.k to it.a }

    @Test fun roundTrip() {
        val e = ed()
        val doc = RichDoc("Title line\nmilk\nbread", listOf(SpanRec("b", 0, 5), SpanRec("h1", 0, 11), SpanRec("chk", 11, 16), SpanRec("chkd", 16, 21), SpanRec("hi", 6, 10, 0x66FFE14D)))
        e.load(doc)
        assertEquals(doc.text, e.toDoc().text)
        assertEquals(doc.spans.toSet(), e.toDoc().spans.toSet())
    }

    @Test fun enterContinuesChecklistAndEmptyItemEndsIt() {
        val e = ed()
        e.load(RichDoc("milk", listOf(SpanRec("chk", 0, 4))))
        e.setSelection(4)
        e.text.insert(4, "\n")
        e.text.insert(5, "eggs")
        assertEquals("milk\neggs", e.text.toString())
        assertEquals(listOf("chk" to 0, "chk" to 0), e.paras())
        // Enter on the empty new item ends the list.
        e.text.insert(9, "\n")
        assertEquals(listOf("chk" to 0, "chk" to 0, "chk" to 0), e.paras())
        e.text.insert(10, "\n")
        assertEquals("milk\neggs\n", e.text.toString())
        assertEquals(listOf("chk" to 0, "chk" to 0), e.paras())
    }

    @Test fun emptyLineAfterAListStaysPlain() {
        val e = ed()
        e.load(RichDoc("a\n\nb", listOf(SpanRec("chk", 0, 2))))
        assertEquals(listOf("chk" to 0), e.paras())
    }

    @Test fun numberedListsRenumber() {
        val e = ed()
        e.load(RichDoc("one\ntwo\nthree"))
        e.setSelection(0, 13)
        e.toggleParagraph("num")
        assertEquals(listOf("num" to 1, "num" to 2, "num" to 3), e.paras())
        e.setSelection(5)
        e.toggleParagraph("num") // turn off the middle line
        assertEquals(listOf("num" to 1, "num" to 1), e.paras())
    }

    @Test fun tickAndUntick() {
        val e = ed()
        e.load(RichDoc("a\nb", listOf(SpanRec("chk", 0, 2), SpanRec("chk", 2, 3))))
        assertTrue(e.toggleCheckAt(2))
        assertEquals(listOf("chk" to 0, "chkd" to 0), e.paras())
        assertEquals(1, e.toDoc().checklistDone)
        e.toggleCheckAt(2)
        assertEquals(0, e.toDoc().checklistDone)
        assertFalse(ed().apply { load(RichDoc("plain")) }.toggleCheckAt(0))
    }

    @Test fun boldOnSelectionAndWhileTyping() {
        val e = ed()
        e.load(RichDoc("hello world"))
        e.setSelection(0, 5)
        e.toggleStyle("b")
        assertEquals(listOf(SpanRec("b", 0, 5)), e.toDoc().spans)
        assertTrue(e.isActive("b"))
        e.toggleStyle("b")
        assertTrue(e.toDoc().spans.isEmpty())
        // Nothing selected: switch italic on, then type.
        e.setSelection(11)
        e.toggleStyle("i")
        e.text.insert(11, "!!")
        assertEquals(listOf(SpanRec("i", 11, 13)), e.toDoc().spans)
    }

    @Test fun undoRedo() {
        val e = ed()
        e.load(RichDoc("abc"))
        e.setSelection(0, 3)
        e.toggleStyle("u")
        assertEquals(1, e.toDoc().spans.size)
        e.undo()
        assertTrue(e.toDoc().spans.isEmpty())
        e.redo()
        assertEquals(1, e.toDoc().spans.size)
    }

    @Test fun pastedSpansAreNotSaved() {
        val e = ed()
        e.load(RichDoc("x"))
        val foreign = android.text.SpannableString("pasted").apply { setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, 6, 0) }
        e.text.insert(1, foreign)
        assertEquals("xpasted", e.toDoc().text)
        assertTrue(e.toDoc().spans.isEmpty())
    }
}
