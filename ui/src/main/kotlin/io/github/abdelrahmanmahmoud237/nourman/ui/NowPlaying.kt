// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerStrategy
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.AudioFormats
import io.github.abdelrahmanmahmoud237.nourman.library.SongDetails
import io.github.abdelrahmanmahmoud237.nourman.player.RepeatMode
import io.github.abdelrahmanmahmoud237.nourman.theme.Conveyor
import io.github.abdelrahmanmahmoud237.nourman.theme.Directed
import io.github.abdelrahmanmahmoud237.nourman.theme.Heart
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Palette
import io.github.abdelrahmanmahmoud237.nourman.theme.PlayPause
import io.github.abdelrahmanmahmoud237.nourman.theme.SignButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import java.util.Locale
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/**
 * Where playback is, and where the finger is while it drags the position. Read it while drawing, not while composing.
 * [dawn] goes from 0 to 1 after the start.
 */
class Progress(private val played: State<Long>, private val duration: State<Long?>, private val dawn: () -> Float = { 1f }) {
    /** 0 to 1 while the finger is down, otherwise null. */
    var scrub by mutableStateOf<Float?>(null)
    val durationMs get() = duration.value
    val fraction: Float get() = scrub ?: duration.value?.takeIf { it > 0 }?.let { (played.value.toFloat() / it).coerceIn(0f, 1f) } ?: 0f
    val positionMs: Long get() = scrub?.let { s -> duration.value?.let { (it * s).toLong() } } ?: played.value
    /** How far the shadow of the eclipse has come. After the start it glides in, because the first page should not wait for it. */
    val shadow: Float get() = fraction * dawn()
}

/** Where the current song is. Null in previews and tests of single parts. */
val LocalProgress = staticCompositionLocalOf<Progress?> { null }

/** The cover of what plays now lies in the shadow of the eclipse, wherever it is shown. */
@Composable
internal fun Modifier.eclipsed(current: Boolean): Modifier {
    val progress = LocalProgress.current
    return if (!current || progress == null) this else eclipse { progress.shadow }
}

/** [positionMs] tells where the current song is at this moment. */
@Composable
fun rememberProgress(state: PlayerState, positionMs: () -> Long): Progress {
    // Each song has a position of its own from its first frame on. The effect comes one frame later, which would show the old one until then.
    val position = remember(state.current?.key, state.positionVersion) { mutableLongStateOf(positionMs()) }
    val latest by rememberUpdatedState(position)
    val duration = rememberUpdatedState(state.durationMs)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.isPlaying, state.current?.key, state.positionVersion, state.durationMs) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                position.longValue = positionMs()
                if (state.isPlaying) delay(if (Nour.calm) 1000 else 250) else awaitCancellation()
            }
        }
    }
    val dawn = rememberDawn()
    return remember { Progress(derivedStateOf { latest.longValue }, duration, dawn) }
}

/** A pager over the queue. Swiping it changes the song, and it follows when the song changes by itself. */
@Composable
fun rememberQueuePager(state: PlayerState, send: (PlayerAction) -> Unit): PagerState {
    val latest by rememberUpdatedState(state)
    val pager = rememberPagerState(state.currentIndex.coerceAtLeast(0)) { latest.count }
    var swiped by remember { mutableStateOf(false) }
    LaunchedEffect(pager) { pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) swiped = true } }
    LaunchedEffect(pager) {
        snapshotFlow { if (pager.isScrollInProgress) null else pager.currentPage }.collect { page ->
            if (page == null || !swiped) return@collect
            swiped = false
            if (page != latest.currentIndex) send(PlayerAction.SkipTo(page))
        }
    }
    var shown by remember { mutableStateOf(state.current?.key) }
    LaunchedEffect(state.currentIndex, state.current?.key) {
        val sameSong = shown == state.current?.key
        shown = state.current?.key
        val page = state.currentIndex
        if (page < 0 || page == pager.currentPage && !pager.isScrollInProgress) return@LaunchedEffect
        // An edited queue moves the page numbers under the song. That must not look like a change of song.
        if (sameSong || kotlin.math.abs(page - pager.currentPage) > 1) pager.scrollToPage(page)
        else pager.animateScrollToPage(page, animationSpec = Nour.settle())
    }
    return pager
}

