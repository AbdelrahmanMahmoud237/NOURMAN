// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.os.SystemClock
import androidx.activity.FullyDrawnReporter
import androidx.activity.compose.LocalFullyDrawnReporterOwner
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.abdelrahmanmahmoud237.nourman.theme.Landing
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Sky
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberSky
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/*
 * How pages change. One page passes over the other as the moon passes over the sun: it comes in with a curved, glowing rim,
 * while the page below lags behind and goes dark. Both follow the finger and can be caught on the way.
 */

/** How much of its way the lower page moves along. */
private const val LAG = 0.3f

/** Knows when the screen was last touched. Work that would make a movement stutter waits until the finger rests. */
internal object Quiet {
    private var touched = 0L

    suspend fun wait() { while (SystemClock.uptimeMillis() - touched < 600) delay(150) }

    val Watch = Modifier.pointerInput(Unit) {
        awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touched = SystemClock.uptimeMillis() } }
    }
}

/** How long the first page takes to come to rest. */
private const val ARRIVAL_MS = 1500L

/**
 * Waits for a moment in which something can be built ahead: some time from now, and while no finger is on the screen. After the
 * start this begins only when the first page is there and rests, because nobody should wait for what they have not asked for.
 */
@Composable
internal fun rememberLull(): suspend (Long) -> Unit {
    val reporter = LocalFullyDrawnReporterOwner.current?.fullyDrawnReporter
    return remember(reporter) {
        { ms ->
            if (reporter.firstPage() && !Nour.calm) delay(ARRIVAL_MS)
            delay(ms)
            Quiet.wait()
        }
    }
}

/** Goes from 0 to 1 after the first page is there: for something small that comes last. */
@Composable
internal fun rememberDawn(): () -> Float {
    val reporter = LocalFullyDrawnReporterOwner.current?.fullyDrawnReporter
    val dawn = remember { Animatable(if (reporter?.isFullyDrawnReported == false) 0f else 1f) }
    LaunchedEffect(dawn) { if (reporter.firstPage() && !Nour.calm) delay(ARRIVAL_MS / 2); dawn.animateTo(1f, Nour.settle(900)) }
    return { dawn.value }
}

/** Waits until the first page after the start was drawn, if it was not. */
private suspend fun FullyDrawnReporter?.firstPage(): Boolean {
    if (this == null || isFullyDrawnReported) return false
    // Not every page tells when it is there.
    withTimeoutOrNull(3000) {
        suspendCancellableCoroutine { waiting ->
            val listener = { waiting.resume(Unit) }
            waiting.invokeOnCancellation { removeOnReportDrawnListener(listener) }
            addOnReportDrawnListener(listener)
        }
    }
    return true
}

/**
 * Waits until what is about to move was drawn once. That frame takes longest, because everything in it is new. A movement that
 * begins before it stands still first and then jumps to where it should be by now.
 */
internal suspend fun firstFrame() { if (!Nour.calm) repeat(2) { withFrameNanos { } } }

/** Where a page is while pages change. [covered] is how much of the lower page the upper one covers. */
internal class Passing(val upper: Boolean, val covered: Float) {
    val rests get() = upper && covered == 1f
    companion object {
        val Rest = Passing(true, 1f)
        /** Below a page that has arrived. It must be out of sight at once, because the background above it is not drawn any more. */
        fun below(covered: Float) = if (covered < 1f) Passing(false, covered) else null
    }
}

/** A circle that grows from [middle] until it holds a whole page, which is the middle third of the layer. */
private class Disc(private val middle: Offset, private val grown: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val page = size.width / 3
        val r = radius(Size(page, size.height), middle, grown)
        return Outline.Rounded(RoundRect(Rect(middle + Offset(page, 0f), r), CornerRadius(r)))
    }

    companion object {
        fun radius(size: Size, middle: Offset, grown: Float) =
            grown * hypot(maxOf(middle.x, size.width - middle.x), maxOf(middle.y, size.height - middle.y)) + 1
    }
}

