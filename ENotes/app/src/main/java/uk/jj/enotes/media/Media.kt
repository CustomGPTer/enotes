// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import uk.jj.enotes.ink.InkRender
import uk.jj.enotes.ink.PAGE_W
import uk.jj.enotes.ink.Stroke
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Decrypted content only ever lives in memory where possible. When Android needs a real file
 * (PDF pages, recording), it is made in a private folder and removed as soon as it is opened or done.
 */
object PlainFiles {
    lateinit var dir: File
    fun init(ctx: Context) { dir = File(ctx.cacheDir, "plain").apply { mkdirs() }; clear(all = true) }

    /** Wipes everything here except files still waiting to be encrypted (see [keep]). */
    fun clear(all: Boolean = false) {
        if (!::dir.isInitialized) return
        dir.listFiles()?.forEach { f -> if (all || !f.name.startsWith(KEEP)) wipe(f) }
    }

    fun wipe(f: File) {
        if (f.isDirectory) {
            // Copies handed to another app may still be open there, so they are removed without being scribbled over first.
            f.deleteRecursively(); return
        }
        runCatching { f.writeBytes(ByteArray(minOf(f.length(), 1L shl 20).toInt())) }; f.delete()
    }

    fun temp(ext: String): File = File(dir, "t" + System.nanoTime() + "." + ext)

    private const val KEEP = "keep-"
    /** Renames a finished recording so that locking ENotes does not wipe it before it has been encrypted. */
    fun keep(f: File): File = File(dir, KEEP + f.name).let { if (f.renameTo(it)) it else f }

    /** A place for a copy to share, in a folder of its own, so two files with the same name never get mixed up. */
    fun shared(name: String): File = File(File(dir, "s" + System.nanoTime()).apply { mkdirs() }, name)

    /** A read-only file handle over bytes that never touches storage on Android 11+. */
    fun fdFor(bytes: ByteArray): ParcelFileDescriptor {
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                val fd = Os.memfd_create("enotes", 0)
                try {
                    var off = 0
                    while (off < bytes.size) off += Os.write(fd, bytes, off, bytes.size - off)
                    Os.lseek(fd, 0, android.system.OsConstants.SEEK_SET)
                    return ParcelFileDescriptor.dup(fd)
                } finally { runCatching { Os.close(fd) } }
            }
        }
        return fdFromFile(bytes)
    }

    /** For Android 10, and for phones that refuse the above. */
    internal fun fdFromFile(bytes: ByteArray): ParcelFileDescriptor {
        val f = temp("bin")
        try {
            f.writeBytes(bytes)
            // Only the name is removed. Wiping the content here would wipe what the open handle reads.
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        } finally { f.delete() }
    }
}

/** Decoded pictures kept in memory for speed, emptied when ENotes locks. */
object Thumbs {
    val cache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    fun clear() = cache.evictAll()
}

data class ImportedImage(val bytes: ByteArray, val mime: String, val w: Int, val h: Int)

object ImageTools {
    const val MAX_SIDE = 4096

    /**
     * Re-saves a picture upright and without its hidden details (location, camera, date), at up to 4096 px.
     * Animated GIFs are kept exactly as they are.
     */
    fun importImage(raw: ByteArray, mimeHint: String?): ImportedImage {
        if (mimeHint == "image/gif") {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
            require(o.outWidth > 0 && o.outHeight > 0) { "That picture could not be read" }
            // A copy, because the caller wipes what it read.
            return ImportedImage(raw.copyOf(), "image/gif", o.outWidth, o.outHeight)
        }
        val rotation = runCatching { ExifInterface(raw.inputStream()).rotationDegrees }.getOrDefault(0)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > MAX_SIDE * 2) sample *= 2
        var bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalArgumentException("That picture could not be read")
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(bmp.width, bmp.height))
        if (rotation != 0 || scale < 1f) {
            val m = Matrix().apply { postScale(scale, scale); postRotate(rotation.toFloat()) }
            val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (r !== bmp) bmp.recycle()
            bmp = r
        }
        return encode(bmp)
    }

    fun encode(bmp: Bitmap): ImportedImage {
        val png = bmp.hasAlpha()
        val out = ByteArrayOutputStream()
        bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, out)
        return ImportedImage(out.toByteArray(), if (png) "image/png" else "image/jpeg", bmp.width, bmp.height)
    }

    fun decode(bytes: ByteArray, maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

object PdfTools {
    class Opened(val pfd: ParcelFileDescriptor, val renderer: PdfRenderer) : AutoCloseable {
        val pages get() = renderer.pageCount
        @Synchronized
        fun render(index: Int, widthPx: Int): Bitmap = renderer.openPage(index).use { p ->
            val h = (widthPx.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
        @Synchronized
        fun aspect(index: Int): Float = renderer.openPage(index).use { it.height.toFloat() / it.width }
        override fun close() { runCatching { renderer.close() }; runCatching { pfd.close() } }
    }

    fun open(bytes: ByteArray): Opened {
        val pfd = PlainFiles.fdFor(bytes)
        return try { Opened(pfd, PdfRenderer(pfd)) } catch (e: Exception) { pfd.close(); throw IllegalArgumentException("That PDF could not be opened. It may be damaged or password-protected.") }
    }

    fun pageCount(bytes: ByteArray): Int = runCatching { open(bytes).use { it.pages } }.getOrDefault(0)

    /** Builds an A4 PDF from scanned pages (each a JPEG, decoded one at a time to save memory). */
    fun fromImages(pages: List<ByteArray>, out: OutputStream) {
        val doc = PdfDocument()
        pages.forEachIndexed { i, bytes ->
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@forEachIndexed
            val pw = 595; val ph = 842
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
            val margin = 18f
            val s = minOf((pw - 2 * margin) / bmp.width, (ph - 2 * margin) / bmp.height)
            val w = bmp.width * s; val h = bmp.height * s
            val left = (pw - w) / 2; val top = (ph - h) / 2
            page.canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
            bmp.recycle()
        }
        doc.writeTo(out); doc.close()
    }

    /** A copy of the PDF with your ink drawn on top (pages become pictures). */
    fun flatten(src: Opened, ink: Map<Int, List<Stroke>>, out: OutputStream) {
        val doc = PdfDocument()
        for (i in 0 until src.pages) {
            val aspect = src.aspect(i)
            val pw = 595; val ph = (595 * aspect).toInt()
            val bmp = src.render(i, 1700)
            val c = Canvas(bmp)
            val scale = bmp.width / PAGE_W
            ink[i]?.forEach { InkRender.draw(c, it, scale) }
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
            page.canvas.drawBitmap(bmp, null, RectF(0f, 0f, pw.toFloat(), ph.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
            bmp.recycle()
        }
        doc.writeTo(out); doc.close()
    }
}

fun humanSize(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "${n / 1024} KB"
    n < 1024L * 1024 * 1024 -> String.format(java.util.Locale.UK, "%.1f MB", n / 1048576f)
    else -> String.format(java.util.Locale.UK, "%.2f GB", n / 1073741824f)
}

fun humanDuration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(java.util.Locale.UK, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    else String.format(java.util.Locale.UK, "%d:%02d", s / 60, s % 60)
}
