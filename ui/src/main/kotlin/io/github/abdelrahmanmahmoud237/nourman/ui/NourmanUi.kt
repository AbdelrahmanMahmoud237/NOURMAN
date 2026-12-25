// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.Page
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import io.github.abdelrahmanmahmoud237.nourman.theme.Contrast
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal val NavHeight = 56.dp
/** Two lines of text and some room, more for those who need large text. */
internal val MiniHeight: Dp @Composable get() = max(64.dp, with(LocalDensity.current) { 41.sp.toDp() } + 14.dp)

/** The whole app: the library at the back, the player as a sheet over it, and the queue and the lyrics as sheets over the player. */
@Composable
fun NourmanUi(
    model: LibraryViewModel, words: LyricsViewModel, connection: PlayerConnection, covers: Covers, settings: PlayerSettings,
    appearance: Appearance, backup: Backup, openPlayer: Int,
) {
    val custom by appearance.custom.collectAsStateWithLifecycle()
    val state by connection.state.collectAsStateWithLifecycle()
    val progress = rememberProgress(connection, state)
    val player = rememberSheetState()
    val queue = rememberSheetState()
    val lyrics = rememberSheetState()
    val sound = rememberSheetState()
    val design = rememberSheetState()
    // What the design sheet changes: the app, or the last of these pages.
    var target by rememberSaveable(stateSaver = Target.Saver) { mutableStateOf(Target()) }
    val listPages by remember(model) { model.state.map { it.pages }.distinctUntilChanged() }.collectAsState(emptyList())
    // Between two songs the pages of the last one stay, so that the look only changes where it has to.
    var songPages by remember { mutableStateOf(emptyList<Page>()) }
    LaunchedEffect(state.current?.songId) {
        val song = state.current?.songId
        if (song == null) songPages = emptyList() else model.details(song).collect { songPages = pages(song, it) }
    }
    val listTheme by rememberTheme(appearance, listPages)
    val songTheme by rememberTheme(appearance, songPages)
    val sleep by settings.sleep.collectAsStateWithLifecycle()
    LaunchedEffect(state.current?.songId) { words.send(LyricsAction.Show(state.current?.songId)) }
    // The keyboard of the search must not cover the player.
    // The focus moves away instead of being cleared, because old Android versions give a cleared focus back to the field.
    val away = remember { FocusRequester() }
    LaunchedEffect(player.isOpen) { if (player.isOpen) away.requestFocus() }
    // Each notification tap raises the number.
    LaunchedEffect(openPlayer) { if (openPlayer > 0) player.open() }
    // Reading the look takes a moment after the app starts. Showing another one first would be a flash.
    val behind = listTheme ?: return
    val front = songTheme ?: return
    SystemBars(if (design.isOpen || sound.isOpen || !player.isOpen) behind.look else front.look)
    CompositionLocalProvider(LocalCovers provides covers, LocalCustom provides (custom ?: return)) {
        Themed(behind) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.focusRequester(away).focusTarget())
                Box(Modifier.shownWhile { !player.restsOpen && !sound.restsOpen && !design.restsOpen }) { LibraryScreen(
                    model, connection, state, sound::open, onDesign = { target = it; design.open() },
                ) { player.open(); lyrics.open() } }
                if (state.count > 0 || player.isOpen) Box(Modifier.shownWhile { !sound.restsOpen && !design.restsOpen }) {
                    Player(
                        model, words, connection, state, progress, player, queue, lyrics, sound, sleep != null, front,
                        onDesign = { target = Target(songPages, state.current?.title); design.open() },
                    ) { state.current?.songId?.let { model.send(LibraryAction.ShowVibes(listOf(it))); player.close() } }
                }
                if (!sound.restsClosed) Box(
                    Modifier.fillMaxSize().onSizeChanged { sound.travel = it.height.toFloat() }.graphicsLayer { translationY = (1 - sound.fraction) * sound.travel },
                ) { Pane(R.string.sound_and_sleep) { SoundScreen(settings, sound) } }
                if (!design.restsClosed) Box(
                    Modifier.fillMaxSize().onSizeChanged { design.travel = it.height.toFloat() }.graphicsLayer { translationY = (1 - design.fraction) * design.travel },
                ) { Pane(R.string.customize) { CustomizeScreen(appearance, backup, connection, target, design) } }
            }
            BackHandler(player.isOpen) { player.close() }
            BackHandler(queue.isOpen) { queue.close() }
            // The lyrics screen has steps of its own to go back.
            val editor by words.editor.collectAsStateWithLifecycle()
            BackHandler(lyrics.isOpen && editor == null) { lyrics.close() }
            BackHandler(sound.isOpen) { sound.close() }
            BackHandler(design.isOpen) { design.close() }
        }
    }
}

