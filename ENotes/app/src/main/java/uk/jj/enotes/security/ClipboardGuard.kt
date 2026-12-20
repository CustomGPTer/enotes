// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.security

import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper

/** Clears anything copied out of ENotes after 30 seconds, unless something else was copied since. */
object ClipboardGuard {
    var enabled = true
    private val handler = Handler(Looper.getMainLooper())
    private var token = 0

    fun copiedNow(ctx: Context) {
        if (!enabled) return
        val cm = ctx.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val mine = cm.primaryClip?.getItemAt(0)?.text?.toString()
        val t = ++token
        handler.postDelayed({
            if (t != token) return@postDelayed
            val now = runCatching { cm.primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
            if (now != null && now == mine) runCatching { cm.clearPrimaryClip() }
        }, 30_000)
    }
}