/**
 * Places a page by its [passing]. Null puts it out of sight and reach. The upper page brings its own background along, which does
 * not move with it, so nothing jumps when it arrives. [origin] is where the pages begin on that background. A page that lies on
 * nothing draws it [always]. From a [disc] the page does not come from the side but grows out of that place. [beneath] is drawn
 * between the background and the page, which has come to x. The path is the area of the page with its curved edge.
 */
@Composable
private fun Modifier.passes(
    sky: Sky, ground: () -> Size, origin: () -> Offset, visible: Boolean, always: Boolean = false, disc: () -> Offset? = { null },
    beneath: DrawScope.(x: Float, area: Path?) -> Unit = { _, _ -> }, passing: () -> Passing?,
): Modifier {
    val colors = Nour.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val side = if (rtl) -1 else 1
    // The layer reaches a page further on both sides, because Android 8 cuts off what is clipped outside of it.
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 3 * constraints.maxWidth, maxWidth = 3 * constraints.maxWidth))
        val width = constraints.maxWidth
        layout(width, placeable.height) {
            val now = passing()
            when {
                now == null -> placeable.place(4 * width, 0)
                now.rests -> placeable.place(-width, 0)
                else -> placeable.placeWithLayer(-width, 0) {
                    val at = passing() ?: return@placeWithLayer
                    val from = disc()
                    if (from == null) translationX = side * width * if (at.upper) 1 - at.covered else -LAG * at.covered
                    else if (at.upper) {
                        clip = true
                        shape = Disc(from, at.covered)
                    }
                    if (!at.upper) {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        alpha = 1 - 0.72f * at.covered
                    }
                }
            }
        }
    }.drawWithCache {
        val rim = Path()
        val page = size.width / 3
        val band = 64.dp.toPx()
        val dark = Brush.horizontalGradient(
            listOf(Color.Transparent, colors.shadow.copy(alpha = 0.75f)), if (rtl) page + band else -band, if (rtl) page else 0f,
        )
        val inside = Brush.horizontalGradient(listOf(colors.shadow, Color.Transparent), if (rtl) page else 0f, if (rtl) page - 2 * band else 2 * band)
        /** The background stays where it is on the screen while the page moves. */
        fun DrawScope.background(x: Float) {
            val from = origin()
            val whole = ground()
            inset(-from.x - x, -from.y, size.width + from.x + x - whole.width, size.height + from.y - whole.height) { with(sky) { draw() } }
        }
        fun DrawScope.passing(at: Passing) {
            if (at.rests || disc() != null) {
                if (always || !at.rests && at.upper) clipRect { background(0f) }
                return beneath(0f, null)
            }
            if (!at.upper) {
                if (always) clipRect { background(-side * LAG * size.width * at.covered) }
                return
            }
            val x = side * size.width * (1 - at.covered)
            val glow = sin(at.covered * PI.toFloat()).coerceAtLeast(0f)
            drawRect(dark, Offset(if (rtl) size.width else -band, 0f), Size(band, size.height), alpha = glow)
            val bulge = rim(rim, at.covered, rtl)
            rim.lineTo(if (rtl) 0f else size.width, size.height)
            rim.lineTo(if (rtl) 0f else size.width, 0f)
            rim.close()
            clipPath(rim) { background(x) }
            // What is on its way to this page lies below the rim, which crosses it like the shadow in an eclipse.
            beneath(x, rim)
            clipPath(rim) { translate(bulge) { drawRect(inside, Offset(if (rtl) size.width - 2 * band else 0f, 0f), Size(2 * band, size.height), alpha = 1 - at.covered) } }
            rim(rim, at.covered, rtl)
            drawPath(rim, colors.accent, 0.14f * glow, Stroke(12.dp.toPx()))
            drawPath(rim, colors.accent, (glow * 3).coerceAtMost(1f), Stroke(2.dp.toPx()))
        }
        onDrawWithContent {
            val at = passing() ?: return@onDrawWithContent
            inset(page, 0f) { passing(at) }
            drawContent()
        }
    }.layout { measurable, constraints ->
        val width = constraints.maxWidth / 3
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, placeable.height) { placeable.place(width, 0) }
    }.then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
        .focusProperties { onEnter = { if (passing() == null) cancelFocusChange() } }.focusGroup()
}

