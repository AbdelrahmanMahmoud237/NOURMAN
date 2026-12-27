// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.Page
import io.github.abdelrahmanmahmoud237.nourman.near.Near
import io.github.abdelrahmanmahmoud237.nourman.near.NearState
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import io.github.abdelrahmanmahmoud237.nourman.theme.Contrast
import io.github.abdelrahmanmahmoud237.nourman.theme.LocalVeil
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal val NavHeight = 56.dp
/** Two lines of text and some room, more for those who need large text. On a turned phone it is as high as the bar beside it. */
internal val MiniHeight: Dp @Composable get() = max(if (isWide()) NavHeight else 64.dp, with(LocalDensity.current) { 41.sp.toDp() } + 14.dp)
/** How much of the width the closed player has beside the bar. */
internal const val MiniPart = 0.5f

/** The user comes from outside of the app, from a notification or a widget, and wants to see the player, a list or the phones nearby. Each time is another one. */
class Arrival(val toPlayer: Boolean, val toNear: Boolean = false)

/** The whole app: the library at the back, the player as a sheet over it, and the queue and the lyrics as sheets over the player. */
@Composable
fun NourmanUi(
    model: LibraryViewModel, words: LyricsViewModel, connection: PlayerConnection, covers: Covers, settings: PlayerSettings,
    appearance: Appearance, backup: Backup, arrival: Arrival?, moonrise: Moonrise? = null, near: Near? = null,
) {
    val custom by appearance.custom.collectAsStateWithLifecycle()
    val state by connection.state.collectAsStateWithLifecycle()
    val progress = rememberProgress(state, connection::positionMs)
    val player = rememberSheetState()
    val queue = rememberSheetState()
    val lyrics = rememberSheetState()
    val sound = rememberSheetState()
    val design = rememberSheetState()
    val drawer = rememberSheetState()
    val orbit = rememberSheetState()
    val outputs = rememberSheetState()
    val nearby = rememberSheetState()
    val asks = rememberSheetState()
    var year by rememberSaveable { mutableIntStateOf(0) }
    // What the design sheet changes: the app, or the last of these pages.
    var target by rememberSaveable(stateSaver = Target.Saver) { mutableStateOf(Target()) }
    val listPages by remember(model) { model.state.map { it.pages }.distinctUntilChanged() }.collectAsState(emptyList())
    // Between two songs the pages of the last one stay, so that the look only changes where it has to.
    var songPages by remember { mutableStateOf(emptyList<Page>()) }
    LaunchedEffect(state.current?.songId) {
        val song = state.current?.songId
        if (song == null) songPages = emptyList() else model.details(song).collect { songPages = pages(song, it) }
    }
    val general by rememberTheme(appearance, emptyList())
    val listTheme by rememberTheme(appearance, listPages)
    val songTheme by rememberTheme(appearance, songPages)
    LaunchedEffect(state.current?.songId) { words.send(LyricsAction.Show(state.current?.songId)) }
    val company = rememberCompany(settings, near, outputs::open, nearby::open)
    // With songs that shall be sent, or just to see who is there.
    val toNear: ((List<Long>?) -> Unit)? = remember(near) { near?.let { { songs -> if (songs != null) it.choose(songs); nearby.open() } } }
    // As they lie on each other. The keys of a keyboard belong to the one on top.
    val sheets = listOf(player, queue, lyrics, drawer, orbit, outputs, nearby, sound, design, asks)
    // What covers everything below it, once it has arrived.
    val covering = listOf(orbit, outputs, nearby, sound, design)
    val onTop: (SheetState) -> Boolean = { sheet -> sheets.lastOrNull { it.isOpen } == sheet }
    LaunchedEffect(arrival) {
        // Whoever taps the song in the notification wants to see the player, and not what lies on it.
        if (arrival?.toPlayer == true) { for (sheet in covering) sheet.close(); player.open() }
        else if (arrival?.toNear == true) { sound.close(); design.close(); nearby.open() }
        else if (arrival != null) for (sheet in listOf(design, sound, nearby, outputs, orbit, lyrics, queue, player)) sheet.close()
    }
    // Reading the look takes a moment after the app starts. Showing another one first would be a flash.
    val behind = general ?: return
    val list = listTheme ?: return
    val front = songTheme ?: return
    SystemBars(if (covering.any { it.isOpen }) behind.look else if (player.isOpen) front.look else list.look)
    CompositionLocalProvider(
        LocalCovers provides covers, LocalCustom provides (custom ?: return), LocalAppearance provides appearance, LocalProgress provides progress, LocalMoonrise provides moonrise,
        LocalVeil provides (moonrise?.veil ?: LocalVeil.current),
    ) {
        Themed(behind) {
            if (moonrise != null) LaunchedEffect(moonrise) {
                if (Nour.calm || arrival != null || player.isOpen) moonrise.leave()
                firstFrame()
                moonrise.leaveUnlessExpected()
                delay(1000)
                moonrise.leaveUnlessHeld()
            }
            Box(Modifier.fillMaxSize().then(Quiet.Watch)) {
                // Behind an open panel the page can be seen, but neither keys nor screen readers may get there.
                val closed = if (drawer.isOpen) Modifier.clearAndSetSemantics { } else Modifier
                Box(closed.shownWhile({ !drawer.isOpen }) { !player.restsOpen && covering.none { it.restsOpen } }.holdsKeys(sheets.none { it.isOpen }, keeps = false)) { LibraryScreen(
                    model, connection, state, sound::open, { target = it; design.open() }, { player.open(); lyrics.open() }, { year = it; orbit.open() }, outputs::open, toNear,
                ) }
                if (state.count > 0 || player.isOpen) Box(closed.shownWhile({ !drawer.isOpen }) { covering.none { it.restsOpen } }) {
                    Player(
                        model, words, connection, state, settings, progress, player, queue, lyrics, sound, front, company, onTop,
                        onDesign = { target = Target(songPages, state.current?.title); design.open() },
                        // The songs, or that there are none, are shown by the library.
                        onSimilar = { state.current?.songId?.let { model.send(LibraryAction.OpenSimilar(it)); player.close() } },
                    ) { state.current?.songId?.let { model.send(LibraryAction.ShowVibes(listOf(it))) } }
                }
                Drawer(model, drawer, onTop(drawer), toNear)
                if (year > 0) Sheet(orbit, R.string.years_in_review, onTop(orbit)) { OrbitScreen(model, connection, year, orbit) }
                Sheet(outputs, R.string.outputs, onTop(outputs)) { OutputsScreen(settings.outputs, state, outputs, if (near == null) null else nearby::open) }
                if (near != null) Sheet(nearby, R.string.near, onTop(nearby)) { NearScreen(near, settings.outputs, state, nearby, rememberWays(model, connection) { for (sheet in sheets) sheet.close() }) }
                Sheet(sound, R.string.sound_and_sleep, onTop(sound)) { SoundScreen(settings, sound, state.follows) }
                Sheet(design, R.string.customize, onTop(design)) { CustomizeScreen(appearance, backup, connection, target, design) }
                if (near != null) {
                    Asks(near, company.near, asks, onTop(asks))
                    // It stands above the closed player and the names of the lists, if these can be seen.
                    val free = sheets.none { it.isOpen }
                    val above = if (!free) 0.dp else if (isWide()) MiniHeight else NavHeight + if (state.count > 0) MiniHeight else 0.dp
                    Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = above).sidesPadding()) { News(connection, company.near, nearby.isOpen, near::send) }
                }
            }
            // The last one that is on takes the gesture, so they stand in the order in which things lie on each other.
            SheetBack(player)
            SheetBack(queue)
            // The lyrics screen has steps of its own to go back.
            val editor by words.editor.collectAsStateWithLifecycle()
            SheetBack(lyrics, lyrics.isOpen && editor == null)
            SheetBack(drawer) { model.send(LibraryAction.Back); if (model.state.value.panel != null) drawer.letGo() }
            SheetBack(orbit)
            SheetBack(outputs)
            SheetBack(nearby)
            SheetBack(sound)
            SheetBack(design)
            SheetBack(asks)
        }
    }
}

