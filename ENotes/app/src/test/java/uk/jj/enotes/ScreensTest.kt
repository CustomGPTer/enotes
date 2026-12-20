// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.HomeView
import uk.jj.enotes.data.LockState
import uk.jj.enotes.data.Note
import uk.jj.enotes.data.RichDoc
import uk.jj.enotes.data.SpanRec
import uk.jj.enotes.data.ThemeMode

/** Opens every main screen in a simulated phone and saves a picture of it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class ScreensTest {
    init { MainActivity.openingOff = true }
    @get:Rule val rule = createEmptyComposeRule()
    @org.junit.Before fun realPhone() = RealPhone.apply()
    private val app get() = ApplicationProvider.getApplicationContext<ENotesApp>()
    private val model: AppModel get() = app.model
    private fun shot(name: String) = rule.onRoot().captureRoboImage("build/shots/$name.png")

    private fun seed() = runBlocking {
        model.createVault("Correct horse 9".toCharArray(), "password")
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val work = model.addFolder("Work", null, 0xFF3D6BFF.toInt())
        val site = model.addFolder("Site diary", work.id, 0xFF0FA3B1.toInt())
        val home = model.addFolder("Home", null, 0xFF2BAA5C.toInt())
        val priv = model.addFolder("Private", null, 0xFF8E5CF7.toInt())
        model.editFolder(priv.copy(locked = true))
        fun n(title: String, text: String, spans: List<SpanRec> = emptyList(), ago: Long, folder: String? = null, tags: List<String> = emptyList(),
              pinned: Boolean = false, fav: Boolean = false, colour: Int = 0, locked: Boolean = false) =
            model.upsert(Note(title = title, doc = RichDoc(text, spans), folderId = folder, tags = tags, pinned = pinned, favourite = fav, colour = colour,
                locked = locked, created = now - ago - day, modified = now - ago))
        n("Shopping", "Toilet roll\nHam\nBread\nJuice\nMaris Piper potatoes\nMilk",
            listOf(SpanRec("chk", 0, 12), SpanRec("chkd", 12, 16), SpanRec("chkd", 16, 22), SpanRec("chk", 22, 28), SpanRec("chk", 28, 49), SpanRec("chk", 49, 53)),
            ago = 2 * 3600_000L, folder = home.id, tags = listOf("home"), pinned = true)
        n("Tuesday pour", "Pour base slab 08:00\nPump booked, 2 x 8 m³\nCheck shutter ties before\nCube tests: 6 off", listOf(SpanRec("b", 0, 14), SpanRec("bul", 21, 43), SpanRec("bul", 43, 69), SpanRec("bul", 69, 86)),
            ago = 5 * 3600_000L, folder = site.id, tags = listOf("work"))
        n("Wi-Fi and alarm codes", "Router: ********\nAlarm: ****", ago = day + 3600_000L, locked = true, fav = true)
        n("Weekend", "Car wash\nCollect parcel\nCall Mum about Sunday", listOf(SpanRec("num", 0, 9, 1), SpanRec("num", 9, 24, 2), SpanRec("num", 24, 45, 3)),
            ago = 2 * day, colour = 0xFFFFE08A.toInt())
        n("Ideas", "Narrow card on the timesheet section\nQuick guide links on every page\nDark mode for the yard tablet", ago = 3 * day, tags = listOf("ideas"), fav = true, colour = 0xFFB8E0D2.toInt())
        n("Van service", "MOT due 14 Dec\nTyres front pair\nWipers", ago = 6 * day, folder = home.id)
        n("Toolbox talk notes", "Winter working\nGritting routes\nLighting on walkways\nWelfare heaters checked weekly", listOf(SpanRec("h2", 0, 15)), ago = 12 * day, folder = work.id, tags = listOf("work"))
        n("Bank letters", "Reply by end of month", ago = 20 * day, folder = priv.id)
        n("Books to read", "The Martian\nProject Hail Mary\nAtomic Habits", listOf(SpanRec("chkd", 0, 12), SpanRec("chk", 12, 30), SpanRec("chk", 30, 43)), ago = 40 * day, tags = listOf("ideas"))
        n("Garden", "Fence panels x4\nTrellis by the shed", ago = 70 * day, folder = home.id)
        Thread.sleep(300)
    }

    @Test fun setupScreens() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle(); shot("01_welcome")
            rule.onNodeWithText("Get started").performClick(); rule.waitForIdle(); shot("02_before_you_start")
        }
    }

    @Test fun lockScreen() {
        seed(); model.lock()
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle(); shot("03_locked")
        }
    }

    @Test fun mainScreensLight() {
        seed()
        model.settings.update { it.copy(theme = ThemeMode.Light) }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle(); shot("04_home_grid_light")
            rule.onNodeWithContentDescription("Folders and menu").performClick(); rule.waitForIdle(); shot("06_drawer")
            rule.onNodeWithText("Home").performClick(); rule.waitForIdle(); shot("06b_folder_home")
            rule.onNodeWithText("Shopping").performClick(); rule.waitForIdle(); shot("07_editor_checklist")
            rule.onNodeWithContentDescription("Back").performClick(); rule.waitForIdle()
            rule.onNodeWithContentDescription("Folders and menu").performClick(); rule.waitForIdle()
            rule.onNodeWithText("Work").performClick(); rule.waitForIdle()
            rule.onNodeWithText("Tuesday pour").performClick(); rule.waitForIdle(); shot("08_editor_formatting")
            rule.onNodeWithContentDescription("Back").performClick(); rule.waitForIdle()
            rule.onNodeWithContentDescription("Search").performClick(); rule.waitForIdle(); shot("09_search_empty")
        }
    }

    @Test fun mainScreensDark() {
        seed()
        model.settings.update { it.copy(theme = ThemeMode.Dark) }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle(); shot("05_home_grid_dark")
            model.settings.update { it.copy(homeView = HomeView.List) }; rule.waitForIdle(); shot("10_home_list_dark")
            rule.onNodeWithContentDescription("Folders and menu").performClick(); rule.waitForIdle()
            rule.onNodeWithContentDescription("Settings").performClick(); rule.waitForIdle(); shot("11_settings_dark")
            rule.onNodeWithText("How your notes are protected").performScrollTo().performClick(); rule.waitForIdle(); shot("12_encryption_dark")
        }
    }

    @Test fun binAndAmoled() {
        seed()
        model.moveToBin(listOf(model.notes.value.first { it.title == "Garden" }.id))
        model.settings.update { it.copy(theme = ThemeMode.Amoled, accent = 0xFF0FA3B1.toInt()) }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle(); shot("13_home_amoled_teal")
            assertEquals(LockState.Unlocked, model.lockState.value)
        }
    }

    @Test fun lockProtectionScreens() {
        seed()
        model.settings.update { it.copy(theme = ThemeMode.Light) }
        model.lock()
        runBlocking { model.unlockWithPassword("Blue van".toCharArray()); model.unlockWithPassword("123456".toCharArray()) }
        model.vault.addPhotoToTry(null, "Password", tryPhoto())
        runBlocking { model.unlockWithPassword("Correct horse 9".toCharArray()) }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle(); shot("20_home_tries_banner")
            rule.onNodeWithText("3 wrong tries since you last looked").performClick(); rule.waitForIdle(); shot("21_wrong_tries")
            rule.onNodeWithContentDescription("Back").performClick(); rule.waitForIdle()
            rule.onNodeWithContentDescription("Folders and menu").performClick(); rule.waitForIdle()
            rule.onNodeWithContentDescription("Settings").performClick(); rule.waitForIdle()
            rule.onNodeWithText("Lock when shaken").performScrollTo(); rule.waitForIdle(); shot("22_settings_security")
        }
    }

    @Test fun setupExtraProtectionStep() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle()
            rule.onNodeWithText("Get started").performClick(); rule.waitForIdle()
            listOf("forget my password", "Uninstalling ENotes", "encrypted backup file", "A backup opens").forEach {
                rule.onNodeWithText(it, substring = true).performClick()
            }
            rule.onNodeWithText("Continue").performClick(); rule.waitForIdle(); shot("23_setup_unlock_choice")
            rule.onNodeWithText("Continue").performClick(); rule.waitForIdle()
            rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction())[0].performTextInput("Blue van at 6 on Fridays")
            rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction())[1].performTextInput("Blue van at 6 on Fridays")
            rule.onNodeWithText("Create my notebook").performClick()
            rule.waitUntil(20_000) { runCatching { rule.onNodeWithText("I have written my recovery code down").assertExists(); true }.getOrDefault(false) }
            rule.onNodeWithText("I have written my recovery code down").performClick()
            rule.onNodeWithText("Continue").performClick(); rule.waitForIdle()
            runCatching { rule.onNodeWithText("Not now").performClick(); rule.waitForIdle() }
            shot("24_setup_extra_protection")
            rule.onNodeWithText("Lock when turned face down").performClick(); rule.waitForIdle()
            assertEquals(true, model.settings.value.lockFaceDown)
            rule.onNodeWithText("Continue").performClick(); rule.waitForIdle(); shot("25_setup_done")
        }
    }

    /** A plain stand-in picture for the wrong-try photo in screenshots. */
    private fun tryPhoto(): ByteArray {
        val b = android.graphics.Bitmap.createBitmap(240, 320, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(b)
        cv.drawColor(0xFF4A5568.toInt())
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFCBD5E0.toInt() }
        cv.drawCircle(120f, 130f, 55f, p); cv.drawOval(40f, 210f, 200f, 380f, p)
        return java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }
}