/** The edge of the page that comes. It is straight at both ends of the way and bulges most in the middle, as far as the returned number. */
private fun DrawScope.rim(path: Path, covered: Float, rtl: Boolean): Float {
    val edge = if (rtl) size.width else 0f
    val bulge = size.width * 0.13f * sin(covered * PI.toFloat()) * if (rtl) 1 else -1
    path.rewind()
    path.moveTo(edge, 0f)
    path.quadraticTo(edge + 2 * bulge, size.height / 2, edge, size.height)
    return bulge
}

/** What lies behind all pages of the library. */
internal class Ground {
    var coordinates: LayoutCoordinates? = null
    var size by mutableStateOf(Size.Zero)

    fun of(child: LayoutCoordinates): Offset = coordinates?.takeIf { it.isAttached && child.isAttached }?.localPositionOf(child) ?: Offset.Zero
}

internal val LocalGround = staticCompositionLocalOf { Ground() }

/** How strong the light behind the library is, and where it begins. */
@Composable
internal fun librarysky() = rememberSky((-120).dp, 0.16f)

/** The whole area the background of the pages in it belongs to, although they cover only a part of it. */
@Composable
internal fun Ground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val ground = remember { Ground() }
    CompositionLocalProvider(LocalGround provides ground) {
        Box(modifier.onGloballyPositioned { ground.coordinates = it; ground.size = Size(it.size.width.toFloat(), it.size.height.toFloat()) }, content = content)
    }
}

/** Pages beside each other, of which one is open. */
@Stable
class DeckState internal constructor(private val scope: CoroutineScope, first: Int, private val fling: Float) {
    /** The page that is open. While pages change, it is the one that was open before. */
    var page by mutableIntStateOf(first)
        private set
    /** The page that can be seen as well while pages change, or -1. */
    var other by mutableIntStateOf(NONE)
        private set
    /** How much of the other page has come, from 0 to 1. Negative if it comes from where lines begin. */
    var offset by mutableFloatStateOf(0f)
        private set
    /** Where the deck rests or is heading. */
    var goal by mutableIntStateOf(first)
        private set
    internal var width = 1f
    internal var count = 1
    private var moving by mutableStateOf<Job?>(null)

    val isMoving get() = moving != null

    /** The place between the pages, for marks that move along. */
    val place get() = if (other == NONE) page + offset else lerp(page.toFloat(), other.toFloat(), abs(offset))

    /** Opens page number [to]. From far away it comes directly, without the pages between. */
    fun go(to: Int) {
        if (to == goal || to !in 0 until count) return
        goal = to
        if (to == page) return settle(0f, 0f)
        if (to != other) {
            // Another page is on its way already. It is taken as arrived if most of it is there.
            if (other != NONE && abs(offset) > 0.5f) page = other
            offset = 0f
            other = to
            return settle(if (to > page) 1f else -1f, 0f, waits = true)
        }
        settle(if (to > page) 1f else -1f, 0f)
    }

    /** Shows page number [to] at once. */
    fun put(to: Int) {
        moving?.cancel()
        moving = null
        page = to
        goal = to
        other = NONE
        offset = 0f
    }

    /** [delta] is positive towards the end of the line. */
    internal fun drag(delta: Float) {
        moving?.cancel()
        moving = null
        var now = offset - delta / width
        if (other == NONE || now * offset <= 0) other = neighbor(now)
        // Behind the last page is nothing. The deck gives a little and holds.
        if (other == NONE) { offset = (offset - 0.2f * delta / width).coerceIn(-0.08f, 0.08f); return }
        if (abs(now) >= 1f) {
            page = other
            now -= sign(now)
            other = neighbor(now)
        }
        offset = now
    }

    /** The back gesture of Android lets page number [to] look in. */
    internal fun pull(to: Int, progress: Float) {
        if (isMoving || to == page || to !in 0 until count) return
        other = to
        offset = (if (to > page) 0.45f else -0.45f) * progress
    }

