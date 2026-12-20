// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Note
import uk.jj.enotes.editor.EditorLook
import uk.jj.enotes.editor.RichEditText
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream

fun fontFor(i: Int): Typeface = when (i) {
    1 -> Typeface.SERIF
    2 -> Typeface.MONOSPACE
    3 -> Typeface.create("casual", Typeface.NORMAL)
    else -> Typeface.SANS_SERIF
}

val FONT_NAMES = listOf("Clean", "Classic", "Typewriter", "Casual")

/** Lays a note out on A4 pages, with its formatting, checklists and pictures. */
object NotePdf {
    private const val W = 595; private const val H = 842; private const val M = 48

    suspend fun build(ctx: Context, model: AppModel, note: Note): ByteArray {
        val contentW = W - 2 * M
        // Pictures are decoded first so they can be drawn into the pages.
        val thumbs = note.placedAttachments.filter { it.type == AttKind.Image || it.type == AttKind.Drawing }
            .associate { it.id to loadThumb(model, it, 1400) }
        val look = EditorLook(0.75f, 0xFF2A52D8.toInt(), 0xFF111318.toInt(), 0xFF6B7180.toInt()).apply {
            card = 0xFFF2F4F8.toInt(); border = 0xFFDCE0E8.toInt(); contentWidth = contentW
            attachment = { id -> note.attachments.firstOrNull { it.id == id } }
            thumb = { a -> thumbs[a.id] }
        }
        val make = {
            val e = RichEditText(ctx, look)
            e.load(note.doc)
            SpannableStringBuilder(e.editableText)
        }
        val spannable = if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) make() else withContext(Dispatchers.Main) { make() }
        return run {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11.5f; color = 0xFF111318.toInt(); typeface = fontFor(note.font) }
            val layout = StaticLayout.Builder.obtain(spannable, 0, spannable.length, paint, contentW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2.5f, 1f).setIncludePad(true).build()
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; typeface = Typeface.create(fontFor(note.font), Typeface.BOLD); color = 0xFF111318.toInt() }
            val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = 0xFF6B7180.toInt() }
            val titleLayout = StaticLayout.Builder.obtain(note.displayTitle, 0, note.displayTitle.length, titlePaint, contentW).build()
            val headerH = titleLayout.height + 26
            // Work out where each page starts and ends, never splitting a line.
            val pages = mutableListOf<IntRange>()
            var line = 0
            var first = true
            while (line < layout.lineCount || pages.isEmpty()) {
                val avail = H - 2 * M - 18 - if (first) headerH else 0
                val top = if (line < layout.lineCount) layout.getLineTop(line) else 0
                var end = line
                while (end < layout.lineCount && layout.getLineBottom(end) - top <= avail) end++
                if (end == line && line < layout.lineCount) end = line + 1 // a picture taller than the page
                pages += line until end
                line = end; first = false
                if (layout.lineCount == 0) break
            }
            val doc = PdfDocument()
            pages.forEachIndexed { i, range ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, i + 1).create())
                val c = page.canvas
                var y = M.toFloat()
                if (i == 0) {
                    c.save(); c.translate(M.toFloat(), y); titleLayout.draw(c); c.restore()
                    y += titleLayout.height + 4
                    c.drawText("Last edited ${fullDate(note.modified)}" + if (note.tags.isNotEmpty()) "  ·  " + note.tags.joinToString(" ") { "#$it" } else "", M.toFloat(), y + 9, metaPaint)
                    y += 22
                }
                if (!range.isEmpty()) {
                    val top = layout.getLineTop(range.first); val bottom = layout.getLineBottom(range.last)
                    c.save(); c.translate(M.toFloat(), y - top); c.clipRect(0, top, contentW, bottom); layout.draw(c); c.restore()
                }
                c.drawText("${i + 1} / ${pages.size}", (W - M - 30).toFloat(), (H - M / 2).toFloat(), metaPaint)
                doc.finishPage(page)
            }
            val out = ByteArrayOutputStream()
            doc.writeTo(out); doc.close()
            out.toByteArray()
        }
    }

    /** Sends the PDF to the phone's print service. */
    fun print(ctx: Context, name: String, pdf: ByteArray) {
        val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
        pm.print(name, object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
                if (cancel?.isCanceled == true) { cb.onLayoutCancelled(); return }
                cb.onLayoutFinished(PrintDocumentInfo.Builder("$name.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
            }
            override fun onWrite(pages: Array<out PageRange>?, dest: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
                runCatching { FileOutputStream(dest.fileDescriptor).use { it.write(pdf) } }
                    .onSuccess { cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }.onFailure { cb.onWriteFailed(it.message) }
            }
        }, null)
    }
}
