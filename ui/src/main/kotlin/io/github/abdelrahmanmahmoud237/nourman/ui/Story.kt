// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.animation.ValueAnimator
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrival
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Landing
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.PlayPause
import io.github.abdelrahmanmahmoud237.nourman.theme.SignButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sqrt

/*
 * A year in parts that follow each other by themselves, like the tracks of a record. A small moon travels over the horizon below
 * them and tells how far the review has come. A tap goes on or back, holding stops the time, and the buttons do the same.
 */

/** The seconds since a part began. They drive everything that moves in it, and stop once all is at its place. */
@Stable
internal class Show(over: Boolean) {
    var time by mutableFloatStateOf(if (over) END else 0f)
        private set

    /** How far something has come that begins at second [from] and takes [length] seconds. */
    fun progress(from: Float, length: Float = 0.8f): Float = Landing.transform(((time - from) / length).coerceIn(0f, 1f))

    /** The same for something that gathers speed first, as large things do. */
    fun glide(from: Float, length: Float): Float = ((time - from) / length).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    suspend fun run() {
        var last = withFrameNanos { it }
        while (time < END) withFrameNanos { now ->
            time = (time + ((now - last) / 1e9f).coerceIn(0f, 0.1f)).coerceAtMost(END)
            last = now
        }
    }

    companion object { const val END = 14f }
}

/** Whether this [second] has come. */
@Composable
internal fun Show.reached(second: Float): Boolean {
    val come by remember(this, second) { derivedStateOf { time >= second } }
    return come
}

/** Comes in at second [from]. */
@Composable
internal fun Modifier.comes(show: Show, from: Float, how: Arrival = Arrivals.Rise, length: Float = 0.8f): Modifier {
    if (show.reached(from + length)) return this
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    return graphicsLayer { with(how) { at(1 - show.progress(from, length), side) } }
}

/** What moves a review on. */
@Stable
internal class Story {
    /** How much of the time of part number [part] has passed. */
    var clock by mutableFloatStateOf(0f)
    var part by mutableIntStateOf(0)
    /** The user has stopped it. */
    var paused by mutableStateOf(false)
    /** A finger rests on the screen. */
    var held by mutableStateOf(false)
    /** The user points at something in a picture. */
    var points by mutableStateOf(false)
}

/**
 * Whether reviews may go on by themselves. Not where things should not move, and not with a screen reader, because nobody could
 * tell when it has read everything.
 */
@Composable
private fun runsAlone(): Boolean {
    val reader = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    return !Nour.calm && ValueAnimator.areAnimatorsEnabled() && !reader.isTouchExplorationEnabled
}

/** The review of [year]. A sheet over everything else. */
@Composable
internal fun OrbitScreen(model: LibraryViewModel, connection: PlayerConnection, year: Int, sheet: SheetState, auto: Boolean = runsAlone()) {
    val words = rememberWords()
    val today = remember { LocalDate.now() }
    val orbit by produceState(model.statistics.knownOrbit(year, today), year) { value = model.statistics.orbit(year, today) }
    val chapters = orbit?.chapters?.ifEmpty { null } ?: listOf(Chapter.OPENING)
    val deck = rememberDeckState(0, year)
    val story = remember(year) { Story() }
    val come = sheet.hasCome()
    val still = Nour.calm || !ValueAnimator.areAnimatorsEnabled()
    val rests by remember(deck) { derivedStateOf { deck.other == DeckState.NONE && deck.offset == 0f && !deck.isMoving } }
    val part = chapters[deck.page.coerceAtMost(chapters.lastIndex)]
    val runs = auto && orbit != null && chapters.size > 1 && rests && sheet.restsOpen && !story.paused && !story.held && !story.points && part.seconds > 0
    LaunchedEffect(deck.page, runs) {
        if (story.part != deck.page) {
            story.part = deck.page
            story.clock = 0f
            story.points = false
        }
        if (!runs) return@LaunchedEffect
        // Not an animation, because without animations all parts would fly by at once.
        var last = withFrameNanos { it }
        while (story.clock < 1f) withFrameNanos { now ->
            story.clock = (story.clock + ((now - last) / 1e9f).coerceIn(0f, 0.1f) / part.seconds).coerceAtMost(1f)
            last = now
        }
        deck.go(deck.page + 1)
    }
    // Nobody touches the screen for a while, but it is being looked at.
    val view = LocalView.current
    DisposableEffect(runs) {
        view.keepScreenOn = runs
        onDispose { view.keepScreenOn = false }
    }
    Ground(Modifier.fillMaxSize().nightSky((-120).dp, 0.16f).dragsSheet(sheet)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().sidesPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Icons.Down, stringResource(R.string.close), onClick = sheet::close)
                // The first part says it in large letters.
                Box(Modifier.weight(1f).padding(end = 48.dp).graphicsLayer { alpha = deck.place.coerceIn(0f, 1f) }, Alignment.Center) {
                    Text(stringResource(R.string.orbit, words.year(LocalDate.of(year, 1, 1))), style = Nour.type.small, color = Nour.colors.muted)
                }
            }
            val shown = orbit
            if (shown != null && shown.chapters.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Alignment.Center) { Note(stringResource(R.string.orbit_too_little)) }
                return@Column
            }
            val direction = LocalLayoutDirection.current
            // Time runs from left to right in every language.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Deck(deck, chapters, true, {}, Modifier.weight(1f).fillMaxWidth().nestedScroll(sheet.listConnection).touches(story) { back -> deck.go(deck.goal + if (back) -1 else 1) }) { chapter, visible ->
                    val index = chapters.indexOf(chapter)
                    val here by remember(index) { derivedStateOf { abs(deck.place - index) < 0.4f } }
                    var seen by remember { mutableStateOf(false) }
                    LaunchedEffect(here && come, visible) { if (here && come) seen = true else if (!visible) seen = false }
                    val name = stringResource(chapter.title)
                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                        // Everything begins anew when a part is opened again.
                        key(seen) {
                            val show = remember { Show(still) }
                            if (seen) LaunchedEffect(show) { show.run() }
                            Box(Modifier.fillMaxSize().then(if (Nour.calm || chapter.hasText) Modifier else Modifier.starry(index, Nour.colors.text)).sidesPadding().semantics { if (here) paneTitle = name }) {
                                Part(chapter, shown, year, show, story, words, model, connection)
                            }
                        }
                    }
                }
                Horizon(deck, story, chapters, runs)
            }
        }
    }
}