@Composable
internal fun NowPlaying(
    connection: PlayerConnection, model: LibraryViewModel, state: PlayerState, progress: Progress, sheet: SheetState, queue: SheetState,
    words: LyricsUi, lyrics: SheetState, sound: SheetState, sleeps: Boolean, flight: CoverFlight, company: Company, onDesign: () -> Unit, onSimilar: () -> Unit, onVibes: () -> Unit,
) {
    val songId = state.current?.songId
    val details by remember(songId) { songId?.let(model::details) ?: emptyFlow() }.collectAsState(null)
    val custom = LocalCustom.current
    val modules = custom.modules.shown
    val favor = { if (details != null) model.send(LibraryAction.SetFavorite(setOf(songId!!), !details!!.favorite)) }
    // The buttons lie on the cover if it is at the top.
    val covered = modules.firstOrNull() == Module.COVER
    val tools = @Composable { Tools(custom.tools.shown, sheet, sleeps, company, sound::open, onDesign, if (songId == null) null else onSimilar, if (songId == null) null else onVibes, lyrics::open, queue::open) }
    val screen = @Composable {
        if (!covered) tools()
        for (module in modules) when (module) {
            Module.COVER -> Artwork(connection, state, progress, sheet, flight, if (covered) tools else null) { action ->
                when (action) {
                    GestureAction.FAVORITE -> favor()
                    GestureAction.SIMILAR -> onSimilar()
                    GestureAction.PREVIOUS -> connection.send(PlayerAction.Previous)
                    GestureAction.NEXT -> connection.send(PlayerAction.Next)
                    GestureAction.PLAY_PAUSE -> connection.send(PlayerAction.PlayPause)
                    GestureAction.OPEN_LYRICS -> lyrics.open()
                    GestureAction.OPEN_QUEUE -> queue.open()
                    GestureAction.OPEN_SOUND -> sound.open()
                    else -> Unit
                }
            }
            Module.NAMES -> Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp)) {
                Names(
                    state, details, favor,
                    onAlbum = details?.albumId?.let { album -> { model.send(LibraryAction.OpenAlbum(album)); sheet.close() } },
                    onArtist = if (details == null || state.current?.artist == null) null else ({ model.send(LibraryAction.OpenArtistOf(songId!!)); sheet.close() }),
                )
            }
            Module.TIMELINE -> Box(Modifier.padding(horizontal = 20.dp)) { Timeline(progress, details) { connection.send(PlayerAction.SeekTo(it)) } }
            Module.CONTROLS -> Box(Modifier.padding(horizontal = 20.dp)) { Transport(state, custom.controls.shown, details?.favorite, favor, connection::send) }
            Module.LYRICS -> {
                // The lyrics may still be those of the song before.
                val text = words.lyrics?.lyrics?.takeIf { words.hasLyrics && words.songId == songId }
                if (text != null) LyricsStrip(connection, state, progress, text, words.delayMs, lyrics) { !sheet.restsClosed && !lyrics.restsOpen && !queue.restsOpen }
                else if (Module.QUEUE !in modules) Next(connection, state, queue)
                else Spacer(Modifier)
            }
            Module.QUEUE -> Next(connection, state, queue)
        }
        AnimatedVisibility(company.binds, enter = expandVertically(Nour.settle()), exit = shrinkVertically(Nour.settle())) { TogetherStrip(company.near, company.onNear, company.send) }
    }
    Layout(
        screen, Modifier.fillMaxSize().nightSky(fogTop = 500.dp, fog = 0.13f, smooth = true).dragsSheet(sheet).navigationBarsPadding(),
    ) { parts, size ->
        val first = if (covered) 0 else 1
        val coverAt = modules.indexOf(Module.COVER).let { if (it < 0) -1 else it + first }
        val wide = size.maxWidth > size.maxHeight
        val split = wide && coverAt >= 0
        val width = if (split) size.maxWidth / 2 else size.maxWidth
        val all = parts.mapIndexed { i, part -> if (i == coverAt) null else part.measure(Constraints(minWidth = width, maxWidth = width)) }
        // Where not everything fits, the strip about another phone is the first to go. A button leads to its page as well.
        val others = if (all.size > first + modules.size && all.sumOf { it?.height ?: 0 } > size.maxHeight) all.dropLast(1) else all
        val used = others.sumOf { it?.height ?: 0 }
        // The proportions of the design, or less on short screens: everything else always fits.
        val coverHeight = when {
            coverAt < 0 -> 0
            split -> size.maxHeight
            else -> minOf(width * 430 / 390, size.maxHeight - used - 12.dp.roundToPx()).coerceAtLeast(0)
        }
        val cover = if (coverAt < 0) null else parts[coverAt].measure(Constraints.fixed(width, coverHeight))
        // Strips that come last lie at the bottom. Space that is left goes above them.
        val strips = modules.reversed().takeWhile { it == Module.LYRICS || it == Module.QUEUE }.size + others.size - (first + modules.size)
        val free = (size.maxHeight - used - if (split) 0 else coverHeight).coerceAtLeast(0)
        layout(size.maxWidth, size.maxHeight) {
            var y = 0
            if (split) cover!!.placeRelative(0, 0)
            others.forEachIndexed { i, part ->
                // Without a cover above them, the rest would stick to the top.
                if (i == first && (split || cover == null)) y += free / 2
                if (i == others.size - strips) y = size.maxHeight - others.takeLast(strips).sumOf { it?.height ?: 0 }
                // The parts below the cover follow it with a delay, the lower the later, while the player comes up.
                if (part != null) {
                    part.placeRelativeWithLayer(if (split) width else 0, y) {
                        val away = 1 - sheet.fraction
                        translationY = (26 + 20 * i).dp.toPx() * away * away
                    }
                    y += part.height
                }
                else if (!split) { cover!!.placeRelative(0, y); y += coverHeight }
            }
        }
    }
}

