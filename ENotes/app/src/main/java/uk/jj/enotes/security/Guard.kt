// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.security

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings

/** Counts wrong unlock attempts and makes the wait grow each time. */
class Guard(private val prefs: SharedPreferences, private val clock: Clock = Clock.System) {

    interface Clock {
        fun elapsed(): Long
        fun wall(): Long
        fun bootCount(): Int
        object System : Clock {
            lateinit var ctx: Context
            override fun elapsed() = SystemClock.elapsedRealtime()
            override fun wall() = java.lang.System.currentTimeMillis()
            override fun bootCount() = if (::ctx.isInitialized)
                Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0) else 0
        }
    }

    val failures: Int get() = prefs.getInt(K_FAILS, 0)

    /** Milliseconds the user must wait before trying again (0 = can try now). */
    fun waitRemaining(): Long {
        val dur = prefs.getLong(K_LOCK_DUR, 0)
        if (dur <= 0) return 0
        val sameBoot = prefs.getInt(K_LOCK_BOOT, -1) == clock.bootCount()
        val start = if (sameBoot) prefs.getLong(K_LOCK_START, 0) else {
            // Phone restarted while waiting: the full wait starts again from now.
            prefs.edit().putInt(K_LOCK_BOOT, clock.bootCount()).putLong(K_LOCK_START, clock.elapsed()).apply()
            clock.elapsed()
        }
        return (start + dur - clock.elapsed()).coerceAtLeast(0)
    }

    /** Records a wrong attempt. Returns true when the vault should be wiped. */
    fun recordFailure(wipeEnabled: Boolean): Boolean {
        val n = failures + 1
        val e = prefs.edit().putInt(K_FAILS, n)
        val d = delayFor(n)
        if (d > 0) e.putLong(K_LOCK_DUR, d).putLong(K_LOCK_START, clock.elapsed()).putInt(K_LOCK_BOOT, clock.bootCount())
        e.apply()
        return wipeEnabled && n >= WIPE_AFTER
    }

    fun recordSuccess(byPassword: Boolean) {
        val e = prefs.edit().putInt(K_FAILS, 0).putLong(K_LOCK_DUR, 0)
        if (byPassword) e.putLong(K_LAST_PW_WALL, clock.wall()).putInt(K_LAST_PW_BOOT, clock.bootCount())
        e.apply()
    }

    /** Fingerprint is allowed only if the password was used since the last restart and within 72 hours. */
    fun fingerprintAllowed(): Boolean {
        val last = prefs.getLong(K_LAST_PW_WALL, 0)
        if (last == 0L) return false
        if (prefs.getInt(K_LAST_PW_BOOT, -1) != clock.bootCount()) return false
        val age = clock.wall() - last
        return age in 0..PASSWORD_EVERY_MS
    }

    fun whyPasswordNeeded(): String = when {
        prefs.getLong(K_LAST_PW_WALL, 0) == 0L -> "Enter your password once to turn fingerprint on."
        prefs.getInt(K_LAST_PW_BOOT, -1) != clock.bootCount() -> "Your phone restarted, so ENotes needs your password once."
        else -> "It has been 72 hours, so ENotes needs your password once."
    }

    fun reset() = prefs.edit().clear().apply()

    companion object {
        const val WIPE_AFTER = 10
        const val PASSWORD_EVERY_MS = 72L * 3600 * 1000
        private const val K_FAILS = "fails"
        private const val K_LOCK_DUR = "lock_dur"
        private const val K_LOCK_START = "lock_start"
        private const val K_LOCK_BOOT = "lock_boot"
        private const val K_LAST_PW_WALL = "last_pw_wall"
        private const val K_LAST_PW_BOOT = "last_pw_boot"

        /** The same waits as LockBox: free for 3 tries, then 30 s, 1 min, 5 min, 15 min, 30 min, 1 hour, then 3 hours each. */
        fun delayFor(n: Int): Long = when {
            n <= 3 -> 0
            n == 4 -> 30_000
            n == 5 -> 60_000
            n == 6 -> 5 * 60_000
            n == 7 -> 15 * 60_000
            n == 8 -> 30 * 60_000
            n == 9 -> 60 * 60_000
            else -> 3 * 60 * 60_000
        }
    }
}