/** Apart from the rest, because the state of the other phone changes many times per second while songs are on their way. */
@Composable
private fun Asks(near: Near, state: State<NearState>, sheet: SheetState, onTop: Boolean) = Questions(state.value, near.shelfPermission, sheet, onTop, near::send)

/** A sheet over the whole screen. It is only built while it can be seen. */
@Composable
private fun Sheet(sheet: SheetState, title: Int, onTop: Boolean, content: @Composable () -> Unit) {
    if (sheet.restsClosed) return
    val name = stringResource(title)
    Box(
        Modifier.fillMaxSize().onSizeChanged { sheet.travel = it.height.toFloat() }.graphicsLayer { translationY = (1 - sheet.fraction) * sheet.travel }
            .horizon(sheet, Nour.colors.surface).semantics { paneTitle = name }.holdsKeys(onTop),
    ) { content() }
}

@Composable
private fun Player(
    model: LibraryViewModel, words: LyricsViewModel, connection: PlayerConnection, state: PlayerState, settings: PlayerSettings, progress: Progress,
    player: SheetState, queue: SheetState, lyrics: SheetState, sound: SheetState, own: Theme, company: Company, onTop: (SheetState) -> Boolean, onDesign: () -> Unit, onSimilar: () -> Unit, onVibes: () -> Unit,
) {
    val ui by words.state.collectAsStateWithLifecycle()
    val sleep by settings.sleep.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val mini = MiniHeight
    val beside = isWide()
    val below = with(density) { WindowInsets.navigationBars.getBottom(this) + (if (beside) mini else NavHeight + mini).roundToPx() }
    // The light behind the player comes from the cover of the song.
    val tone = rememberTone(state.current?.art)
    val theme = remember(own, tone) { Theme(own.look.under(tone), own.type, own.picture) }
    val flight = remember { CoverFlight() }
    val covers = LocalCovers.current
    // Clearing the queue leaves nothing to show here. Before the player answers, version 0, the queue only looks empty.
    WhenEmptied(state, wait = queue.isOpen) { lyrics.close(); player.close() }
    // Built ahead, while nothing moves, so that the first drag is as smooth as every other one.
    var ready by remember { mutableStateOf(player.isOpen) }
    val lull = rememberLull()
    LaunchedEffect(Unit) { lull(800); ready = true }
    val modules = LocalCustom.current.modules.shown
    LaunchedEffect(modules) { if (Module.COVER !in modules) flight.forget() }
    val colors = Nour.colors
    Box(
        Modifier.fillMaxSize().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            player.travel = (constraints.maxHeight - below).coerceAtLeast(1).toFloat()
            queue.travel = constraints.maxHeight.toFloat()
            lyrics.travel = constraints.maxHeight.toFloat()
            layout(placeable.width, placeable.height) { placeable.placeWithLayer(0, 0) { translationY = (1 - player.fraction) * player.travel } }
        }.onGloballyPositioned { flight.sheet = it }.horizon(player, colors.raised),
    ) {
        // It fades in over the bar and the end of the list, which would be gone at once otherwise.
        if (ready || !player.restsClosed) Box(Modifier.shownWhile { !player.restsClosed && !queue.restsOpen && !lyrics.restsOpen }.graphicsLayer {
            alpha = (player.fraction / 0.1f).coerceIn(0f, 1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }) {
            Themed(theme) { Pane(R.string.now_playing, onTop(player)) { NowPlaying(connection, model, state, progress, player, queue, ui, lyrics, sound, sleep != null, flight, company, onDesign, onSimilar, onVibes) } }
        }
        if (state.count > 0) Box(Modifier.shownWhile { !player.restsOpen }) {
            MiniPlayer(
                connection, state, progress, player, flight,
                Modifier.fillMaxWidth(if (beside) MiniPart else 1f).height(mini).graphicsLayer { alpha = (1 - player.fraction / 0.3f).coerceIn(0f, 1f) },
            )
        }
        val art = state.current?.art
        Spacer(Modifier.fillMaxSize().drawBehind {
            with(flight) { draw(player, art?.let { covers.instead(it, Covers.Size.FULL) }, colors, progress.shadow) }
        })
        Themed(theme) {
            Sheet(queue, R.string.queue, onTop(queue)) { QueueScreen(connection, state, settings, queue) }
            Sheet(lyrics, R.string.lyrics, onTop(lyrics)) { LyricsScreen(connection, words, state, progress, lyrics) }
        }
    }
}

