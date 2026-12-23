// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.system

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import uk.jj.enotes.MainActivity
import uk.jj.enotes.R
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.ReminderScheduler

const val ACTION_OPEN_NOTE = "uk.jj.enotes.OPEN_NOTE"
const val ACTION_NEW = "uk.jj.enotes.NEW"
const val EXTRA_ID = "id"
const val EXTRA_KIND = "kind"

/**
 * Reminder alarms. Only the note's random id, the time and the repeat setting are stored outside the
 * encryption, so the alarm can go off while ENotes is locked. The notification never shows the note.
 */
class AndroidReminders(private val ctx: Context) : ReminderScheduler {
    private val prefs = ctx.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private val am = ctx.getSystemService(AlarmManager::class.java)

    private fun pi(id: String) = PendingIntent.getBroadcast(ctx, id.hashCode(),
        Intent(ctx, ReminderReceiver::class.java).putExtra(EXTRA_ID, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    override fun schedule(noteId: String, at: Long, repeat: Int) {
        // Never in the past: a reminder with no alarm would look set but never go off.
        val next = if (at <= System.currentTimeMillis()) AppModel.nextRepeat(at, repeat) else at
        if (next == null) { cancel(noteId); return }
        prefs.edit().putString(noteId, "$next|$repeat|$LIVE").apply()
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi(noteId))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi(noteId))
    }

    override fun cancel(noteId: String) {
        prefs.edit().remove(noteId).apply()
        am.cancel(pi(noteId))
    }

    override fun cancelAll() {
        prefs.all.keys.forEach { am.cancel(pi(it)); runCatching { NotificationManagerCompat.from(ctx).cancel(it.hashCode()) } }
        prefs.edit().clear().apply()
    }

    /** After a restart. Anything that should have gone off while the phone was off is shown now. */
    fun rescheduleAll() = prefs.all.forEach { (id, v) ->
        val parts = (v as? String)?.split('|') ?: return@forEach
        val at = parts[0].toLongOrNull() ?: return@forEach
        val repeat = parts.getOrNull(1)?.toIntOrNull() ?: 0
        // Entries from 1.2 have no mark, and may already have been shown.
        if (at <= System.currentTimeMillis() && parts.getOrNull(2) == LIVE) notify(ctx, id)
        schedule(id, at, repeat)
    }

    /** Called when an alarm goes off. */
    fun fired(id: String) {
        val parts = prefs.getString(id, null)?.split('|') ?: return
        val at = parts[0].toLongOrNull() ?: return
        schedule(id, at, parts.getOrNull(1)?.toIntOrNull() ?: 0)
        notify(ctx, id)
    }

    companion object {
        private const val LIVE = "live"

        /** False if the phone will not show ENotes' reminders, whatever is set on a note. */
        fun canNotify(ctx: Context): Boolean = NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
            ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

        fun notificationSettings(ctx: Context): Intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        const val CHANNEL = "reminders"

        fun channel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null)
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Note reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Reminders you set on notes. They never show what the note says."
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
                })
        }

        fun notify(ctx: Context, id: String) {
            channel(ctx)
            val open = PendingIntent.getActivity(ctx, id.hashCode(),
                Intent(ctx, MainActivity::class.java).setAction(ACTION_OPEN_NOTE).putExtra(EXTRA_ID, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_note)
                .setContentTitle("ENotes reminder")
                .setContentText("You set a reminder on a note. Tap to open it.")
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            runCatching { NotificationManagerCompat.from(ctx).notify(id.hashCode(), n) }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        AndroidReminders(ctx).fired(id)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) AndroidReminders(ctx).rescheduleAll()
    }
}

private fun openIntent(ctx: Context, kind: String) = Intent(ctx, MainActivity::class.java).setAction(ACTION_NEW).putExtra(EXTRA_KIND, kind)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

/** Home-screen buttons. They only open ENotes; the widget never shows any note. */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val v = RemoteViews(ctx.packageName, R.layout.widget_quick)
            listOf(R.id.w_note to "blank", R.id.w_check to "checklist", R.id.w_voice to "voice", R.id.w_scan to "scan", R.id.w_photo to "photo").forEachIndexed { i, (view, kind) ->
                v.setOnClickPendingIntent(view, PendingIntent.getActivity(ctx, 100 + i, openIntent(ctx, kind), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            mgr.updateAppWidget(id, v)
        }
    }
}

/** Quick-settings tile: tap to start a new note. */
class NewNoteTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = android.service.quicksettings.Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        val i = openIntent(this, "blank")
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 200, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
    }
}

/** Launcher names and icons. Each is an alias of the same app; only one is shown at a time. */
data class AppLook(val key: String, val label: String, val icon: Int)

object AppLooks {
    val all = listOf(
        AppLook("Default", "ENotes", R.mipmap.ic_launcher),
        AppLook("Notes", "Notes", R.mipmap.ic_alias_notes),
        AppLook("Notepad", "Notepad", R.mipmap.ic_alias_notepad),
        AppLook("Memo", "Memo", R.mipmap.ic_alias_memo),
        AppLook("Lists", "Lists", R.mipmap.ic_alias_lists),
        AppLook("Journal", "Journal", R.mipmap.ic_alias_journal),
    )

    private fun component(ctx: Context, key: String) = ComponentName(ctx, "uk.jj.enotes.Launcher$key")

    fun current(ctx: Context): String = all.firstOrNull {
        ctx.packageManager.getComponentEnabledSetting(component(ctx, it.key)).let { s ->
            s == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || (s == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && it.key == "Default")
        }
    }?.key ?: "Default"

    fun apply(ctx: Context, key: String) {
        val pm = ctx.packageManager
        // Turn the new one on first so there is never a moment with no icon.
        pm.setComponentEnabledSetting(component(ctx, key), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        all.filter { it.key != key }.forEach { pm.setComponentEnabledSetting(component(ctx, it.key), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP) }
    }
}
