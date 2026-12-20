// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import uk.jj.enotes.BuildConfig
import java.security.MessageDigest

/** Checks this copy of ENotes was signed with the real ENotes key. */
object Integrity {
    fun signerSha256(ctx: Context): String? = runCatching {
        val pm = ctx.packageManager
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION") pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        val d = MessageDigest.getInstance("SHA-256").digest(sigs!!.first().toByteArray())
        d.joinToString(":") { "%02X".format(it) }
    }.getOrNull()

    /** true = genuine, false = signed by someone else, null = could not check (debug builds). */
    fun genuine(ctx: Context): Boolean? {
        val expected = BuildConfig.CERT_SHA256
        if (expected.isBlank()) return null
        val actual = signerSha256(ctx) ?: return null
        return actual.equals(expected, ignoreCase = true)
    }
}
