// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Align
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Highlight
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Line
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Motion
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Sync
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.dissolves
import kotlin.math.abs
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Where the line that is sung stands, from the top. */
private const val ANCHOR = 0.42f
private val FADE = 28.dp
/** How long the lines stay where the finger left them. */
private const val PAUSE_MS = 4000L

/**
 * The position in the song for showing lyrics. It wakes up when the next line begins, and at every frame only while
 * words fill up one by one. Read it while drawing, not while composing.
 */
@Composable
internal fun rememberLyricsPosition(
    connection: PlayerConnection, state: PlayerState, progress: Progress, lyrics: Lyrics, delayMs: Int, shown: () -> Boolean,
): State<Long> {
    val position = remember { mutableLongStateOf(connection.positionMs() - delayMs) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scrubbing by remember { derivedStateOf { progress.scrub != null } }
    LaunchedEffect(lyrics, state.isPlaying, state.current?.key, state.positionVersion, delayMs, scrubbing) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow(shown).collectLatest { visible ->
                while (visible) {
                    val now = if (scrubbing) progress.positionMs else connection.positionMs() - delayMs
                    position.longValue = now
                    when {
                        scrubbing || state.isPlaying && lyrics.fillsWordsAt(now) -> if (Nour.calm) delay(100) else withFrameNanos { }
                        state.isPlaying -> delay(((lyrics.nextStart(now) ?: Long.MAX_VALUE) - now).coerceIn(8, 500))
                        else -> awaitCancellation()
                    }
                }
            }
        }
    }
    return position
}

private fun Lyrics.fillsWordsAt(ms: Long): Boolean {
    if (sync != Sync.WORD) return false
    val start = activeStart(ms) ?: return false
    return lines.any { it.startMs == start && it.words.isNotEmpty() && ms < wordEnd(it, it.words.lastIndex) }
}

/** The lines of a song. Those with times move along with the music, until a finger moves them. Tapping one plays from there. */
@Composable
internal fun LyricsLines(
    lyrics: Lyrics, look: LyricsLook, position: State<Long>, list: LazyListState, onSeek: (Long) -> Unit, modifier: Modifier = Modifier,
    pull: NestedScrollConnection? = null, entrance: Entrance = Entrance.Done,
) {
    val synced = lyrics.sync != Sync.NONE
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val start by remember(lyrics) { derivedStateOf { lyrics.activeStart(position.value) } }
    val target by remember(lyrics) { derivedStateOf { start?.let { s -> lyrics.lines.indexOfFirst { it.startMs == s } } ?: lyrics.lines.indexOfFirst { it.startMs != null } } }
    var following by remember(lyrics) { mutableStateOf(true) }
    val motion by rememberUpdatedState(look.style.motion)
    LaunchedEffect(list, lyrics) {
        list.interactionSource.interactions.collectLatest {
            if (it is DragInteraction.Start) following = false
            else if (it is DragInteraction.Stop || it is DragInteraction.Cancel) { delay(PAUSE_MS); following = true }
        }
    }
    // The line that is sung comes first, the others follow it on both sides.
    val middle = remember { target.coerceAtLeast(0) }
    BoxWithConstraints(modifier) {
        val height = maxHeight
        var first by remember(lyrics) { mutableStateOf(true) }
        val top = with(LocalDensity.current) { (FADE - look.style.gap.dp / 2).toPx().coerceAtLeast(0f) }
        if (synced) LaunchedEffect(list, lyrics, height, look) {
            snapshotFlow { if (following) target else -1 }.collectLatest { index ->
                if (index < 0) return@collectLatest
                list.center(index, top, smooth = !first && motion == Motion.GLIDE && !Nour.calm)
                first = false
            }
        }
        val padding = if (synced) PaddingValues(top = height * ANCHOR, bottom = height * (1 - ANCHOR)) else PaddingValues(vertical = 24.dp)
        LazyColumn(
            (if (pull == null) Modifier else Modifier.nestedScroll(pull)).fillMaxSize().dissolves(FADE, 52.dp), list, contentPadding = padding,
        ) {
            itemsIndexed(lyrics.lines) { index, line ->
                val active = synced && line.startMs != null && line.startMs == start
                val away = if (start == null) index - target + 1 else index - target
                LyricLine(
                    line, lyrics, look, measurer, active, if (synced) dim(away) else 1f, synced, position::value,
                    Modifier.arrives(entrance, abs(index - middle), Arrivals.Rise).fillMaxWidth().then(
                        line.startMs?.let { ms -> Modifier.clickable(onClickLabel = stringResource(R.string.play_from_here)) { following = true; onSeek(ms) } } ?: Modifier,
                    ).padding(horizontal = 24.dp, vertical = look.style.gap.dp / 2),
                )
            }
        }
        if (synced && !following) TextButton(
            stringResource(R.string.current_line), Modifier.align(Alignment.BottomCenter).padding(12.dp).background(Nour.colors.raised),
        ) { following = true }
    }
}

