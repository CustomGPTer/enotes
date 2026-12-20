// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Thrown when data cannot be decrypted: wrong key, or the data was changed. */
class BadKeyException(msg: String = "Wrong key or damaged data") : Exception(msg)

/** Argon2id settings. 64 MiB memory, 3 passes, 2 lanes: about half a second on a modern phone. */
data class KdfParams(val memoryKiB: Int = 65536, val iterations: Int = 3, val parallelism: Int = 2)

object Crypto {
    private val rng = SecureRandom()
    private const val VERSION: Byte = 1
    private const val NONCE = 12
    private const val TAG_BITS = 128

    fun random(n: Int): ByteArray = ByteArray(n).also { rng.nextBytes(it) }

    /** Turns a password or recovery code into a 256-bit key with Argon2id. */
    fun argon2id(secret: ByteArray, salt: ByteArray, p: KdfParams): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt)
            .withMemoryAsKB(p.memoryKiB)
            .withIterations(p.iterations)
            .withParallelism(p.parallelism)
            .build()
        val gen = Argon2BytesGenerator()
        gen.init(params)
        val out = ByteArray(32)
        gen.generateBytes(secret, out)
        return out
    }

    /** AES-256-GCM. Output: version(1) | nonce(12) | ciphertext+tag. [aad] binds the data to its slot. */
    fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray? = null): ByteArray {
        require(key.size == 32)
        val nonce = random(NONCE)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        if (aad != null) c.updateAAD(aad)
        val ct = c.doFinal(plain)
        return ByteBuffer.allocate(1 + NONCE + ct.size).put(VERSION).put(nonce).put(ct).array()
    }

    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray? = null): ByteArray {
        if (sealed.size < 1 + NONCE + 16 || sealed[0] != VERSION) throw BadKeyException("Unknown data format")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, sealed, 1, NONCE))
        if (aad != null) c.updateAAD(aad)
        return try {
            c.doFinal(sealed, 1 + NONCE, sealed.size - 1 - NONCE)
        } catch (e: AEADBadTagException) {
            throw BadKeyException()
        }
    }

    /** HKDF-SHA256 (RFC 5869) to give each kind of data its own key. */
    fun hkdf(ikm: ByteArray, info: String, salt: ByteArray = ByteArray(32), len: Int = 32): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArray(len)
        var t = ByteArray(0)
        var pos = 0
        var i = 1
        while (pos < len) {
            mac.update(t); mac.update(info.toByteArray()); mac.update(i.toByte())
            t = mac.doFinal()
            val n = minOf(t.size, len - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n; i++
        }
        wipe(prk)
        return out
    }

    fun wipe(b: ByteArray?) { b?.fill(0) }
    fun wipe(c: CharArray?) { c?.fill('\u0000') }

    /** Encodes a CharArray as UTF-8 without making a String that lingers in memory. */
    fun utf8(chars: CharArray): ByteArray {
        val bb = Charsets.UTF_8.encode(java.nio.CharBuffer.wrap(chars))
        val out = ByteArray(bb.remaining()); bb.get(out)
        if (bb.hasArray()) bb.array().fill(0)
        return out
    }

    private const val B32 = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // no I, O, 0, 1

    /** 24-character recovery code (120 bits) shown as six groups of four. */
    fun newRecoveryCode(): String {
        val sb = StringBuilder()
        repeat(24) { sb.append(B32[rng.nextInt(32)]) }
        return sb.chunked(4).joinToString("-")
    }

    fun normaliseRecoveryCode(s: String): String =
        s.uppercase().filter { it.isLetterOrDigit() }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = java.security.MessageDigest.isEqual(a, b)
}
