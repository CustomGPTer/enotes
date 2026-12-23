// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.ui

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.fragment.app.FragmentActivity
import uk.jj.enotes.data.AppModel
import uk.jj.enotes.data.LockState
import uk.jj.enotes.data.Note
import uk.jj.enotes.data.Scope

sealed interface Route {
    data object Home : Route
    data class Editor(val id: String) : Route
    data object Search : Route
    data object Bin : Route
    data object Settings : Route
    data object Folders : Route
    data object Backup : Route
    data object ChangePassword : Route
    data object Encryption : Route
    data class Image(val noteId: String, val attId: String) : Route
    data class Drawing(val noteId: String, val attId: String?, val markUp: String? = null) : Route
    data class Pdf(val noteId: String, val attId: String) : Route
    data class Camera(val noteId: String, val scan: Boolean) : Route
    data class Versions(val noteId: String) : Route
    data object Security : Route
    data object Import : Route
    data object Help : Route
    data object WrongTries : Route
}

/** A flow that stays on screen even after the vault unlocks (setup, recovery, restore). */
enum class Overlay { None, Setup, Recovery, Restore }

class Nav(private val stack: MutableList<Route>) {
    val top get() = stack.last()
    val depth get() = stack.size
    fun push(r: Route) { stack.add(r) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.size - 1) }
    fun home() { while (stack.size > 1) stack.removeAt(stack.size - 1) }
    fun replace(r: Route) { stack[stack.size - 1] = r }
}

/** Lets automated screen tests open a screen directly. */
object DebugNav { var push: ((Route) -> Unit)? = null }

val LocalActivity = staticCompositionLocalOf<FragmentActivity?> { null }
val LocalModel = staticCompositionLocalOf<AppModel> { error("no model") }

