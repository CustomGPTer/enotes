// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows
import org.robolectric.util.ReflectionHelpers
import uk.jj.enotes.crypto.MemoryDeviceKey

/** Makes the test phone look like a real, up-to-date phone with a screen lock and a security chip. */
object RealPhone {
    fun apply() {
        MemoryDeviceKey.label = "StrongBox security chip"
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).setIsDeviceSecure(true)
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SECURITY_PATCH", "2026-11-01")
    }
}