/** The buttons at the top. */
@Composable
private fun Tools(
    tools: List<Tool>, sheet: SheetState, sleeps: Boolean, company: Company, onSound: () -> Unit, onDesign: () -> Unit, onSimilar: (() -> Unit)?, onVibes: (() -> Unit)?, onLyrics: () -> Unit, onQueue: () -> Unit,
) = Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 2.dp, vertical = 4.dp)) {
    IconButton(Icons.Down, stringResource(R.string.close_player), onClick = sheet::close)
    AtTheEnd(Modifier.weight(1f)) {
        for (tool in tools) when (tool) {
            Tool.SOUND -> IconButton(
                Icons.Sound, stringResource(R.string.sound_and_sleep), tint = if (sleeps) Nour.colors.accent else Nour.colors.text,
                state = if (sleeps) stringResource(R.string.sleep_timer_on) else null, onClick = onSound,
            )
            Tool.OUTPUTS -> IconButton(
                Icons.Outputs, stringResource(R.string.outputs), tint = if (company.isOn) Nour.colors.accent else Nour.colors.text, state = company.words(), onClick = company.onOutputs,
            )
            Tool.LOOK -> IconButton(Icons.Appearance, stringResource(R.string.look_of_song), onClick = onDesign)
            Tool.VIBES -> if (onVibes != null) IconButton(Icons.Vibe, stringResource(R.string.vibes_of_song), onClick = onVibes)
            Tool.SIMILAR -> if (onSimilar != null) IconButton(Icons.Radio, stringResource(R.string.similar_songs), onClick = onSimilar)
            Tool.LYRICS -> IconButton(Icons.Lyrics, stringResource(R.string.open_lyrics), onClick = onLyrics)
            Tool.QUEUE -> IconButton(Icons.Queue, stringResource(R.string.queue), onClick = onQueue)
        }
    }
}

/** Buttons at the end of a row. On a narrow screen they share the room. Where that makes them too small, they stand in two rows. */
@Composable
private fun AtTheEnd(modifier: Modifier, buttons: @Composable () -> Unit) = Layout(buttons, modifier) { parts, size ->
    val inRow = if (size.maxWidth >= parts.size * 44.dp.roundToPx()) parts.size else (parts.size + 1) / 2
    val width = minOf(48.dp.roundToPx(), size.maxWidth / inRow.coerceAtLeast(1))
    val rows = parts.map { it.measure(Constraints.fixedWidth(width)) }.chunked(inRow.coerceAtLeast(1))
    val height = rows.firstOrNull()?.maxOf { it.height } ?: 0
    layout(size.maxWidth, rows.size * height) {
        rows.forEachIndexed { y, row -> row.forEachIndexed { x, part -> part.placeRelative(size.maxWidth - (row.size - x) * width, y * height) } }
    }
}

