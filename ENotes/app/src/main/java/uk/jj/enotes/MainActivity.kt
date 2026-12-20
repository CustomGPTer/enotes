// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import uk.jj.enotes.ui.App

class MainActivity : FragmentActivity() {
    companion object { @JvmStatic var openingOff = false }

    private var resumed = false
    private val motion by lazy { uk.jj.enotes.security.MotionLock(this) { (application as ENotesApp).model.lock() } }

    private fun updateMotion() {
        val model = (application as ENotesApp).model
        val s = model.settings.value
        motion.update(resumed && model.lockState.value == uk.jj.enotes.data.LockState.Unlocked, s.lockFaceDown, s.lockShake)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        (application as ENotesApp).model.tryCamera = { cb -> uk.jj.enotes.security.TryCamera.capture(this, this, cb) }
        updateMotion()
    }

    override fun onPause() {
        resumed = false
        (application as ENotesApp).model.tryCamera = null
        updateMotion()
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = (application as ENotesApp).model
        lifecycleScope.launch {
            model.settings.flow.collect { s ->
                if (s.blockScreenshots) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!s.blockScreenshots)
                uk.jj.enotes.security.ClipboardGuard.enabled = s.clearClipboard
                updateMotion()
            }
        }
        lifecycleScope.launch { model.lockState.collect { updateMotion() } }
        handle(intent)
        val firstStart = savedInstanceState == null && !openingOff &&
            uk.jj.enotes.system.AppLooks.current(this) == "Default"
        setContent {
            var opening by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(firstStart) }
            App(model, this, opening = opening, onOpeningDone = { opening = false })
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Reminders, the widget, the quick tile and Share all arrive here; the work waits until ENotes is unlocked. */
    private fun handle(i: android.content.Intent?) {
        i ?: return
        val model = (application as ENotesApp).model
        val action: uk.jj.enotes.data.PendingAction? = when (i.action) {
            uk.jj.enotes.system.ACTION_OPEN_NOTE -> i.getStringExtra(uk.jj.enotes.system.EXTRA_ID)?.let { uk.jj.enotes.data.PendingAction.OpenNote(it) }
            uk.jj.enotes.system.ACTION_NEW -> uk.jj.enotes.data.PendingAction.NewNote(i.getStringExtra(uk.jj.enotes.system.EXTRA_KIND) ?: "blank")
            android.content.Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val uri = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java) else i.getParcelableExtra(android.content.Intent.EXTRA_STREAM)
                uk.jj.enotes.data.PendingAction.Share(i.getStringExtra(android.content.Intent.EXTRA_SUBJECT), i.getStringExtra(android.content.Intent.EXTRA_TEXT), listOfNotNull(uri))
            }
            android.content.Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val uris = if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java) else i.getParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM)
                uk.jj.enotes.data.PendingAction.Share(i.getStringExtra(android.content.Intent.EXTRA_SUBJECT), null, uris?.toList() ?: emptyList())
            }
            else -> null
        }
        if (action != null) { model.pending.value = action; i.action = null }
    }
}
