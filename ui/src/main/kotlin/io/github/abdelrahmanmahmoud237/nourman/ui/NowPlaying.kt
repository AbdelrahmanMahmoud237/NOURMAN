// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.AudioFormats
import io.github.abdelrahmanmahmoud237.nourman.library.SongDetails
import io.github.abdelrahmanmahmoud237.nourman.player.RepeatMode
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import java.util.Locale
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/** Where playback is, and where the finger is while it drags the position. Read it while drawing, not while composing. */
class Progress(private val played: State<Long>, private val duration: State<Long?>) {
    /** 0 to 1 while the finger is down, otherwise null. */
    var scrub by mutableStateOf<Float?>(null)
    val durationMs get() = duration.value
    val fraction: Float get() = scrub ?: duration.value?.takeIf { it > 0 }?.let { (played.value.toFloat() / it).coerceIn(0f, 1f) } ?: 0f
    val positionMs: Long get() = scrub?.let { s -> duration.value?.let { (it * s).toLong() } } ?: played.value
}

@Composable
fun rememberProgress(connection: PlayerConnection, state: PlayerState): Progress {
    val position = remember { mutableLongStateOf(0L) }
    val duration = rememberUpdatedState(state.durationMs)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.isPlaying, state.current?.key, state.positionVersion, state.durationMs) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                position.longValue = connection.positionMs()
                if (state.isPlaying) delay(250) else awaitCancellation()
            }
        }
    }
    return remember { Progress(position, duration) }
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
fun NowPlaying(
    connection: PlayerConnection, model: LibraryViewModel, state: PlayerState, progress: Progress, sheet: SheetState, queue: SheetState,
    words: LyricsUi, lyrics: SheetState, sound: SheetState, sleeps: Boolean,
) {
    val songId = state.current?.songId
    val details by remember(songId) { songId?.let(model::details) ?: emptyFlow() }.collectAsState(null)
    val art = @Composable { Artwork(connection, state, progress, sheet, sleeps, sound::open, queue::open, lyrics::open) }
    val controls = @Composable {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp)) {
            Names(state, details) { model.send(LibraryAction.SetFavorite(setOf(songId!!), !details!!.favorite)) }
            Timeline(progress, details) { connection.send(PlayerAction.SeekTo(it)) }
            Transport(state, connection::send)
        }
    }
    val next = @Composable {
        // The lyrics may still be those of the song before.
        val text = words.lyrics?.lyrics?.takeIf { words.hasLyrics && words.songId == songId }
        if (text == null) Next(connection, state, queue)
        else LyricsStrip(connection, state, progress, text, words.delayMs, lyrics) { !sheet.restsClosed && !lyrics.restsOpen && !queue.restsOpen }
    }
    Layout(
        contents = listOf(art, controls, next),
        modifier = Modifier.fillMaxSize().nightSky(fogTop = 500.dp, fog = 0.13f).dragsSheet(sheet).navigationBarsPadding(),
    ) { (artParts, controlParts, nextParts), size ->
        val wide = size.maxWidth > size.maxHeight
        val width = if (wide) size.maxWidth / 2 else size.maxWidth
        val loose = Constraints(minWidth = width, maxWidth = width)
        val strip = nextParts.first().measure(loose)
        val middle = controlParts.first().measure(loose)
        // The proportions of the design, or less on short screens: the controls always fit.
        val artHeight = if (wide) size.maxHeight
        else minOf(width * 430 / 390, size.maxHeight - middle.height - strip.height - 12.dp.roundToPx()).coerceAtLeast(0)
        val cover = artParts.first().measure(Constraints.fixed(width, artHeight))
        layout(size.maxWidth, size.maxHeight) {
            cover.placeRelative(0, 0)
            val x = if (wide) width else 0
            middle.placeRelative(x, if (wide) ((size.maxHeight - strip.height - middle.height) / 2).coerceAtLeast(0) else artHeight)
            strip.placeRelative(x, size.maxHeight - strip.height)
        }
    }
}