    internal fun letGo() { if (!isMoving) settle(0f, 0f) }

    private fun neighbor(side: Float) = (if (side > 0) page + 1 else if (side < 0) page - 1 else NONE).takeIf { it in 0 until count } ?: NONE

    /** A quick flick decides by its direction, a slow release by how far the page has come. */
    internal fun release(velocity: Float) {
        val to = when {
            other == NONE -> 0f
            abs(velocity) > fling -> if ((velocity < 0) == (offset > 0)) sign(offset) else 0f
            abs(offset) > 0.45f -> sign(offset)
            else -> 0f
        }
        goal = if (to == 0f) page else other
        settle(to, -velocity / width)
    }

    private fun settle(to: Float, velocity: Float, waits: Boolean = false) {
        moving?.cancel()
        moving = scope.launch {
            if (waits) firstFrame()
            animate(offset, to, velocity, Nour.glide()) { value, _ -> offset = value }
            if (to != 0f) page = other
            offset = 0f
            other = NONE
            moving = null
        }
    }

    /** Lets a row of covers on a page be moved to its end, and then the page. */
    internal fun connection(side: Int) = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (offset == 0f || available.x == 0f || source != NestedScrollSource.UserInput) return Offset.Zero
            drag(available.x * side)
            return Offset(available.x, 0f)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.x == 0f || source != NestedScrollSource.UserInput) return Offset.Zero
            drag(available.x * side)
            return Offset(available.x, 0f)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (offset == 0f) return Velocity.Zero
            release(available.x * side)
            return available
        }
    }

    internal companion object { const val NONE = -1 }
}

/** Begins anew at [page] when the [pages] are others. */
@Composable
internal fun rememberDeckState(page: Int, pages: Any?): DeckState {
    val scope = rememberCoroutineScope()
    val fling = with(LocalDensity.current) { 350.dp.toPx() }
    return remember(pages) { DeckState(scope, page, fling) }
}

/**
 * Shows page [DeckState.page] of [keys]. [onPage] is told when a finger brought another one. The pages beside it are built while
 * nothing happens on the screen, so that they are ready when they are needed. [content] gets whether its page can be seen.
 */
@Composable
internal fun <K : Any> Deck(state: DeckState, keys: List<K>, swipes: Boolean, onPage: (Int) -> Unit, modifier: Modifier = Modifier, content: @Composable (key: K, visible: Boolean) -> Unit) {
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val holder = rememberSaveableStateHolder()
    val ground = LocalGround.current
    val sky = librarysky()
    var origin by remember { mutableStateOf(Offset.Zero) }
    var near by remember { mutableStateOf(emptySet<Int>()) }
    val lull = rememberLull()
    state.count = keys.size
    LaunchedEffect(state.goal) { onPage(state.goal) }
    LaunchedEffect(state.page, state.other, keys.size) {
        if (state.other != DeckState.NONE) return@LaunchedEffect
        near = near.filterTo(HashSet()) { abs(it - state.page) <= 1 }
        for (page in listOf(state.page + 1, state.page - 1)) if (page in keys.indices && page !in near) {
            lull(500)
            near = near + page
        }
    }
    val connection = remember(state, side) { state.connection(side) }
    Box(
        modifier.onGloballyPositioned { state.width = it.size.width.coerceAtLeast(1).toFloat(); if (state.offset == 0f) origin = ground.of(it) }.clipToBounds()
            .then(if (!swipes) Modifier else Modifier.nestedScroll(connection).draggable(
                rememberDraggableState { state.drag(it * side) }, Orientation.Horizontal, startDragImmediately = state.isMoving, onDragStopped = { state.release(it * side) },
            )),
    ) {
        for (page in keys.indices) if (page == state.page || page == state.other || page in near) key(keys[page]) {
            val visible = page == state.page || page == state.other
            holder.SaveableStateProvider(keys[page].toString()) {
                Box(Modifier.passes(sky, { ground.size }, { origin }, visible) {
                    val offset = state.offset
                    when {
                        page == state.page -> if (offset == 0f || state.other == DeckState.NONE) Passing.Rest else if (offset > 0) Passing.below(offset) else Passing(true, 1 + offset)
                        page != state.other -> null
                        offset >= 0 -> Passing(true, offset)
                        else -> Passing.below(1 + offset)
                    }
                }) { content(keys[page], visible) }
            }
        }
    }
}