/** Lines lose their light with distance, and what was sung loses it sooner. */
private fun dim(away: Int): Float = when {
    away >= 0 -> when (away) { 0, 1 -> 1f; 2 -> 0.86f; 3 -> 0.74f; else -> 0.64f }
    away == -1 -> 0.74f
    else -> 0.64f
}

/**
 * Brings a line to its place. The lines change their size on the way, so the distance is measured again at every frame.
 * A line that is too long for its place begins at [top], because its first words are sung first.
 */
private suspend fun LazyListState.center(index: Int, top: Float, smooth: Boolean) {
    fun row() = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    fun distance() = row()?.let { minOf(it.size / 2f - layoutInfo.viewportSize.height * ANCHOR, -top) + it.offset - layoutInfo.viewportStartOffset } ?: 0f
    if (row() == null) {
        scrollToItem(index)
        withFrameNanos { }
    }
    scroll {
        var done = 0f
        if (smooth) animate(0f, 1f, animationSpec = Nour.settle()) { value, _ ->
            if (value > done && done < 1f) scrollBy(distance() * (value - done) / (1 - done))
            done = value
        }
        // The sizes settle one frame later than the way.
        repeat(2) { scrollBy(distance()); withFrameNanos { } }
        scrollBy(distance())
    }
}

/** One line in both of its shapes, broken at the same words so that it can turn from one into the other. */
private class LineShapes(val width: Int, val active: TextLayoutResult?, val quiet: TextLayoutResult)

private fun TextMeasurer.shapes(text: String, look: LyricsLook, width: Int, synced: Boolean): LineShapes {
    val room = Constraints(minWidth = width, maxWidth = width)
    if (!synced) return LineShapes(width, null, measure(AnnotatedString(text), look.quiet.copy(textDirection = TextDirection.Content), constraints = room))
    val active = measure(AnnotatedString(text), look.active.copy(textDirection = TextDirection.Content), constraints = room)
    val broken = (0 until active.lineCount).joinToString("\n") { text.substring(active.getLineStart(it), active.getLineEnd(it, visibleEnd = true)).trimEnd() }
    val direction = if (active.isRtl()) TextDirection.Rtl else TextDirection.Ltr
    return LineShapes(width, active, measure(AnnotatedString(broken), look.quiet.copy(textDirection = direction), constraints = room))
}

private fun TextLayoutResult.isRtl() = getParagraphDirection(0) == ResolvedTextDirection.Rtl