@Composable
fun App(model: AppModel, activity: FragmentActivity?, opening: Boolean = false, onOpeningDone: () -> Unit = {}) {
    val settings by model.settings.flow.collectAsState()
    androidx.compose.runtime.CompositionLocalProvider(LocalActivity provides activity, LocalModel provides model) {
        ENotesTheme(settings.theme, settings.accent) {
            val lock by model.lockState.collectAsState()
            var overlay by remember { mutableStateOf(if (lock == LockState.NoVault) Overlay.Setup else Overlay.None) }
            // When ENotes locks, whatever was on screen goes with it, including a recovery code. If the code had not been
            // confirmed, ENotes says so after the next unlock.
            var was by remember { mutableStateOf(lock) }
            if (was != lock) {
                if (was == LockState.Unlocked && lock == LockState.Locked) overlay = Overlay.None
                if (lock == LockState.NoVault && overlay == Overlay.None) overlay = Overlay.Setup
                was = lock
            }
            Box(Modifier.fillMaxSize().background(LocalEN.current.bg)) {
                when {
                    overlay == Overlay.Setup -> SetupFlow(onDone = { overlay = Overlay.None }, onRestore = { overlay = Overlay.Restore })
                    overlay == Overlay.Restore -> RestoreFlow(onDone = { overlay = Overlay.None }, onCancel = { overlay = if (lock == LockState.NoVault) Overlay.Setup else Overlay.None })
                    overlay == Overlay.Recovery -> RecoveryFlow(onDone = { overlay = Overlay.None }, onCancel = { overlay = Overlay.None })
                    lock == LockState.Locked -> LockScreen(onRecovery = { overlay = Overlay.Recovery })
                    lock == LockState.Unlocked -> MainNav(onRestore = { overlay = Overlay.Restore })
                    else -> SetupFlow(onDone = { overlay = Overlay.None }, onRestore = { overlay = Overlay.Restore })
                }
                if (lock == LockState.Unlocked) SaveProblemBar(Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
                // Animated opening on a cold start. Only with the ENotes name and icon: a different look on the home screen keeps it hidden.
                if (opening) {
                    val c = LocalEN.current
                    uk.jj.enotes.OpeningScreen("ENotes", "Encrypted notes", c.bg, c.text, c.accent, Color(0xFF3D6BFF), onOpeningDone,
                        iconBackgroundRes = uk.jj.enotes.R.drawable.ic_launcher_background)
                }
            }
        }
    }
}

@Composable
fun MainNav(onRestore: () -> Unit) {
    val model = LocalModel.current
    val stack = remember { mutableStateListOf<Route>(Route.Home) }
    val nav = remember { Nav(stack) }
    var scope by remember { mutableStateOf<Scope>(Scope.All) }
    var gate by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    fun openNote(n: Note) {
        val need = model.needsExtraUnlock(n)
        if (need == null) nav.push(Route.Editor(n.id)) else gate = n.id to { nav.push(Route.Editor(n.id)) }
    }
    fun openScope(s: Scope) {
        val need = (s as? Scope.InFolder)?.let { model.folderNeedsUnlock(it.folderId) }
        if (need == null) scope = s else gate = (s as Scope.InFolder).folderId to { scope = s }
    }

    BackHandler(enabled = stack.size > 1) { nav.pop() }
    androidx.compose.runtime.DisposableEffect(Unit) { DebugNav.push = { nav.push(it) }; onDispose { DebugNav.push = null } }

    AnimatedContent(
        targetState = stack.last(),
        transitionSpec = {
            val forward = targetState !is Route.Home && !(initialState is Route.Image || initialState is Route.Drawing || initialState is Route.Pdf || initialState is Route.Camera)
            if (forward) (slideInHorizontally(tween(260)) { it / 6 } + fadeIn(tween(220))) togetherWith fadeOut(tween(160))
            else fadeIn(tween(220)) togetherWith (slideOutHorizontally(tween(240)) { it / 6 } + fadeOut(tween(180)))
        },
        label = "nav",
    ) { r ->
        when (r) {
            Route.Home -> HomeScreen(nav, scope, onScope = ::openScope, onOpen = ::openNote, onNew = { t ->
                val base = t?.let { noteFromTemplate(it) } ?: Note()
                val n = base.copy(folderId = (scope as? Scope.InFolder)?.folderId,
                    tags = (scope as? Scope.WithTag)?.let { listOf(it.tag) } ?: emptyList(),
                    favourite = scope == Scope.Favourites)
                model.newDraft(n); nav.push(Route.Editor(n.id))
            })
            is Route.Editor -> EditorScreen(r.id, nav, onOpenNote = ::openNote)
            Route.Search -> SearchScreen(nav, onOpen = ::openNote)
            Route.Bin -> BinScreen(nav)
            Route.Settings -> SettingsScreen(nav, onRestore = onRestore)
            Route.Folders -> FoldersScreen(nav)
            Route.Backup -> BackupScreen(nav)
            Route.ChangePassword -> ChangePasswordScreen(nav)
            Route.Encryption -> EncryptionScreen(nav)
            is Route.Image -> ImageScreen(r.noteId, r.attId, nav)
            is Route.Drawing -> DrawingScreen(r.noteId, r.attId, r.markUp, nav)
            is Route.Pdf -> PdfScreen(r.noteId, r.attId, nav)
            is Route.Camera -> CameraScreen(r.noteId, r.scan, nav)
            is Route.Versions -> VersionsScreen(r.noteId, nav)
            Route.Security -> SecurityScreen(nav)
            Route.Import -> ImportScreen(nav)
            Route.Help -> HelpScreen(nav)
            Route.WrongTries -> WrongTriesScreen(nav)
        }
    }

    // Work waiting from a reminder, the widget, the quick tile or Share.
    val pending by model.pending.collectAsState()
    var share by remember { mutableStateOf<uk.jj.enotes.data.PendingAction.Share?>(null) }
    LaunchedEffect(pending) {
        when (val p = pending) {
            is uk.jj.enotes.data.PendingAction.OpenNote -> { model.reminderFired(p.id); model.note(p.id)?.takeIf { !it.isDeleted }?.let { nav.home(); openNote(it) } }
            is uk.jj.enotes.data.PendingAction.NewNote -> {
                val n = if (p.kind == "checklist") Note(doc = uk.jj.enotes.data.RichDoc("", listOf(uk.jj.enotes.data.SpanRec("chk", 0, 0)))) else Note()
                model.newDraft(n); nav.home(); nav.push(Route.Editor(n.id))
                when (p.kind) {
                    "voice" -> model.editorStart = "voice"
                    "scan" -> nav.push(Route.Camera(n.id, scan = true))
                    "photo" -> nav.push(Route.Camera(n.id, scan = false))
                }
            }
            is uk.jj.enotes.data.PendingAction.Share -> share = p
            null -> {}
        }
        if (pending != null) model.pending.value = null
    }
    share?.let { sh -> ShareInDialog(sh) { n -> share = null; if (n != null) { nav.home(); openNote(n) } } }

    gate?.let { (id, then) ->
        // One password opens every lock in the way, so a locked note in a locked folder doesn't ask twice.
        AuthGate(onOk = { gate = null; (model.locksOn(listOf(id)) + model.folderLocks(id) + id).forEach(model::markOpened); then() }, onCancel = { gate = null })
    }
}