/** [tools] lie on the cover. [onAction] is for what the cover cannot do itself. */
@Composable
private fun Artwork(
    connection: PlayerConnection, state: PlayerState, progress: Progress, sheet: SheetState, flight: CoverFlight, tools: (@Composable () -> Unit)?, onAction: (GestureAction) -> Unit,
) {
    val pager = rememberQueuePager(state, connection::send)
    val scope = rememberCoroutineScope()
    val custom by rememberUpdatedState(LocalCustom.current)
    val act by rememberUpdatedState(onAction)
    val flash = remember { Animatable(0f) }
    var forward by remember { mutableStateOf(true) }
    fun jump(ahead: Boolean) {
        forward = ahead
        connection.send(PlayerAction.SeekBy(if (ahead) 10_000 else -10_000))
        scope.launch { flash.snapTo(1f); if (Nour.calm) { delay(500); flash.snapTo(0f) } else flash.animateTo(0f, tween(700)) }
    }
    fun run(action: GestureAction) = when (action) {
        GestureAction.SEEK_BACK -> jump(false)
        GestureAction.SEEK_FORWARD -> jump(true)
        else -> act(action)
    }
    val back = RowAction(stringResource(R.string.seek_back), Icons.SeekBack) { jump(false) }
    val ahead = RowAction(stringResource(R.string.seek_forward), Icons.SeekForward) { jump(true) }
    val close = RowAction(stringResource(R.string.close_player), Icons.Down) { sheet.close() }
    // Whatever a gesture was made to do can also be chosen from the actions of a screen reader.
    val more = listOf(Gesture.COVER_TAP_LEFT, Gesture.COVER_TAP_RIGHT, Gesture.COVER_HOLD).map(custom::action).distinct()
        .filter { it != GestureAction.NONE && it != GestureAction.SEEK_BACK && it != GestureAction.SEEK_FORWARD }
        .map { action -> RowAction(stringResource(action.label), Icons.More) { act(action) } }
    val label = stringResource(R.string.cover)
    val hold = custom.action(Gesture.COVER_HOLD)
    Box(
        Modifier.fillMaxSize().semantics { contentDescription = label }.rowActions(back, ahead, close, *more.toTypedArray())
            .pointerInput(hold) {
                detectTapGestures(
                    onDoubleTap = { run(custom.action(if (it.x > size.width / 2) Gesture.COVER_TAP_RIGHT else Gesture.COVER_TAP_LEFT)) },
                    onLongPress = if (hold == GestureAction.NONE) null else { _ -> run(hold) },
                )
            },
    ) {
        val open = !sheet.restsClosed
        val covers = LocalCovers.current
        val current = state.current?.art
        LaunchedEffect(open, current) { covers.keep(current, open) }
        HorizontalPager(
            // While the player opens, its cover grows out of the small one in the closed player.
            pager, Modifier.fillMaxSize().onGloballyPositioned { flight.lands(it) }.drawWithContent { if (flight.hasLanded(sheet)) drawContent() }, beyondViewportPageCount = 1,
            key = { connection.itemAt(it)?.key ?: "none $it" },
            userScrollEnabled = custom.action(Gesture.COVER_SWIPE) == GestureAction.SKIP,
            flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Nour.settle()),
        ) { page ->
            val item = remember(page, state.queueVersion) { connection.itemAt(page) }
            // Each full cover takes about 4 MB, so a closed player only has the one it would open with.
            val full = open || page == pager.currentPage
            Cover(
                item?.art, if (full) Covers.Size.FULL else Covers.Size.TINY,
                if (item?.key == state.current?.key) Modifier.eclipse { progress.shadow } else Modifier,
            )
        }
        val veil = Nour.colors.surface
        if (tools != null) Box(Modifier.fillMaxWidth().then(flight.riding(sheet))) {
            // Keeps the buttons and the clock readable on bright covers.
            val shade = remember(veil) { Brush.verticalGradient(0f to veil.copy(alpha = 0.65f), 0.7f to veil.copy(alpha = 0.5f), 1f to veil.copy(alpha = 0f)) }
            Box(Modifier.fillMaxWidth().height(128.dp).background(shade))
            tools()
        }
        Directed(LayoutDirection.Ltr) {
            Box(
                Modifier.align(if (forward) Alignment.CenterEnd else Alignment.CenterStart).padding(28.dp)
                    .graphicsLayer { alpha = flash.value }.background(veil.copy(alpha = 0.8f)).padding(horizontal = 14.dp, vertical = 10.dp),
            ) { Text(if (forward) "+10 s" else "−10 s", style = Nour.type.mono) }
        }
    }
}

/**
 * The eclipse: a shadow crosses the cover from left to right while the song plays, with a bright rim on its curved edge.
 * It runs from left to right in every language, like the time line below it.
 */