/** A tap goes back at the side where it began, and on everywhere else. A finger that rests stops the time. */
private fun Modifier.touches(story: Story, onTap: (back: Boolean) -> Unit) = pointerInput(story) {
    awaitEachGesture {
        val down = awaitFirstDown()
        story.held = true
        try {
            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
            if (up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) onTap(up.position.x < size.width * 0.3f)
        } finally { story.held = false }
    }
}

/** The way through the review: the edge of a planet with a mark for each part, and a small moon that travels over it. */
@Composable
private fun Horizon(deck: DeckState, story: Story, chapters: List<Chapter>, runs: Boolean) {
    val colors = Nour.colors
    val count = chapters.size
    val now = deck.goal.coerceAtMost(count - 1)
    val last = now == count - 1
    val name = stringResource(R.string.chapter_of, now + 1, count, stringResource(chapters[now].title))
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().drawWithCache {
        val top = 12.dp.toPx()
        val arch = 24.dp.toPx()
        val side = 24.dp.toPx()
        // The circle that goes through both corners and is as high as the arch in the middle.
        val r = (size.width * size.width / 4 + arch * arch) / (2 * arch)
        fun ground(x: Float) = top + r - sqrt(r * r - (x - size.width / 2) * (x - size.width / 2))
        fun at(part: Float) = lerp(side, size.width - side, part / count).let { Offset(it, ground(it)) }
        val sweep = 2 * asin(size.width / 2 / r) * 180 / PI.toFloat()
        val edge = Path().apply { arcTo(Rect(Offset(size.width / 2, top + r), r), -90 - sweep / 2, sweep, true) }
        val planet = Path().apply { addPath(edge); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        val reach = 90.dp.toPx()
        val glow = Brush.radialGradient(listOf(colors.accent.copy(alpha = 0.22f), Color.Transparent), Offset.Zero, reach)
        onDrawBehind {
            val place = (deck.place + (if (story.part == deck.page) story.clock else 0f) * (1 - abs(deck.offset))).coerceIn(0f, count.toFloat())
            val moon = at(place)
            drawPath(planet, colors.raised)
            clipPath(planet) { translate(moon.x, moon.y) { drawCircle(glow, reach, Offset.Zero) } }
            drawPath(edge, colors.line, style = Stroke(1.dp.toPx()))
            clipRect(right = moon.x) { drawPath(edge, colors.text, style = Stroke(1.5.dp.toPx())) }
            for (i in 0 until count) at(i.toFloat()).let { drawLine(if (i <= place) colors.text else colors.muted, it, it - Offset(0f, 5.dp.toPx()), 1.dp.toPx()) }
            drawCircle(colors.surface, 7.dp.toPx(), moon)
            drawCircle(colors.accent, 4.5.dp.toPx(), moon)
        }
    }) {
        // The way can be touched as well.
        Box(Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = name; liveRegion = LiveRegionMode.Polite }.pointerInput(count) {
            fun part(x: Float) = ((x - 24.dp.toPx()) / (size.width - 48.dp.toPx()) * count).toInt().coerceIn(0, count - 1)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var chosen = part(down.position.x)
                deck.go(chosen)
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    val part = part(change.position.x)
                    if (part != chosen) { chosen = part; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); deck.go(part) }
                    change.consume()
                    if (!change.pressed) break
                }
            }
        })
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 4.dp), Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            IconButton(Icons.Back, stringResource(R.string.chapter_before), enabled = now > 0) { deck.go(now - 1) }
            // Where nothing goes on by itself, there is nothing to stop. At the end it can begin again.
            if (last && count > 1) IconButton(Icons.Repeat, stringResource(R.string.chapter_again)) { deck.go(0) }
            else SignButton(stringResource(if (story.paused) R.string.chapter_continue else R.string.chapter_pause), onClick = { story.paused = !story.paused }) { PlayPause(!story.paused, colors.text) }
            IconButton(Icons.Forward, stringResource(R.string.chapter_after), enabled = !last) { deck.go(now + 1) }
        }
    }
}
