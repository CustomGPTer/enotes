// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import uk.jj.enotes.crypto.AndroidDeviceKey
import uk.jj.enotes.crypto.DeviceKey
import uk.jj.enotes.crypto.MemoryDeviceKey
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.SettingsStore
import uk.jj.enotes.data.Vault
import uk.jj.enotes.security.ClipboardGuard
import uk.jj.enotes.security.Guard
import java.io.File

class ENotesApp : Application() {
    lateinit var model: AppModel
        private set

    /** True while a file picker or fingerprint prompt is open, so leaving the app briefly does not lock it. */
    @Volatile var holdLock = false
    private var backgroundAt = 0L

    override fun onCreate() {
        super.onCreate()
        instance = this
        Guard.Clock.System.ctx = this
        val device: DeviceKey = if (isRobolectric()) MemoryDeviceKey(testDeviceKey) else AndroidDeviceKey()
        val settings = SettingsStore(getSharedPreferences("settings", Context.MODE_PRIVATE))
        model = AppModel(
            vault = Vault(File(noBackupFilesDir, "vault"), device, if (isRobolectric()) uk.jj.enotes.crypto.KdfParams(1024, 1, 1) else uk.jj.enotes.crypto.KdfParams()),
            guard = Guard(getSharedPreferences("guard", Context.MODE_PRIVATE)),
            settings = settings,
        )
        ClipboardGuard.enabled = settings.value.clearClipboard
        uk.jj.enotes.media.PlainFiles.init(this)
        model.reminders = uk.jj.enotes.system.AndroidReminders(this)
        uk.jj.enotes.system.AndroidReminders.channel(this)
        model.onLocked += { uk.jj.enotes.media.Thumbs.clear(); uk.jj.enotes.media.PlainFiles.clear() }

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                backgroundAt = SystemClock.elapsedRealtime()
                if (!holdLock && settings.value.autoLockSecs == 0) model.lock()
            }
            override fun onStart(owner: LifecycleOwner) {
                // Back from a file picker, share sheet or print screen: don't lock, and stop holding.
                if (holdLock) { holdLock = false; backgroundAt = 0; return }
                val away = SystemClock.elapsedRealtime() - backgroundAt
                if (backgroundAt > 0 && !holdLock && away >= settings.value.autoLockSecs * 1000L) model.lock()
                backgroundAt = 0
            }
        })

        androidx.core.content.ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (settings.value.lockOnScreenOff) model.lock()
            }
        }, IntentFilter(Intent.ACTION_SCREEN_OFF), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    companion object {
        lateinit var instance: ENotesApp
            private set
        val testDeviceKey = ByteArray(32) { 7 }
        private fun isRobolectric() = android.os.Build.FINGERPRINT == "robolectric"
    }
}
