// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import kotlinx.coroutines.delay

internal val NavHeight = 56.dp
internal val MiniHeight = 64.dp

/** The whole app: the library at the back, the player as a sheet over it, and the queue and the lyrics as sheets over the player. */
@Composable
fun NourmanUi(model: LibraryViewModel, words: LyricsViewModel, connection: PlayerConnection, covers: Covers, settings: PlayerSettings, openPlayer: Int) {
    val state by connection.state.collectAsStateWithLifecycle()
    val progress = rememberProgress(connection, state)
    val player = rememberSheetState()
    val queue = rememberSheetState()
    val lyrics = rememberSheetState()
    val sound = rememberSheetState()
    val sleep by settings.sleep.collectAsStateWithLifecycle()
    LaunchedEffect(state.current?.songId) { words.send(LyricsAction.Show(state.current?.songId)) }
    // The keyboard of the search must not cover the player.
    // The focus moves away instead of being cleared, because old Android versions give a cleared focus back to the field.
    val away = remember { FocusRequester() }
    LaunchedEffect(player.isOpen) { if (player.isOpen) away.requestFocus() }
    // Each notification tap raises the number.
    LaunchedEffect(openPlayer) { if (openPlayer > 0) player.open() }
    CompositionLocalProvider(LocalCovers provides covers) {
        NourTheme {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.focusRequester(away).focusTarget())
                Box(Modifier.shownWhile { !player.restsOpen && !sound.restsOpen }) { LibraryScreen(model, connection, state, sound::open) { player.open(); lyrics.open() } }
                if (state.count > 0 || player.isOpen) Box(Modifier.shownWhile { !sound.restsOpen }) {
                    Player(model, words, connection, state, progress, player, queue, lyrics, sound, sleep != null)
                }
                if (!sound.restsClosed) Box(
                    Modifier.fillMaxSize().onSizeChanged { sound.travel = it.height.toFloat() }.graphicsLayer { translationY = (1 - sound.fraction) * sound.travel },
                ) { SoundScreen(settings, sound) }
            }
            BackHandler(player.isOpen) { player.close() }
            BackHandler(queue.isOpen) { queue.close() }
            // The lyrics screen has steps of its own to go back.
            val editor by words.editor.collectAsStateWithLifecycle()
            BackHandler(lyrics.isOpen && editor == null) { lyrics.close() }
            BackHandler(sound.isOpen) { sound.close() }
        }
    }
}

@Composable
private fun Player(
    model: LibraryViewModel, words: LyricsViewModel, connection: PlayerConnection, state: PlayerState, progress: Progress, player: SheetState,
    queue: SheetState, lyrics: SheetState, sound: SheetState, sleeps: Boolean,
) {
    val ui by words.state.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val below = with(density) { WindowInsets.navigationBars.getBottom(this) + (NavHeight + MiniHeight).roundToPx() }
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
            NowPlaying(connection, model, state, progress, player, queue, ui, lyrics, sound, sleeps)
        }
        if (state.count > 0) Box(Modifier.shownWhile { !player.restsOpen }) {
            MiniPlayer(
                connection, state, progress, player,
                Modifier.fillMaxWidth().height(MiniHeight).graphicsLayer { alpha = (1 - player.fraction / 0.3f).coerceIn(0f, 1f) },
            )
        }
        if (!queue.restsClosed) Box(
            Modifier.fillMaxSize().graphicsLayer { translationY = (1 - queue.fraction) * queue.travel },
        ) { QueueScreen(connection, state, queue) }
        if (!lyrics.restsClosed) Box(
            Modifier.fillMaxSize().graphicsLayer { translationY = (1 - lyrics.fraction) * lyrics.travel },
        ) { LyricsScreen(connection, words, state, progress, lyrics) }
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