@Composable
private fun Player(
    model: LibraryViewModel, words: LyricsViewModel, connection: PlayerConnection, state: PlayerState, progress: Progress, player: SheetState,
    queue: SheetState, lyrics: SheetState, sound: SheetState, sleeps: Boolean, theme: Theme, onDesign: () -> Unit, onVibes: () -> Unit,
) {
    val ui by words.state.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val mini = MiniHeight
    val below = with(density) { WindowInsets.navigationBars.getBottom(this) + (NavHeight + mini).roundToPx() }
    // Clearing the queue leaves nothing to show here. Before the player answers, version 0, the queue only looks empty.
    WhenEmptied(state, wait = queue.isOpen) { lyrics.close(); player.close() }
    // Built ahead, while nothing moves, so that the first drag is as smooth as every other one.
    var ready by remember { mutableStateOf(player.isOpen) }
    LaunchedEffect(Unit) { delay(800); ready = true }
    Box(
        Modifier.fillMaxSize().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            player.travel = (constraints.maxHeight - below).coerceAtLeast(1).toFloat()
            queue.travel = constraints.maxHeight.toFloat()
            lyrics.travel = constraints.maxHeight.toFloat()
            layout(placeable.width, placeable.height) { placeable.placeWithLayer(0, 0) { translationY = (1 - player.fraction) * player.travel } }
        },
    ) {
        if (ready || !player.restsClosed) Box(Modifier.shownWhile { !player.restsClosed && !queue.restsOpen && !lyrics.restsOpen }) {
            Themed(theme) { Pane(R.string.now_playing) { NowPlaying(connection, model, state, progress, player, queue, ui, lyrics, sound, sleeps, onDesign, onVibes) } }
        }
        if (state.count > 0) Box(Modifier.shownWhile { !player.restsOpen }) {
            MiniPlayer(
                connection, state, progress, player,
                Modifier.fillMaxWidth().height(mini).graphicsLayer { alpha = (1 - player.fraction / 0.3f).coerceIn(0f, 1f) },
            )
        }
        if (!queue.restsClosed) Box(
            Modifier.fillMaxSize().graphicsLayer { translationY = (1 - queue.fraction) * queue.travel },
        ) { Themed(theme) { Pane(R.string.queue) { QueueScreen(connection, state, queue) } } }
        if (!lyrics.restsClosed) Box(
            Modifier.fillMaxSize().graphicsLayer { translationY = (1 - lyrics.fraction) * lyrics.travel },
        ) { Themed(theme) { Pane(R.string.lyrics) { LyricsScreen(connection, words, state, progress, lyrics) } } }
    }
}

@Composable
private fun Themed(theme: Theme, content: @Composable () -> Unit) = NourTheme(theme.look, theme.type, theme.picture, content)

/** Screen readers say the name of a sheet when it opens. */
@Composable
private fun Pane(title: Int, content: @Composable () -> Unit) {
    val name = stringResource(title)
    Box(Modifier.semantics { paneTitle = name }) { content() }
}

/** The clock and the navigation keys must be readable on what lies under them. */
@Composable
private fun SystemBars(look: Look) {
    val window = LocalActivity.current?.window ?: return
    val light = Contrast.luminance(look.surface) > 0.3
    LaunchedEffect(window, light) {
        WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
    }
}

/** Keeps clear of buttons and camera holes at the sides of a turned phone. */
@Composable
internal fun Modifier.sidesPadding() = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))

/**
 * Puts the content out of sight and reach while it is covered, but keeps its state. It goes beside the screen and is not left
 * unplaced, because lists and pagers only let go of old pages when they are placed.
 */
internal fun Modifier.shownWhile(visible: () -> Boolean) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(if (visible()) 0 else 4 * placeable.width, 0) }
}
    .drawWithContent { if (visible()) drawContent() }
    .focusProperties { onEnter = { if (!visible()) cancelFocusChange() } }
    .focusGroup()

/**
 * Tells when the queue has run empty, but not while [wait]. A player that opens together with its first queue is ahead of
 * it, so an empty queue only counts at once if there was a full one before.
 */
@Composable
internal fun WhenEmptied(state: PlayerState, wait: Boolean, onEmptied: () -> Unit) {
    var full by remember { mutableStateOf(false) }
    LaunchedEffect(state.count > 0, state.queueVersion > 0, wait) {
        if (state.count > 0) full = true
        else if (state.queueVersion > 0 && !wait) {
            if (!full) delay(3000)
            full = false
            onEmptied()
        }
    }
}
