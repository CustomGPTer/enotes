// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.data

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode(val label: String) { System("Follow phone"), Light("Light"), Dark("Dark"), Amoled("AMOLED black") }
enum class HomeView(val label: String) { Grid("Grid"), List("List"), Compact("Compact") }
enum class SortBy(val label: String) { Modified("Date edited"), Created("Date created"), Title("Title") }

/** Accent colours offered in Settings. Deep blue is the default. */
val ACCENTS = listOf(
    "Deep blue" to 0xFF3D6BFF, "Teal" to 0xFF0FA3B1, "Green" to 0xFF2BAA5C, "Violet" to 0xFF8E5CF7,
    "Pink" to 0xFFE0559B, "Amber" to 0xFFF08A24, "Red" to 0xFFE5484D, "Graphite" to 0xFF5B6472,
).map { it.first to it.second.toInt() }

/** Auto-lock choices in seconds (0 = as soon as you leave the app). */
val AUTO_LOCK = listOf(0 to "Immediately", 30 to "After 30 seconds", 60 to "After 1 minute", 300 to "After 5 minutes", 900 to "After 15 minutes")

/**
 * Settings. None of these reveal anything about your notes, so they live in normal app storage
 * (which Android backup is barred from copying).
 */
data class Settings(
    val theme: ThemeMode = ThemeMode.System,
    val accent: Int = ACCENTS[0].second,
    val homeView: HomeView = HomeView.Grid,
    val sortBy: SortBy = SortBy.Modified,
    val autoLockSecs: Int = 30,
    val lockOnScreenOff: Boolean = true,
    val wipeAfterFails: Boolean = false,
    val privateKeyboard: Boolean = true,
    val blockScreenshots: Boolean = true,
    val clearClipboard: Boolean = true,
    val recentSearches: Boolean = true,
    val bioEnabled: Boolean = false,
    val previewLines: Int = 6,
    val lastBackup: Long = 0,
    /** Front-camera photo on a wrong try. Off until the user turns it on. */
    val tryPhoto: Boolean = false,
    val lockFaceDown: Boolean = false,
    val lockShake: Boolean = false,
    /** How many wrong tries the user has already been shown, so new ones can be pointed out. */
    val seenTries: Int = 0,
    /** When each of those tries happened, so new ones are still noticed once the log is full. */
    val seenTryTimes: Set<Long> = emptySet(),
    /** A new recovery code was made but never confirmed as written down. */
    val codeUnseen: Boolean = false,
    /** Show the titles you typed on notes that are still locked. */
    val lockedTitles: Boolean = false,
)

class SettingsStore(private val p: SharedPreferences) {
    private val _flow = MutableStateFlow(read())
    val flow: StateFlow<Settings> = _flow
    val value get() = _flow.value

    private fun read() = Settings(
        theme = runCatching { ThemeMode.valueOf(p.getString("theme", null)!!) }.getOrDefault(ThemeMode.System),
        accent = p.getInt("accent", ACCENTS[0].second),
        homeView = runCatching { HomeView.valueOf(p.getString("homeView", null)!!) }.getOrDefault(HomeView.Grid),
        sortBy = runCatching { SortBy.valueOf(p.getString("sortBy", null)!!) }.getOrDefault(SortBy.Modified),
        autoLockSecs = p.getInt("autoLock", 30),
        lockOnScreenOff = p.getBoolean("lockScreenOff", true),
        wipeAfterFails = p.getBoolean("wipe", false),
        privateKeyboard = p.getBoolean("privKb", true),
        blockScreenshots = p.getBoolean("noShots", true),
        clearClipboard = p.getBoolean("clip", true),
        recentSearches = p.getBoolean("recent", true),
        bioEnabled = p.getBoolean("bio", false),
        previewLines = p.getInt("previewLines", 6),
        lastBackup = p.getLong("lastBackup", 0),
        tryPhoto = p.getBoolean("tryPhoto", false),
        lockFaceDown = p.getBoolean("lockFaceDown", false),
        lockShake = p.getBoolean("lockShake", false),
        seenTries = p.getInt("seenTries", 0),
        seenTryTimes = p.getString("seenTryTimes", null)?.split(',')?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet(),
        codeUnseen = p.getBoolean("codeUnseen", false),
        lockedTitles = p.getBoolean("lockedTitles", false),
    )

    fun update(f: (Settings) -> Settings) {
        val s = f(_flow.value)
        p.edit()
            .putString("theme", s.theme.name).putInt("accent", s.accent).putString("homeView", s.homeView.name)
            .putString("sortBy", s.sortBy.name).putInt("autoLock", s.autoLockSecs).putBoolean("lockScreenOff", s.lockOnScreenOff)
            .putBoolean("wipe", s.wipeAfterFails).putBoolean("privKb", s.privateKeyboard).putBoolean("noShots", s.blockScreenshots)
            .putBoolean("clip", s.clearClipboard).putBoolean("recent", s.recentSearches).putBoolean("bio", s.bioEnabled)
            .putInt("previewLines", s.previewLines).putLong("lastBackup", s.lastBackup)
            .putBoolean("tryPhoto", s.tryPhoto).putBoolean("lockFaceDown", s.lockFaceDown).putBoolean("lockShake", s.lockShake).putInt("seenTries", s.seenTries)
            .putString("seenTryTimes", s.seenTryTimes.joinToString(",")).putBoolean("codeUnseen", s.codeUnseen).putBoolean("lockedTitles", s.lockedTitles)
            .apply()
        _flow.value = s
    }

    fun clear() { p.edit().clear().apply(); _flow.value = Settings() }
}