@Composable
internal fun Modifier.eclipse(fraction: () -> Float): Modifier {
    val rim = Nour.colors.accent
    val shadow = Nour.colors.shadow
    return this then Modifier.drawWithContent { eclipse(fraction(), rim, shadow) }
}

private fun ContentDrawScope.eclipse(fraction: Float, rim: Color, shadow: Color) {
    drawContent()
    shade(fraction, rim, shadow)
}

/** The shadow itself, on whatever was drawn before. */
internal fun DrawScope.shade(fraction: Float, rim: Color, shadow: Color) {
    val bulge = size.width * 40 / 390
    val edge = -bulge + (size.width + bulge) * fraction // where the rim meets the top and bottom
    if (fraction <= 0f) return
    val curve = Path().apply {
        moveTo(edge, 0f)
        quadraticTo(edge + 2 * bulge, size.height / 2, edge, size.height)
    }
    val dark = Path().apply {
        addPath(curve)
        lineTo(-2 * bulge, size.height)
        lineTo(-2 * bulge, 0f)
        close()
    }
    clipRect {
        drawPath(
            dark,
            Brush.horizontalGradient(
                0f to shadow.copy(alpha = 0.9f), 0.86f to shadow.copy(alpha = 0.78f), 1f to shadow.copy(alpha = 0f),
                startX = 0f, endX = (edge + bulge).coerceAtLeast(1f),
            ),
        )
        // On a small cover the rim is finer.
        drawPath(curve, rim, style = Stroke((if (size.width < 100.dp.toPx()) 1.5.dp else 2.dp).toPx()))
    }
}

/** The cover on its way between the closed and the open player. It is always exactly as far as the sheet. */
@Stable
class CoverFlight {
    /** The sheet both places are measured in. */
    var sheet: LayoutCoordinates? = null
    private var small by mutableStateOf<Rect?>(null)
    private var large by mutableStateOf<Rect?>(null)
    private var rider: GraphicsLayer? = null
    private val clip = Path()

    internal fun starts(place: LayoutCoordinates) { small = within(place) ?: return }
    internal fun lands(place: LayoutCoordinates) { large = within(place) ?: return }
    /** Without a cover in the open player there is nothing to fly to. */
    internal fun forget() { large = null }

    private fun within(place: LayoutCoordinates) = sheet?.takeIf { it.isAttached && place.isAttached }?.localBoundingBoxOf(place, false)?.takeIf { it.width > 1 && it.height > 1 }

    internal fun isOn(sheet: SheetState) = sheet.fraction > 0f && sheet.fraction < 1f && small != null && large != null
    /** Whether the open player shows its cover itself. While the sheet is about to leave, the small one is still there instead. */
    internal fun hasLanded(sheet: SheetState) = sheet.fraction == 1f || small == null || large == null

    /**
     * For what lies on the cover of the open player, from its upper edge on. On the way it is drawn together with the cover, gets
     * small with it and fades. Otherwise the cover would hide it in one moment.
     */
    @Composable
    internal fun riding(sheet: SheetState): Modifier {
        val layer = rememberGraphicsLayer()
        val flies by remember(sheet) { derivedStateOf { isOn(sheet) } }
        DisposableEffect(layer) {
            rider = layer
            onDispose { if (rider === layer) rider = null }
        }
        return Modifier.drawWithContent {
            layer.compositingStrategy = LayerStrategy.ModulateAlpha
            layer.record { this@drawWithContent.drawContent() }
            if (flies) return@drawWithContent
            layer.alpha = 1f
            drawLayer(layer)
        }
    }

    /** [image] on its way, in the shadow of the song's progress. It begins as a disc and ends as a cover with corners. */
    internal fun DrawScope.draw(sheet: SheetState, image: ImageBitmap?, empty: Palette, progress: Float) {
        if (!isOn(sheet)) return
        val from = small ?: return
        val to = large ?: return
        val way = sheet.fraction
        val at = Rect(lerp(from.left, to.left, way), lerp(from.top, to.top, way), lerp(from.right, to.right, way), lerp(from.bottom, to.bottom, way))
        val corner = (at.minDimension / 2) * (1 - way) * (1 - way)
        clip.rewind()
        clip.addRoundRect(RoundRect(at, CornerRadius(corner)))
        clipPath(clip) {
            if (image != null) crop(image, at) else {
                drawRect(empty.raised, at.topLeft, at.size)
                drawCircle(empty.line, at.minDimension * 0.33f, at.center, style = Stroke(1.dp.toPx()))
            }
            inset(at.left, at.top, size.width - at.right, size.height - at.bottom) { shade(progress, empty.accent, empty.shadow) }
            val there = (way - RIDE) / (1 - RIDE)
            val rider = rider
            if (there > 0f && rider != null) withTransform({
                translate(at.left, at.top)
                (at.width / to.width).let { scale(it, it, Offset.Zero) }
            }) {
                rider.alpha = there
                drawLayer(rider)
            }
        }
    }

