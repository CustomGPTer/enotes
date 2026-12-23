// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.crypto

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts files of any size in 64 KiB pieces, each sealed with AES-256-GCM.
 * Every piece is bound to the file's id, its position and whether it is the last one,
 * so pieces cannot be reordered, swapped between files or cut off without detection.
 */
object BlobCrypto {
    private val MAGIC = byteArrayOf('E'.code.toByte(), 'N'.code.toByte(), 'B'.code.toByte(), '1'.code.toByte())
    const val CHUNK = 64 * 1024
    private const val TAG = 16

    private fun cipher(mode: Int, key: ByteArray, base: ByteArray, index: Int, id: ByteArray, last: Boolean): Cipher {
        val nonce = ByteBuffer.allocate(12).put(base).putInt(index).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(ByteBuffer.allocate(id.size + 5).put(id).putInt(index).put(if (last) 1 else 0).array())
        }
    }

    /** Reads [input] to the end and writes the encrypted form to [out]. Returns the plain size. */
    fun encrypt(key: ByteArray, id: String, input: InputStream, out: OutputStream): Long {
        val idb = id.toByteArray()
        val base = Crypto.random(8)
        out.write(MAGIC); out.write(base)
        var buf = ByteArray(CHUNK)
        var next = ByteArray(CHUNK)
        var n = readFull(input, buf)
        var index = 0
        var total = 0L
        while (true) {
            val m = if (n == CHUNK) readFull(input, next) else 0
            val last = m == 0
            out.write(cipher(Cipher.ENCRYPT_MODE, key, base, index, idb, last).doFinal(buf, 0, n))
            total += n
            if (last) break
            val t = buf; buf = next; next = t; n = m; index++
        }
        buf.fill(0); next.fill(0)
        return total
    }

    /**
     * The same format as [encrypt], for content that arrives by being written. Call [finish] once everything
     * has been written: only then is the last piece marked as the last.
     */
    class Sealer(private val key: ByteArray, id: String, private val out: OutputStream) : OutputStream() {
        private val idb = id.toByteArray()
        private val base = Crypto.random(8)
        private val buf = ByteArray(CHUNK)
        private var n = 0
        private var index = 0
        var total = 0L
            private set

        init { out.write(MAGIC); out.write(base) }

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var o = off; var left = len
            while (left > 0) {
                if (n == CHUNK) piece(false) // more is coming, so this one is not the last
                val k = minOf(left, CHUNK - n)
                System.arraycopy(b, o, buf, n, k)
                n += k; o += k; left -= k; total += k
            }
        }

        private fun piece(last: Boolean) {
            out.write(cipher(Cipher.ENCRYPT_MODE, key, base, index, idb, last).doFinal(buf, 0, n))
            n = 0; index++
        }

        fun finish() { piece(true); buf.fill(0); out.flush() }
    }

    /** Decrypts piece by piece into [out]. Throws [BadKeyException] if anything was changed. */
    fun decrypt(key: ByteArray, id: String, input: InputStream, out: OutputStream) {
        val idb = id.toByteArray()
        val d = DataInputStream(input)
        val magic = ByteArray(4)
        try { d.readFully(magic) } catch (e: EOFException) { throw BadKeyException("Empty file") }
        if (!magic.contentEquals(MAGIC)) throw BadKeyException("Unknown file format")
        val base = ByteArray(8); d.readFully(base)
        val size = CHUNK + TAG
        var buf = ByteArray(size); var next = ByteArray(size)
        var n = readFull(d, buf)
        if (n < TAG) throw BadKeyException("Damaged file")
        var index = 0
        while (true) {
            val m = if (n == size) readFull(d, next) else 0
            val last = m == 0
            val plain = try { cipher(Cipher.DECRYPT_MODE, key, base, index, idb, last).doFinal(buf, 0, n) } catch (e: AEADBadTagException) { throw BadKeyException("Damaged or changed file") }
            out.write(plain); plain.fill(0)
            if (last) break
            if (m < TAG) throw BadKeyException("Damaged file")
            val t = buf; buf = next; next = t; n = m; index++
        }
    }

    private fun readFull(input: InputStream, b: ByteArray): Int {
        var off = 0
        while (off < b.size) {
            val r = input.read(b, off, b.size - off)
            if (r < 0) break
            off += r
        }
        return off
    }
}
