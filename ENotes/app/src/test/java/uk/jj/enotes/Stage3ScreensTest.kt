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
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.enotes.data.Markdown
import uk.jj.enotes.data.Note
import uk.jj.enotes.data.RichDoc
import uk.jj.enotes.data.SpanRec
import uk.jj.enotes.data.ThemeMode
import uk.jj.enotes.ui.DebugNav
import uk.jj.enotes.ui.Route

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class Stage3ScreensTest {
    init { MainActivity.openingOff = true }
    @get:Rule val rule = createEmptyComposeRule()
    @org.junit.Before fun realPhone() = RealPhone.apply()
    private val app get() = ApplicationProvider.getApplicationContext<ENotesApp>()
    private val model get() = app.model
    private fun shot(name: String) = rule.onRoot().captureRoboImage("build/shots/$name.png")
    private fun idle() { rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle() }

    private fun seed(): String = runBlocking {
        model.createVault("Correct horse 9".toCharArray(), "password")
        val van = Note(title = "Van service", doc = Markdown.toDoc("MOT due 14 Dec\n- [ ] Tyres front pair\n- [ ] Wipers"))
        model.upsert(van)
        val md = "## This weekend\n- [x] Car wash\n- [ ] Sort the [[Van service]]\n- [ ] Call Mum about Sunday\n\n**Budget:** £150\n> Keep Saturday morning free"
        val doc = Markdown.toDoc(md).let { d -> d.copy(spans = d.spans.map { if (it.k == "lnk") it.copy(v = van.id) else it }) }
        val n = Note(title = "Weekend plans", doc = doc, reminderAt = System.currentTimeMillis() + 26 * 3_600_000L, repeat = 2, tags = listOf("home"))
        model.upsert(n)
        // Two earlier versions.
        model.upsert(n.copy(doc = RichDoc("First draft of the weekend")))
        model.upsert(model.note(n.id)!!.copy(doc = doc))
        model.upsert(Note(title = "Shopping", doc = RichDoc("Milk\nBread", listOf(SpanRec("chk", 0, 5), SpanRec("chk", 5, 10)))))
        Thread.sleep(400)
        n.id
    }

    @Test fun stage3Screens() {
        val id = seed()
        model.settings.update { it.copy(theme = ThemeMode.Light, lastBackup = System.currentTimeMillis() - 3 * 86_400_000L) }
        ActivityScenario.launch(MainActivity::class.java).use {
            idle()
            rule.onNodeWithContentDescription("New from a template").performClick(); idle(); shot("30_templates")
            Espresso.back(); idle()
            rule.onNodeWithText("Weekend plans").performClick(); idle(); shot("31_note_with_link_and_reminder")
            rule.onNodeWithContentDescription("Reading mode").performClick(); idle(); shot("32_reading_mode")
            rule.onNodeWithContentDescription("Edit").performClick(); idle()
            rule.onNodeWithContentDescription("More").performClick(); idle(); shot("33_note_menu")
            rule.onNodeWithText("Change reminder").performClick(); idle(); shot("34_reminder")
            rule.onNodeWithText("Cancel").performClick(); idle()
            DebugNav.push?.invoke(Route.Versions(id)); idle(); shot("35_versions")
            DebugNav.push?.invoke(Route.Security); idle(); shot("36_security_check")
            DebugNav.push?.invoke(Route.Import); idle(); shot("37_import")
            DebugNav.push?.invoke(Route.Help); idle(); shot("38_help")
            DebugNav.push?.invoke(Route.Settings); idle()
            rule.onNodeWithText("Name and icon on your phone").performScrollTo().performClick(); idle(); shot("38_app_name_icon")
        }
    }

    @Test fun drawerSmartFolders() {
        seed()
        model.settings.update { it.copy(theme = ThemeMode.Dark) }
        ActivityScenario.launch(MainActivity::class.java).use {
            idle()
            rule.onNodeWithContentDescription("Folders and menu").performClick(); idle()
            rule.onNodeWithText("SMART FOLDERS").performScrollTo(); idle(); shot("39_drawer_smart_folders")
        }
    }

    private object Espresso { fun back() { androidx.test.espresso.Espresso.pressBack() } }
}