@Composable
private fun LyricLine(
    line: Line, lyrics: Lyrics, look: LyricsLook, measurer: TextMeasurer, active: Boolean, dim: Float, synced: Boolean, position: () -> Long,
    modifier: Modifier,
) {
    val still = look.style.motion == Motion.NONE
    val grown by animateFloatAsState(if (active) 1f else 0f, if (still) snap() else Nour.settle())
    val light by animateFloatAsState(dim, if (still) snap() else Nour.settle())
    val density = LocalDensity.current
    val cache = remember(line.text, look, synced, density, LocalLayoutDirection.current) { arrayOfNulls<LineShapes>(1) }
    fun shapes(width: Int) = cache[0]?.takeIf { it.width == width } ?: measurer.shapes(line.text, look, width, synced).also { cache[0] = it }
    Layout(
        modifier = modifier.semantics { text = AnnotatedString(line.text); if (active) selected = true }.drawBehind {
            val shapes = shapes(size.width.toInt())
            val big = shapes.active ?: return@drawBehind drawText(shapes.quiet, look.current)
            val rtl = big.isRtl()
            val pivot = Offset(
                when (look.style.align) { Align.START -> if (rtl) size.width else 0f; Align.CENTER -> size.width / 2; Align.END -> if (rtl) 0f else size.width }, 0f,
            )
            val zoom = lerp(LyricsLook.QUIET_SIZE, 1f, grown)
            if (grown < 1f) scale(zoom / LyricsLook.QUIET_SIZE, pivot) { drawText(shapes.quiet, look.others, alpha = light * (1 - grown)) }
            if (grown > 0f) scale(zoom, pivot) { drawActive(big, line, lyrics, look, position, grown, rtl) }
        },
    ) { _, constraints ->
        val shapes = shapes(constraints.maxWidth)
        val height = if (shapes.active == null) shapes.quiet.size.height else lerp(shapes.quiet.size.height, shapes.active.size.height, grown)
        layout(constraints.maxWidth, height) { }
    }
}

private fun rows(text: TextLayoutResult, around: Float) = Path().apply {
    for (row in 0 until text.lineCount) addRect(Rect(text.getLineLeft(row) - around, text.getLineTop(row), text.getLineRight(row) + around, text.getLineBottom(row)))
}

private fun DrawScope.drawActive(
    text: TextLayoutResult, line: Line, lyrics: Lyrics, look: LyricsLook, position: () -> Long, alpha: Float, rtl: Boolean,
) {
    if (line.text.isBlank()) return
    drawText(text, look.current, alpha = alpha)
    val block = look.style.highlight == Highlight.BLOCK
    val area = when {
        line.words.isNotEmpty() -> sung(text, line, lyrics, position())
        block -> text.getPathForRange(0, line.text.length)
        else -> null
    }
    // The area of a wrapped row reaches the edge of the screen; the block should end with its text.
    if (area != null && block) clipPath(rows(text, 6.dp.toPx())) { drawPath(area, look.sung, alpha) }
    if (area != null) clipPath(area) { drawText(text, if (block) look.background else look.sung, alpha = alpha) }
    if (look.style.highlight == Highlight.MARKER) {
        val w = 3.dp.toPx()
        drawRect(look.sung, Offset(if (rtl) size.width + 9.dp.toPx() else -9.dp.toPx() - w, 0f), Size(w, text.size.height.toFloat()), alpha)
    }
}

/** The part of a line that has been sung. A word fills up in the direction it is read. */
private fun sung(text: TextLayoutResult, line: Line, lyrics: Lyrics, position: Long): Path {
    val index = line.words.indexOfLast { it.startMs <= position }
    if (index < 0) return Path()
    val word = line.words[index]
    val end = lyrics.wordEnd(line, index)
    if (position >= end) return text.getPathForRange(0, word.end)
    val box = text.getPathForRange(word.start, word.end).getBounds()
    val width = box.width * (position - word.startMs) / (end - word.startMs).coerceAtLeast(1)
    val backwards = text.getBidiRunDirection(word.start) == ResolvedTextDirection.Rtl
    return text.getPathForRange(0, word.start).apply {
        addRect(if (backwards) Rect(box.right - width, box.top, box.right, box.bottom) else Rect(box.left, box.top, box.left + width, box.bottom))
    }
}