@Composable
private fun Artwork(connection: PlayerConnection, state: PlayerState, progress: Progress, sheet: SheetState, sleeps: Boolean, onSound: () -> Unit, onQueue: () -> Unit, onLyrics: () -> Unit) {
    val pager = rememberQueuePager(state, connection::send)
    val scope = rememberCoroutineScope()
    val flash = remember { Animatable(0f) }
    var forward by remember { mutableStateOf(true) }
    fun jump(ahead: Boolean) {
        forward = ahead
        connection.send(PlayerAction.SeekBy(if (ahead) 10_000 else -10_000))
        scope.launch { flash.snapTo(1f); flash.animateTo(0f, tween(700)) }
    }
    val back = RowAction(stringResource(R.string.seek_back), Icons.Previous) { jump(false) }
    val ahead = RowAction(stringResource(R.string.seek_forward), Icons.Next) { jump(true) }
    val close = RowAction(stringResource(R.string.close_player), Icons.Down) { sheet.close() }
    val label = stringResource(R.string.cover)
    Box(
        Modifier.fillMaxSize().semantics { contentDescription = label }.rowActions(back, ahead, close)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { jump(ahead = it.x > size.width / 2) }) },
    ) {
        val open = !sheet.restsClosed
        val covers = LocalCovers.current
        LaunchedEffect(open) { covers.keepNeighbors(open) }
        HorizontalPager(
            pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1,
            key = { connection.itemAt(it)?.key ?: "none $it" },
            flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Nour.settle()),
        ) { page ->
            val item = remember(page, state.queueVersion) { connection.itemAt(page) }
            // Each full cover takes about 4 MB, so a closed player only has the one it would open with.
            val full = open || page == pager.currentPage
            Cover(
                item?.art, if (full) Covers.Size.FULL else Covers.Size.SMALL,
                if (item?.key == state.current?.key) Modifier.eclipse { progress.fraction } else Modifier,
            )
        }
        // Keeps the buttons and the clock readable on bright covers.
        val shade = remember { Brush.verticalGradient(0f to Color(0xA6050607), 0.7f to Color(0x80050607), 1f to Color.Transparent) }
        Box(Modifier.fillMaxWidth().height(128.dp).background(shade))
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp)) {
            IconButton(Icons.Down, stringResource(R.string.close_player), onClick = sheet::close)
            Box(Modifier.weight(1f))
            IconButton(
                Icons.Sound, stringResource(R.string.sound_and_sleep), tint = if (sleeps) Nour.colors.accent else Nour.colors.text,
                state = if (sleeps) stringResource(R.string.sleep_timer_on) else null, onClick = onSound,
            )
            IconButton(Icons.Lyrics, stringResource(R.string.open_lyrics), onClick = onLyrics)
            IconButton(Icons.Queue, stringResource(R.string.queue), onClick = onQueue)
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                Modifier.align(if (forward) Alignment.CenterEnd else Alignment.CenterStart).padding(28.dp)
                    .graphicsLayer { alpha = flash.value }.background(Color(0xCC050607)).padding(horizontal = 14.dp, vertical = 10.dp),
            ) { Text(if (forward) "+10 s" else "−10 s", style = Nour.type.mono) }
        }
    }
}

/**
 * The eclipse: a shadow crosses the cover from left to right while the song plays, with a bright rim on its curved edge.
 * It runs from left to right in every language, like the time line below it.
 */
@Composable
private fun Modifier.eclipse(fraction: () -> Float): Modifier {
    val rim = Nour.colors.accent
    return this then Modifier.drawWithContent { eclipse(fraction(), rim) }
}

private val Shadow = Color(0xFF050607)

private fun ContentDrawScope.eclipse(fraction: Float, rim: Color) {
    drawContent()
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
                0f to Shadow.copy(alpha = 0.9f), 0.86f to Shadow.copy(alpha = 0.78f), 1f to Shadow.copy(alpha = 0f),
                startX = 0f, endX = (edge + bulge).coerceAtLeast(1f),
            ),
        )
        drawPath(curve, rim, style = Stroke(2.dp.toPx()))
    }
}

@Composable
private fun Names(state: PlayerState, details: SongDetails?, onFavorite: () -> Unit) {
    Row {
        Column(Modifier.weight(1f)) {
            // Long titles get smaller instead of pushing everything else around.
            val height = with(LocalDensity.current) { 54.sp.toDp() }
            Box(Modifier.height(height), Alignment.CenterStart) {
                BasicText(
                    state.current?.title ?: stringResource(R.string.unknown_file), Modifier.semantics { heading() },
                    style = Nour.type.display.copy(color = Nour.colors.text, lineHeight = 1.1.em), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(16.sp, 42.sp, 2.sp),
                )
            }
            Text(
                state.error?.let { stringResource(R.string.playback_failed, it) } ?: state.current?.artist ?: stringResource(R.string.unknown_artist),
                Modifier.padding(top = 6.dp), Nour.type.large, if (state.error != null) Nour.colors.accent else Nour.colors.muted,
            )
        }
        if (details != null) IconButton(
            if (details.favorite) Icons.HeartFilled else Icons.Heart, stringResource(R.string.favorite),
            tint = if (details.favorite) Nour.colors.accent else Nour.colors.text,
            state = stringResource(if (details.favorite) R.string.on else R.string.off), onClick = onFavorite,
        )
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
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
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
            Box(Modifier.fillMaxWidth()) {
                Text(time(position * 1000), style = Nour.type.mono)
                if (details != null) Text(format(details), Modifier.align(Alignment.Center), Nour.type.mono, colors.muted)
                Text(length?.let(::time) ?: "--:--", Modifier.align(Alignment.CenterEnd), Nour.type.mono, colors.muted)
            }
        }
    }
}

