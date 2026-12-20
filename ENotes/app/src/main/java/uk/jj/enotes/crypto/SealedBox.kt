// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.crypto

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters

/**
 * Lets ENotes write something while it is locked that only the unlocked app can read: the wrong-try log.
 * Anyone can lock a box with the public key, but only the private key, kept inside the encryption, opens it.
 * X25519 key agreement with a fresh one-off key for every box, HKDF-SHA256, then AES-256-GCM.
 */
object SealedBox {
    private const val INFO = "enotes/tries/v1"

    /** Returns (public key, private key), 32 bytes each. */
    fun newKeyPair(): Pair<ByteArray, ByteArray> {
        val priv = X25519PrivateKeyParameters(java.security.SecureRandom())
        return priv.generatePublicKey().encoded to priv.encoded
    }

    fun seal(pub: ByteArray, plain: ByteArray): ByteArray {
        val eph = X25519PrivateKeyParameters(java.security.SecureRandom())
        val ephPub = eph.generatePublicKey().encoded
        val key = derive(eph, pub, ephPub)
        try { return ephPub + Crypto.seal(key, plain, pub) } finally { Crypto.wipe(key) }
    }

    /** Returns null if the box was not made for this key or has been changed. */
    fun open(priv: ByteArray, pub: ByteArray, box: ByteArray): ByteArray? {
        if (box.size < 32 + 28) return null
        val ephPub = box.copyOfRange(0, 32)
        val key = derive(X25519PrivateKeyParameters(priv, 0), ephPub, ephPub)
        return try { Crypto.open(key, box.copyOfRange(32, box.size), pub) } catch (e: Exception) { null } finally { Crypto.wipe(key) }
    }

    private fun derive(mine: X25519PrivateKeyParameters, theirPub: ByteArray, ephPub: ByteArray): ByteArray {
        val shared = ByteArray(32)
        X25519Agreement().apply { init(mine) }.calculateAgreement(X25519PublicKeyParameters(theirPub, 0), shared, 0)
        try { return Crypto.hkdf(shared + ephPub, INFO) } finally { Crypto.wipe(shared) }
    }
}