/** The pages that lie on top of each other. Only the uppermost can be seen, and the one below it while one comes or goes. */
@Stable
internal class StageState(private val scope: CoroutineScope, first: String) {
    var over by mutableStateOf(first)
    var under by mutableStateOf<String?>(null)
    /** How much of [under] is covered by [over]. */
    var covered by mutableFloatStateOf(1f)
    private var keys = listOf(first)
    private var moving: Job? = null

    /** Brings the last of [now] to the top. [left] is told which page has gone for good. */
    fun show(now: List<String>, left: (String) -> Unit) {
        val top = now.last()
        val before = keys
        keys = now
        when {
            top == over -> if (covered < 1f || under != null) settle(1f) { under = null }
            top in before -> {
                under = top
                settle(0f) {
                    val gone = over
                    over = top
                    under = null
                    covered = 1f
                    left(gone)
                }
            }
            else -> {
                under = over
                over = top
                covered = 0f
                settle(1f, waits = true) { under = null }
            }
        }
    }

    /** The finger pulls the uppermost page away. */
    fun pull(progress: Float) {
        moving?.cancel()
        under = keys.getOrNull(keys.size - 2) ?: return
        covered = 1 - 0.55f * progress
    }

    fun letGo() = settle(1f) { under = null }

    private fun settle(to: Float, waits: Boolean = false, then: () -> Unit) {
        moving?.cancel()
        moving = scope.launch {
            if (waits) firstFrame()
            animate(covered, to, 0f, Nour.settle(if (to == 1f) 440 else 340)) { value, _ -> covered = value }
            then()
        }
    }
}

/**
 * Shows the last of [stack]. When it grows or shrinks, one page passes over the other, and the cover that was tapped flies to its
 * place on the new page. Pages that are [round] grow out of what was tapped instead. The first page stays built all the time.
 * [onBack] goes one page back, or is null where that is not possible. [frame] is around each page together with its background.
 */
