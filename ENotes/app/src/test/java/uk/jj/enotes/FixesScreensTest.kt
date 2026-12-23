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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import uk.jj.enotes.data.AttKind
import uk.jj.enotes.data.Attachment
import uk.jj.enotes.data.LockState
import uk.jj.enotes.data.PendingAction
import uk.jj.enotes.data.SortBy
import uk.jj.enotes.editor.RichEditText

/** The same faults as FixesTest, checked on the real screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class FixesScreensTest {
    init { MainActivity.openingOff = true }
    @get:Rule val rule = createEmptyComposeRule()
    @org.junit.Before fun realPhone() = RealPhone.apply()
    private val app get() = ApplicationProvider.getApplicationContext<ENotesApp>()
    private val model get() = app.model
    private fun shot(name: String) = rule.onRoot().captureRoboImage("build/shots/$name.png")
    private fun idle() { repeat(3) { rule.waitForIdle(); Thread.sleep(250) }; rule.waitForIdle() }
    private fun vault() = runBlocking { model.createVault("Correct horse 9".toCharArray(), "password"); model.settings.update { it.copy(theme = ThemeMode.Light) } }
    private fun gone(text: String) = assertTrue("\"$text\" is on screen", rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty())

    private fun editor(a: MainActivity): RichEditText? {
        fun find(v: android.view.View): RichEditText? = when (v) { is RichEditText -> v; is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }; else -> null }
        return find(a.window.decorView)
    }

    @Test fun lockedNotesStayHiddenEverywhere() {
        vault()
        model.upsert(Note(doc = RichDoc("Alarm code 7714"), locked = true, tags = listOf("alarmtag")))
        model.upsert(Note(title = "Shed key", locked = true)); model.upsert(Note(title = "Open one", tags = listOf("fine")))
        ActivityScenario.launch(MainActivity::class.java).use {
            idle(); shot("40_locked_grid"); gone("7714"); gone("Shed")
            model.settings.update { it.copy(homeView = uk.jj.enotes.data.HomeView.List, sortBy = SortBy.Title) }; idle(); shot("41_locked_list"); gone("7714"); gone("alarmtag")
            rule.onNodeWithContentDescription("Folders and menu").performClick(); idle(); gone("alarmtag"); rule.onNodeWithText("#fine").assertExists()
        }
    }

    @Test fun whatIsAddedToAnOpenNoteShowsAndTypingSurvives() {
        vault(); val n = Note(title = "Open", doc = RichDoc("Milk")); model.upsert(n)
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            idle(); rule.onNodeWithText("Open").performClick(); idle()
            s.onActivity { a -> editor(a)!!.run { setSelection(text.length); text.append(" and eggs") } }
            s.onActivity { model.pending.value = PendingAction.Share(null, "Bread", emptyList()) }; idle()
            rule.onNodeWithText("Add to an existing note").performClick(); idle(); shot("42_share_picker")
            rule.onAllNodesWithText("Open").let { l -> l[l.fetchSemanticsNodes().size - 1].performClick() }; idle(); idle()
            s.onActivity { a -> assertEquals("Milk and eggs\nBread", editor(a)!!.text.toString()) }
            assertEquals("Milk and eggs\nBread", model.note(n.id)!!.doc.text)
            // A finished drawing appears too, and leaving the note does not undo it.
            val att = Attachment(kind = AttKind.Audio.code, name = "v", mime = "audio/mp4")
            s.onActivity { model.saveDrawing(n.id, att, ByteArray(9)) }; idle()
            rule.onNodeWithContentDescription("Back").performClick(); idle()
            assertEquals(listOf(att.id), model.note(n.id)!!.doc.attachmentIds)
        }
    }

    @Test fun blankNotesWaitForWhatIsOnItsWay() {
        vault()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            idle(); rule.onNodeWithContentDescription("New note").performClick(); idle()
            val id = model.notes.value.single().id
            rule.onNodeWithContentDescription("Insert").performClick(); idle(); rule.onNodeWithText("Drawing").performClick(); idle(); idle()
            assertNotNull("still there while drawing", model.note(id))
            rule.onNodeWithContentDescription("Done").performClick(); idle(); idle()
            assertNotNull(model.note(id))
            s.onActivity { a -> assertNotNull(editor(a)) }
            rule.onNodeWithContentDescription("Back").performClick(); idle(); idle()
            assertNull("nothing was ever put in it", model.note(id))
        }
    }

    @Test fun lockingClosesTheRecoveryCode() {
        val code = runBlocking { model.createVault("Correct horse 9".toCharArray(), "password") }
        model.lock()
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            idle(); rule.onNodeWithText("Forgot it? Use your recovery code").performScrollTo().performClick(); idle()
            assertEquals(uk.jj.enotes.data.UnlockResult.Ok, runBlocking { model.unlockWithRecovery(code) }); idle()
            s.onActivity { model.lock() }; idle()
            assertEquals(LockState.Locked, model.lockState.value); rule.onNodeWithText("ENotes is locked").assertExists()
        }
    }

    @Test fun colourChoicesAreNamedAndNoticesShow() {
        vault(); val f = model.addFolder("Work", null, 0xFF3D6BFF.toInt()); val n = Note(title = "Site", doc = RichDoc("x"), folderId = f.id); model.upsert(n); model.codeShown()
        ActivityScenario.launch(MainActivity::class.java).use {
            idle(); shot("43_code_notice"); rule.onNodeWithText("You have a recovery code you never confirmed").assertExists()
            rule.onNodeWithText("Site").performClick(); idle(); rule.onNodeWithContentDescription("More").performClick(); idle()
            rule.onNodeWithText("Note style").performClick(); idle(); shot("44_note_style")
            rule.onNodeWithContentDescription("Mint").performClick(); idle(); rule.onNodeWithContentDescription("Mint").assertIsSelected()
            assertEquals(uk.jj.enotes.data.NOTE_COLOURS[3], model.note(n.id)!!.colour)
            rule.onNodeWithText("Done").performClick(); idle(); rule.onNodeWithContentDescription("More").performClick(); idle()
            rule.onNodeWithText("Export or share").performClick(); idle(); shot("45_export")
        }
    }

    @Test fun tealButtonsAndRecorder() {
        vault(); model.settings.update { it.copy(accent = uk.jj.enotes.data.ACCENTS[5].second) }; model.upsert(Note(title = "Site", doc = RichDoc("x")))
        ActivityScenario.launch(MainActivity::class.java).use {
            idle(); shot("46_amber_home"); rule.onNodeWithText("Site").performClick(); idle()
            rule.onNodeWithContentDescription("Insert").performClick(); idle(); rule.onNodeWithText("Voice recording").performClick(); idle(); shot("47_recorder")
            rule.onNodeWithContentDescription("Discard").performClick(); idle(); gone("Voice note")
            rule.onNodeWithContentDescription("Insert").assertExists()
        }
    }

    @Test @Config(qualifiers = "w780dp-h360dp-land-xxhdpi") fun exportReachableOnItsSide() {
        vault(); model.upsert(Note(title = "Site", doc = RichDoc("x")))
        ActivityScenario.launch(MainActivity::class.java).use {
            idle(); rule.onNodeWithText("Site").performScrollTo().performClick(); idle(); rule.onNodeWithContentDescription("More").performClick(); idle()
            rule.onNodeWithText("Export or share").performScrollTo().performClick(); idle(); rule.onNodeWithText("Share as text").performScrollTo(); idle(); shot("48_export_landscape")
            rule.onNodeWithText("Share as text").performClick(); idle(); rule.onNodeWithText("Leave the encryption?").assertExists()
        }
    }
}
