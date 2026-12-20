// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/**
 * A key that never leaves the phone's security hardware. Every key wrap is sealed with it as well,
 * so copied vault files are useless on another device.
 */
interface DeviceKey {
    fun wrap(plain: ByteArray): ByteArray
    fun unwrap(sealed: ByteArray): ByteArray
    /** "StrongBox security chip", "Secure hardware (TEE)" or "Software". */
    fun protection(): String
    fun delete()
}

object KeystoreNames {
    const val DEVICE = "enotes_device_v1"
    const val BIO = "enotes_bio_v1"
}

private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

private fun genAesKey(alias: String, build: (KeyGenParameterSpec.Builder) -> Unit): SecretKey {
    fun spec(strongBox: Boolean): KeyGenParameterSpec {
        val b = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
        if (strongBox) b.setIsStrongBoxBacked(true)
        build(b)
        return b.build()
    }
    val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    return try {
        kg.init(spec(true)); kg.generateKey()
    } catch (e: StrongBoxUnavailableException) {
        kg.init(spec(false)); kg.generateKey()
    } catch (e: java.security.ProviderException) {
        // Some phones report StrongBox but fail to make keys in it: fall back to the secure area.
        kg.init(spec(false)); kg.generateKey()
    }
}

fun describeProtection(key: SecretKey): String = try {
    val info = SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore").getKeySpec(key, KeyInfo::class.java) as KeyInfo
    if (Build.VERSION.SDK_INT >= 31) {
        when (info.securityLevel) {
            KeyProperties.SECURITY_LEVEL_STRONGBOX -> "StrongBox security chip"
            KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "Secure hardware (TEE)"
            else -> "Software"
        }
    } else {
        @Suppress("DEPRECATION")
        if (info.isInsideSecureHardware) "Secure hardware" else "Software"
    }
} catch (e: Exception) { "Unknown" }

class AndroidDeviceKey : DeviceKey {
    private fun key(): SecretKey {
        val ks = keyStore()
        (ks.getKey(KeystoreNames.DEVICE, null) as? SecretKey)?.let { return it }
        return genAesKey(KeystoreNames.DEVICE) { }
    }

    override fun wrap(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val iv = c.iv
        val ct = c.doFinal(plain)
        return ByteBuffer.allocate(1 + iv.size + ct.size).put(iv.size.toByte()).put(iv).put(ct).array()
    }

    override fun unwrap(sealed: ByteArray): ByteArray {
        val ivLen = sealed[0].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 1, ivLen))
        return try { c.doFinal(sealed, 1 + ivLen, sealed.size - 1 - ivLen) } catch (e: Exception) { throw BadKeyException("Device key mismatch") }
    }

    override fun protection(): String = describeProtection(key())
    override fun delete() { runCatching { keyStore().deleteEntry(KeystoreNames.DEVICE) } }
}

/** Fingerprint key: only usable straight after a successful strong fingerprint check. */
object BioKey {
    fun create(): SecretKey {
        runCatching { keyStore().deleteEntry(KeystoreNames.BIO) }
        return genAesKey(KeystoreNames.BIO) { b ->
            b.setUserAuthenticationRequired(true)
            b.setInvalidatedByBiometricEnrollment(true)
            if (Build.VERSION.SDK_INT >= 30) {
                b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            } else {
                @Suppress("DEPRECATION") b.setUserAuthenticationValidityDurationSeconds(-1)
            }
        }
    }

    fun existing(): SecretKey? = runCatching { keyStore().getKey(KeystoreNames.BIO, null) as? SecretKey }.getOrNull()

    fun encryptCipher(): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, create()) }

    /** Null when the key is gone (fingerprints changed): the user must use the password. */
    fun decryptCipher(iv: ByteArray): Cipher? = try {
        val k = existing() ?: return null
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, iv)) }
    } catch (e: android.security.keystore.KeyPermanentlyInvalidatedException) {
        delete(); null
    } catch (e: Exception) { null }

    fun delete() { runCatching { keyStore().deleteEntry(KeystoreNames.BIO) } }
}

/** For tests and for phones with no keystore at all (very rare): a key held only in memory. */
class MemoryDeviceKey(private val k: ByteArray = Crypto.random(32)) : DeviceKey {
    override fun wrap(plain: ByteArray) = Crypto.seal(k, plain, "device".toByteArray())
    override fun unwrap(sealed: ByteArray) = Crypto.open(k, sealed, "device".toByteArray())
    override fun protection() = label
    override fun delete() { k.fill(0) }
    companion object { var label = "Test key" }
}