    private companion object {
        /** From here on the buttons can be seen on the cover. */
        const val RIDE = 0.72f
    }
}

@Composable
private fun Names(state: PlayerState, details: SongDetails?, onFavorite: () -> Unit, onAlbum: (() -> Unit)?, onArtist: (() -> Unit)?) {
    // Before the queue is known there is no song. That is not the same as a song without a name.
    val song = state.current
    Row {
        Column(Modifier.weight(1f)) {
            // Long titles get smaller instead of pushing everything else around.
            val height = with(LocalDensity.current) { 54.sp.toDp() }
            Box(Modifier.then(if (onAlbum == null) Modifier else Modifier.clickable(onClickLabel = stringResource(R.string.open_album), onClick = onAlbum)).height(height), Alignment.CenterStart) {
                BasicText(
                    if (song == null) "" else song.title ?: stringResource(R.string.unknown_file), Modifier.semantics { heading() },
                    style = Nour.type.display.copy(color = Nour.colors.text, lineHeight = 1.1.em), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(16.sp, 42.sp, 2.sp),
                )
            }
            Text(
                state.error?.let { stringResource(R.string.playback_failed, it) } ?: if (song == null) "" else song.artist ?: stringResource(R.string.unknown_artist),
                (if (onArtist == null) Modifier else Modifier.clickable(onClickLabel = stringResource(R.string.open_artist), onClick = onArtist))
                    .heightIn(min = 48.dp).wrapContentHeight().semantics { if (state.error != null) liveRegion = LiveRegionMode.Polite }, Nour.type.large,
                if (state.error != null) Nour.colors.accent else Nour.colors.muted, lines = if (state.error != null) 2 else 1,
            )
        }
        if (details != null) SignButton(
            stringResource(R.string.favorite), state = stringResource(if (details.favorite) R.string.on else R.string.off), onClick = onFavorite,
        ) { Heart(details.favorite, state.current?.key, Nour.colors.accent, Nour.colors.text, 24.dp) }
    }
}

/** For example `FLAC 24/96` or `MP3 320 kbps`. */
internal fun format(details: SongDetails): String {
    val name = AudioFormats.label(details.codec)
    val rate = (details.sampleRate / 1000f).let { if (it == it.toInt().toFloat()) "${it.toInt()}" else String.format(Locale.ROOT, "%.1f", it) }
    return when {
        details.lossless && details.bits > 1 && details.sampleRate > 0 -> "$name ${details.bits}/$rate"
        details.lossless && details.sampleRate > 0 -> "$name $rate kHz"
        details.bitrate > 0 -> "$name ${details.bitrate} kbps"
        else -> name
    }
}

@Composable
internal fun Timeline(progress: Progress, details: SongDetails?, onSeek: (Long) -> Unit) {
    val seek by rememberUpdatedState(onSeek)
    val label = stringResource(R.string.position)
    val length = progress.durationMs
    val position by remember { derivedStateOf { progress.positionMs / 1000 } }
    val spoken = stringResource(R.string.position_of, time(position * 1000), length?.let(::time) ?: "?")
    val colors = Nour.colors
    Directed(LayoutDirection.Ltr) {
        Column {
            Box(
                Modifier.fillMaxWidth().height(48.dp).semantics(mergeDescendants = true) {
                    contentDescription = label
                    stateDescription = spoken
                    if (length != null && length > 0) {
                        progressBarRangeInfo = ProgressBarRangeInfo((position * 1000f / length).coerceIn(0f, 1f), 0f..1f)
                        setProgress { seek((it.coerceIn(0f, 1f) * length).toLong()); true }
                    }
                }.pointerInput(length) {
                    if (length == null || length <= 0) return@pointerInput
                    fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        if (drag != null) {
                            progress.scrub = at(drag.position.x)
                            val done = horizontalDrag(drag.id) { progress.scrub = at(it.position.x); it.consume() }
                            if (done) progress.scrub?.let { seek((it * length).toLong()) }
                            progress.scrub = null
                        } else if (currentEvent.changes.firstOrNull { it.id == down.id }?.changedToUp() == true) {
                            seek((at(down.position.x) * length).toLong())
                        }
                    }
                }.drawBehind {
                    val held = progress.scrub != null
                    val h = (if (held) 4 else 2).dp.toPx()
                    val y = size.height / 2 + 6.dp.toPx()
                    val x = size.width * progress.fraction
                    drawRect(colors.line, Offset(0f, y - h / 2), Size(size.width, h))
                    drawRect(colors.accent, Offset(0f, y - h / 2), Size(x, h))
                    val knob = (if (held) 20 else 10).dp.toPx()
                    drawRect(colors.accent, Offset((x - 1.dp.toPx()).coerceIn(0f, size.width - 2.dp.toPx()), y - knob / 2), Size(2.dp.toPx(), knob))
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(time(position * 1000), style = Nour.type.mono)
                Text(details?.let { format(it) }.orEmpty(), Modifier.weight(1f), Nour.type.mono.copy(textAlign = TextAlign.Center), colors.muted)
                Text(length?.let(::time) ?: "--:--", style = Nour.type.mono, color = colors.muted)
            }
        }
    }
}