@Composable
private fun Themed(theme: Theme, content: @Composable () -> Unit) = NourTheme(theme.look, theme.type, theme.picture, content)

/** Screen readers say the name of a sheet when it opens. */
@Composable
private fun Pane(title: Int, onTop: Boolean, content: @Composable () -> Unit) {
    val name = stringResource(title)
    Box(Modifier.semantics { paneTitle = name }.holdsKeys(onTop)) { content() }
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
 * unplaced, because lists and pagers only let go of old pages when they are placed. Content that can be seen, but is not in
 * [reach], cannot be entered with the keys of a keyboard.
 */
internal fun Modifier.shownWhile(reach: () -> Boolean = { true }, visible: () -> Boolean) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(if (visible()) 0 else 4 * placeable.width, 0) }
}
    .drawWithContent { if (visible()) drawContent() }
    .focusProperties { onEnter = { if (!visible() || !reach()) cancelFocusChange() } }
    .focusGroup()

/**
 * What comes [onTop] of everything else gets the keys of a keyboard, and what [keeps] them does not give them to anything below: from its end
 * they come back to its beginning. Whoever uses a keyboard returns to where they were before. A text field that is covered now loses the keys,
 * too. Clearing the focus would not do, because old Android versions give it back to the field.
 */
@Composable
internal fun Modifier.holdsKeys(onTop: Boolean, keeps: Boolean = true): Modifier {
    val here = remember { FocusRequester() }
    val held by rememberUpdatedState(onTop && keeps)
    val isInside = remember { booleanArrayOf(false) }
    val input = LocalInputModeManager.current
    LaunchedEffect(onTop) {
        if (!onTop) here.saveFocusedChild()
        // One of its text fields may have them already.
        else if (!isInside[0] && (input.inputMode != InputMode.Keyboard || !here.restoreFocusedChild())) here.requestFocus()
    }
    return focusRequester(here).onFocusChanged { isInside[0] = it.hasFocus }
        .focusProperties { onExit = { if (held && requestedFocusDirection != FocusDirection.Enter) here.requestFocus() } }.focusTarget()
}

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