@Composable
internal fun Transport(state: PlayerState, send: (PlayerAction) -> Unit) {
    val colors = Nour.colors
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconButton(
                Icons.Shuffle, stringResource(R.string.shuffle), size = 52.dp, tint = if (state.shuffled) colors.accent else colors.muted,
                state = stringResource(if (state.shuffled) R.string.on else R.string.off),
            ) { send(PlayerAction.ToggleShuffle) }
            IconButton(Icons.Previous, stringResource(R.string.previous), size = 60.dp, iconSize = 28.dp) { send(PlayerAction.Previous) }
            IconButton(
                if (state.showPlay) Icons.Play else Icons.Pause, stringResource(if (state.showPlay) R.string.play else R.string.pause),
                size = 76.dp, iconSize = 32.dp, tint = colors.accent, outlined = true,
            ) { send(PlayerAction.PlayPause) }
            IconButton(
                Icons.Next, stringResource(R.string.next), size = 60.dp, iconSize = 28.dp, enabled = state.nextIndex != null,
            ) { send(PlayerAction.Next) }
            IconButton(
                if (state.repeat == RepeatMode.ONE) Icons.RepeatOne else Icons.Repeat, stringResource(R.string.repeat), size = 52.dp,
                tint = if (state.repeat == RepeatMode.OFF) colors.muted else colors.accent,
                state = stringResource(
                    when (state.repeat) {
                        RepeatMode.OFF -> R.string.off
                        RepeatMode.ONE -> R.string.repeat_one
                        RepeatMode.ALL -> R.string.repeat_all
                    },
                ),
            ) { send(PlayerAction.ChangeRepeat) }
        }
    }
}

/** The way to the queue: what comes next. Tap it or pull it up. */
@Composable
private fun Next(connection: PlayerConnection, state: PlayerState, queue: SheetState) {
    val next = remember(state.nextIndex, state.queueVersion) { state.nextIndex?.takeIf { it != state.currentIndex }?.let(connection::itemAt) }
    Row(
        Modifier.fillMaxWidth().lineAbove().dragsSheet(queue).clickable(onClickLabel = stringResource(R.string.open_queue), onClick = queue::open)
            .heightIn(min = 76.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (next == null) stringResource(R.string.queue_ends) else next.title ?: stringResource(R.string.unknown_file),
                style = Nour.type.large,
            )
            Text(
                if (next == null) pluralStringResource(R.plurals.songs, state.count, state.count) else stringResource(R.string.up_next),
                style = Nour.type.small, color = Nour.colors.muted,
            )
        }
        Text(stringResource(R.string.number_of, state.currentIndex + 1, state.count), style = Nour.type.mono, color = Nour.colors.muted)
        Icon(Icons.Up)
    }
}

/** The closed player. Swipe it sideways for another song, drag it up or tap it to open the player. */
@Composable
fun MiniPlayer(connection: PlayerConnection, state: PlayerState, progress: Progress, sheet: SheetState, modifier: Modifier = Modifier) {
    val pager = rememberQueuePager(state, connection::send)
    val colors = Nour.colors
    val previous = RowAction(stringResource(R.string.previous), Icons.Previous) { connection.send(PlayerAction.Previous) }
    val next = RowAction(stringResource(R.string.next), Icons.Next) { connection.send(PlayerAction.Next) }
    Row(
        modifier.background(colors.raised).lineAbove().sidesPadding().drawBehind {
            drawRect(colors.accent, size = Size(size.width * progress.fraction, 2.dp.toPx()))
        }.dragsSheet(sheet).clickable(onClickLabel = stringResource(R.string.open_player), onClick = sheet::open)
            .rowActions(previous, next).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalPager(
            pager, Modifier.weight(1f), key = { connection.itemAt(it)?.key ?: "none $it" },
            flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Nour.settle()),
        ) { page ->
            val item = remember(page, state.queueVersion) { connection.itemAt(page) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Text(item?.title ?: stringResource(R.string.unknown_file))
                val failed = state.error?.takeIf { page == state.currentIndex }
                Text(
                    failed?.let { stringResource(R.string.playback_failed, it) } ?: item?.artist ?: stringResource(R.string.unknown_artist),
                    style = Nour.type.small, color = if (failed != null) colors.accent else colors.muted,
                )
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row {
                IconButton(
                    if (state.showPlay) Icons.Play else Icons.Pause, stringResource(if (state.showPlay) R.string.play else R.string.pause),
                    tint = colors.accent,
                ) { connection.send(PlayerAction.PlayPause) }
                IconButton(Icons.Next, stringResource(R.string.next), enabled = state.nextIndex != null) { connection.send(PlayerAction.Next) }
            }
        }
    }
}

internal fun time(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}