/** [favorite] is null while it is not known. */
@Composable
internal fun Transport(state: PlayerState, controls: List<Control>, favorite: Boolean?, onFavorite: () -> Unit, send: (PlayerAction) -> Unit) {
    val colors = Nour.colors
    var skipped by remember { mutableIntStateOf(0) }
    var returned by remember { mutableIntStateOf(0) }
    Directed(LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp)) {
            // Many buttons on a narrow screen get smaller instead of falling off its edge: first the large ones, then all of them.
            val least = 44.dp * controls.size
            val more = controls.fold(0.dp) { sum, control -> sum + control.size } - least
            val fit = if (more > 0.dp) ((maxWidth - least) / more).coerceIn(0f, 1f) else 1f
            val all = (maxWidth / least).coerceAtMost(1f)
            Row(Modifier.fillMaxWidth(), if (controls.size < 3) Arrangement.SpaceEvenly else Arrangement.SpaceBetween, Alignment.CenterVertically) {
                for (control in controls) {
                    val size = (44.dp + (control.size - 44.dp) * fit) * all
                    when (control) {
                        Control.SHUFFLE -> IconButton(
                            Icons.Shuffle, stringResource(R.string.shuffle), size = size, tint = if (state.shuffled) colors.accent else colors.muted,
                            state = stringResource(if (state.shuffled) R.string.on else R.string.off), enabled = !state.follows,
                        ) { send(PlayerAction.ToggleShuffle) }
                        Control.PREVIOUS -> SignButton(stringResource(R.string.previous), size = size, onClick = { returned++; send(PlayerAction.Previous) }) {
                            Conveyor(Icons.Previous, -1, returned, colors.text, 28.dp)
                        }
                        Control.SEEK_BACK -> IconButton(Icons.SeekBack, stringResource(R.string.seek_back), size = size) { send(PlayerAction.SeekBy(-10_000)) }
                        Control.PLAY -> SignButton(
                            stringResource(if (state.showPlay) R.string.play else R.string.pause), size = size, frame = colors.accent, onClick = { send(PlayerAction.PlayPause) },
                        ) { PlayPause(!state.showPlay, colors.accent, 34.dp) }
                        Control.SEEK_FORWARD -> IconButton(Icons.SeekForward, stringResource(R.string.seek_forward), size = size) { send(PlayerAction.SeekBy(10_000)) }
                        Control.NEXT -> SignButton(stringResource(R.string.next), size = size, enabled = state.nextIndex != null, onClick = { skipped++; send(PlayerAction.Next) }) {
                            Conveyor(Icons.Next, 1, skipped, if (state.nextIndex != null) colors.text else colors.line, 28.dp)
                        }
                        Control.REPEAT -> IconButton(
                            if (state.repeat == RepeatMode.ONE) Icons.RepeatOne else Icons.Repeat, stringResource(R.string.repeat), size = size,
                            tint = if (state.repeat == RepeatMode.OFF) colors.muted else colors.accent,
                            state = stringResource(
                                when (state.repeat) {
                                    RepeatMode.OFF -> R.string.off
                                    RepeatMode.ONE -> R.string.repeat_one
                                    RepeatMode.ALL -> R.string.repeat_all
                                },
                            ),
                            enabled = !state.follows,
                        ) { send(PlayerAction.ChangeRepeat) }
                        Control.FAVORITE -> SignButton(
                            stringResource(R.string.favorite), size = size, enabled = favorite != null, state = stringResource(if (favorite == true) R.string.on else R.string.off), onClick = onFavorite,
                        ) { Heart(favorite == true, state.current?.key, colors.accent, colors.muted) }
                    }
                }
            }
        }
    }
}