@Composable
internal fun <T : Any> Stage(
    stack: List<T>, key: (T) -> String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, round: (T) -> Boolean = { false },
    frame: @Composable (T, @Composable () -> Unit) -> Unit = { _, page -> page() }, content: @Composable (T) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val holder = rememberSaveableStateHolder()
    val ground = LocalGround.current
    val known = remember { HashMap<String, T>() }
    val keys = stack.map(key)
    // Pages that are leaving are drawn from what was last known about them.
    stack.forEachIndexed { i, page -> known[keys[i]] = page }
    val state = remember { StageState(scope, keys.last()) }
    val flights = remember { Flights(state) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(keys) {
        state.show(keys) { gone -> if (gone !in keys) { known.remove(gone); holder.removeState(gone); flights.forget(gone) } }
    }
    PredictiveBackHandler(onBack != null) { events ->
        try {
            events.collect { state.pull(it.progress) }
            onBack?.invoke()
        } catch (e: CancellationException) {
            state.letGo()
            throw e
        }
    }
    val covers = LocalCovers.current
    val accent = Nour.colors.accent
    fun disc() = if (state.under != null && known[state.over]?.let(round) == true) flights.opened else null
    CompositionLocalProvider(LocalFlights provides flights) {
        Box(modifier.onGloballyPositioned { flights.stage = it; origin = ground.of(it) }.clipToBounds().drawWithContent {
            drawContent()
            val middle = disc() ?: return@drawWithContent
            val light = sin(state.covered * PI.toFloat()).coerceAtLeast(0f)
            val radius = Disc.radius(size, middle, state.covered)
            drawCircle(accent, radius, middle, 0.14f * light, Stroke(12.dp.toPx()))
            drawCircle(accent, radius, middle, (3 * light).coerceAtMost(1f), Stroke(2.dp.toPx()))
        }) {
            for (name in listOfNotNull(keys.first(), state.under, state.over).distinct()) key(name) {
                val page = known[name]
                // A page that has gone may still be drawn once more before it is taken away. Compose needs the same calls either way.
                if (page != null) frame(page) {
                    holder.SaveableStateProvider(name) {
                        val visible = name == state.over || name == state.under
                        val sky = librarysky()
                        val spot = remember { PageSpot(name) }
                        CompositionLocalProvider(LocalPage provides spot) {
                            Box(Modifier.fillMaxSize().passes(
                                sky, { ground.size }, { origin }, visible, always = true, ::disc,
                                beneath = { x, area -> if (name == state.over) with(flights) { draw(covers, x, area) } },
                            ) {
                                when (name) {
                                    state.over -> if (state.under == null) Passing.Rest else Passing(true, state.covered)
                                    state.under -> Passing.below(state.covered)
                                    else -> null
                                }
                            }.blocks { state.over != name }.onPlaced { spot.coordinates = it }) { content(page) }
                        }
                    }
                }
            }
        }
    }
}

/** A page that is going, or is not there yet, must not take any touches. */
private fun Modifier.blocks(blocked: () -> Boolean) = pointerInput(Unit) {
    awaitPointerEventScope { while (true) { val event = awaitPointerEvent(PointerEventPass.Initial); if (blocked()) event.changes.forEach { it.consume() } } }
}

/** The page on the [Stage] something belongs to. */
internal class PageSpot(val name: String) { var coordinates: LayoutCoordinates? = null }

internal val LocalPage = compositionLocalOf { PageSpot("") }

/** Covers on their way from where they were tapped to the top of the page they open, and back again. */
@Stable
internal class Flights(private val state: StageState?) {
    private class Flight(val art: String, val image: ImageBitmap, val from: Rect, val round: Boolean)
    var stage: LayoutCoordinates? = null
    private val flights = mutableStateMapOf<String, Flight>()
    /** Where the cover of each page is on that page. */
    private val places = mutableStateMapOf<String, Rect>()
    private val veils = mutableStateMapOf<String, Veil>()
    private val clip = Path()
    /** Where round pages grow from. */
    var opened = Offset.Zero
        private set

    /** Remembers that the cover [art] was tapped at the place of [cover], which will open the page [to]. */
    fun depart(to: String, art: String?, image: ImageBitmap?, cover: LayoutCoordinates?, round: Boolean = false) {
        val stage = stage ?: return
        if (art == null || image == null || cover?.isAttached != true || Nour.calm) return
        flights[to] = Flight(art, image, stage.localBoundingBoxOf(cover, false), round)
    }

    /** The next round page grows out of the middle of [button]. */
    fun open(button: LayoutCoordinates?) {
        val stage = stage ?: return
        if (button?.isAttached == true) opened = stage.localBoundingBoxOf(button, false).center
    }

    fun land(page: String, place: Rect) { if (places[page] != place) places[page] = place }

    /** The shade over the picture of [page] and the area it lies on. */
    fun shade(page: String, veil: Veil?) { if (veil == null) veils.remove(page) else veils[page] = veil }

    fun forget(page: String) { flights.remove(page); places.remove(page); veils.remove(page) }

    /** Whether so much of [page] is there that what lies on it may come in. */
    fun hasCome(page: String) = state == null || state.over != page || state.under == null || state.covered > 0.5f

    /** Whether the cover of [page] is in the air, so that it must not be drawn anywhere else. */
    fun isAway(page: String) = state != null && state.under != null && state.over == page && page in flights && page in places

    /** Draws the cover on its way. The page it belongs to is at [x] and covers [area]. */
    fun DrawScope.draw(covers: Covers, x: Float, area: Path?) {
        val page = state?.over ?: return
        if (!isAway(page)) return
        val flight = flights[page] ?: return
        val to = places[page] ?: return
        val image = covers.cached(flight.art, Covers.Size.FULL) ?: flight.image
        // Up and down at another pace than sideways: the cover flies in an arc.
        val way = state.covered
        val across = Landing.transform(way)
        val left = lerp(flight.from.left, to.left, across) - x
        val top = lerp(flight.from.top, to.top, way)
        val at = Rect(left, top, left + lerp(flight.from.width, to.width, across), top + lerp(flight.from.height, to.height, across))
        if (flight.round) {
            clip.rewind()
            clip.addOval(at)
            clipPath(clip) { crop(image, at) }
        } else crop(image, at)
        val veil = veils[page] ?: return
        if (area == null) with(veil) { draw(0f) } else clipPath(area) { with(veil) { draw(0.13f * size.width) } }
    }
}

/** Keeps the clock and the buttons readable at the top of a picture and, with a [foot], the title at its lower edge. [place] is the picture on its page. */
internal class Veil(private val place: Rect, private val surface: Color, high: Float, private val foot: Boolean) {
    private val top = high.coerceAtMost(place.height)
    private val start = place.top + place.height * 0.36f
    private val above = Brush.verticalGradient(0f to surface.copy(alpha = 0.72f), 0.6f to surface.copy(alpha = 0.42f), 1f to surface.copy(alpha = 0f), startY = place.top, endY = place.top + top)
    private val below = Brush.verticalGradient(0f to surface.copy(alpha = 0f), 0.55f to surface.copy(alpha = 0.62f), 1f to surface.copy(alpha = 0.92f), startY = start, endY = place.bottom)

    /** While the page is on its way, the shade reaches as far as its curved edge, which is up to [more] outside. */
    fun DrawScope.draw(more: Float) {
        drawRect(above, Offset(place.left - more, place.top), Size(place.width + 2 * more, top))
        if (foot) drawRect(below, Offset(place.left - more, start), Size(place.width + 2 * more, place.bottom - start))
    }

    override fun equals(other: Any?) = other is Veil && other.place == place && other.surface == surface && other.top == top && other.foot == foot
    override fun hashCode() = place.hashCode()
}

internal val LocalFlights = staticCompositionLocalOf { Flights(null) }

/** Fills [place] with the middle of [image]. */
internal fun DrawScope.crop(image: ImageBitmap, place: Rect, alpha: Float = 1f) {
    val scale = maxOf(place.width / image.width, place.height / image.height)
    if (scale <= 0f || !scale.isFinite()) return
    val width = (place.width / scale).roundToInt().coerceIn(1, image.width)
    val height = (place.height / scale).roundToInt().coerceIn(1, image.height)
    drawImage(
        image, IntOffset((image.width - width) / 2, (image.height - height) / 2), IntSize(width, height),
        IntOffset(place.left.roundToInt(), place.top.roundToInt()), IntSize(place.width.roundToInt(), place.height.roundToInt()), alpha, filterQuality = FilterQuality.Low,
    )
}

/** Where the cover of the page [to] is tapped. It is not drawn here while it flies. */
@Composable
internal fun Modifier.departs(to: String, holds: (LayoutCoordinates) -> Unit): Modifier {
    val flights = LocalFlights.current
    return onPlaced(holds).drawWithContent { if (!flights.isAway(to)) drawContent() }
}

/** Whether most of this page has arrived, so that what lies on it may come in. */
@Composable
internal fun hasCome(): Boolean {
    val flights = LocalFlights.current
    val page = LocalPage.current.name
    val come by remember(flights, page) { derivedStateOf { flights.hasCome(page) } }
    return come
}

/** Where the cover of this page comes to rest. */
@Composable
internal fun Modifier.lands(): Modifier {
    val flights = LocalFlights.current
    val spot = LocalPage.current
    return onGloballyPositioned { cover -> spot.coordinates?.takeIf { it.isAttached }?.let { flights.land(spot.name, it.localBoundingBoxOf(cover, false)) } }
        .drawWithContent { if (!flights.isAway(spot.name)) drawContent() }
}