private val Control.size: Dp get() = when (this) { Control.PLAY -> 76.dp; Control.PREVIOUS, Control.NEXT -> 60.dp; else -> 52.dp }

/** The way to the queue: what comes next. Tap it or pull it up. */
@Composable
private fun Next(connection: PlayerConnection, state: PlayerState, queue: SheetState) {
    val next = remember(state.nextIndex, state.queueVersion) { state.nextIndex?.takeIf { it != state.currentIndex }?.let(connection::itemAt) }
    Row(
        Modifier.fillMaxWidth().lineAbove().dragsSheet(queue).clickable(onClickLabel = stringResource(R.string.open_queue), onClick = queue::open)
            .heightIn(min = 76.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        if (state.count > 0) Column(Modifier.weight(1f)) {
            Text(
                if (next == null) stringResource(R.string.queue_ends) else next.title ?: stringResource(R.string.unknown_file),
                style = Nour.type.large,
            )
            Text(
                if (next == null) pluralStringResource(R.plurals.songs, state.count, state.count) else stringResource(R.string.up_next),
                style = Nour.type.small, color = Nour.colors.muted,
            )
        }
        if (state.count > 0) Text(stringResource(R.string.number_of, "${state.currentIndex + 1}", "${state.count}"), style = Nour.type.mono, color = Nour.colors.muted)
        else Spacer(Modifier.weight(1f))
        Icon(Icons.Up)
    }
}

/** The closed player. Swipe it sideways for another song, drag it up or tap it to open the player. */
@Composable
fun MiniPlayer(connection: PlayerConnection, state: PlayerState, progress: Progress, sheet: SheetState, flight: CoverFlight, modifier: Modifier = Modifier) {
    val pager = rememberQueuePager(state, connection::send)
    val colors = Nour.colors
    val previous = RowAction(stringResource(R.string.previous), Icons.Previous) { connection.send(PlayerAction.Previous) }
    val next = RowAction(stringResource(R.string.next), Icons.Next) { connection.send(PlayerAction.Next) }
    var skipped by remember { mutableIntStateOf(0) }
    Row(
        modifier.background(colors.raised).lineAbove().then(
            // Beside the bar, only one of its sides is a side of the screen.
            if (isWide()) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)) else Modifier.sidesPadding(),
        ).dragsSheet(sheet).clickable(onClickLabel = stringResource(R.string.open_player), onClick = sheet::open)
            .rowActions(previous, next).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The cover is the time line here: the shadow crosses it while the song plays.
        Box(
            Modifier.padding(start = 16.dp).size(46.dp).onGloballyPositioned { flight.starts(it) }.drawWithContent { if (!flight.isOn(sheet)) drawContent() }
                .clip(CircleShape).eclipse { progress.shadow },
        ) { Cover(state.current?.art, Covers.Size.TINY) }
        HorizontalPager(
            pager, Modifier.weight(1f), key = { connection.itemAt(it)?.key ?: "none $it" },
            userScrollEnabled = LocalCustom.current.action(Gesture.MINI_SWIPE) == GestureAction.SKIP,
            flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Nour.settle()),
        ) { page ->
            val item = remember(page, state.queueVersion) { connection.itemAt(page) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                Text(item?.title ?: stringResource(R.string.unknown_file))
                val failed = state.error?.takeIf { page == state.currentIndex }
                Text(
                    failed?.let { stringResource(R.string.playback_failed, it) } ?: item?.artist ?: stringResource(R.string.unknown_artist),
                    style = Nour.type.small, color = if (failed != null) colors.accent else colors.muted,
                )
            }
        }
        Directed(LayoutDirection.Ltr) {
            Row {
                SignButton(stringResource(if (state.showPlay) R.string.play else R.string.pause), onClick = { connection.send(PlayerAction.PlayPause) }) {
                    PlayPause(!state.showPlay, colors.accent, 24.dp)
                }
                SignButton(stringResource(R.string.next), enabled = state.nextIndex != null, onClick = { skipped++; connection.send(PlayerAction.Next) }) {
                    Conveyor(Icons.Next, 1, skipped, if (state.nextIndex != null) colors.text else colors.line)
                }
            }
        }
    }
}

internal fun time(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}
