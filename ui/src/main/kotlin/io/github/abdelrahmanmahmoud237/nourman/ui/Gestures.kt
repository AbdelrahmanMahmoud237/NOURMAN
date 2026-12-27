// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.abdelrahmanmahmoud237.nourman.theme.Glyph
import io.github.abdelrahmanmahmoud237.nourman.theme.LiveIcon
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A layer that is dragged up over the screen and down again. It is always exactly under the finger, can be caught
 * while it is moving, and slows down to a stop without bouncing.
 */
@Stable
class SheetState internal constructor(private val scope: CoroutineScope, open: Boolean, private val fling: Float) {
    private val position = Animatable(if (open) 1f else 0f).apply { updateBounds(0f, 1f) }
    private var moving: Job? = null

    /** How far the sheet travels, in pixels. */
    var travel by mutableFloatStateOf(1f)

    /** 0 is closed, 1 is open. */
    val fraction get() = position.value
    val isMoving get() = position.isRunning

    /** Where the sheet rests, or is heading. */
    var isOpen by mutableStateOf(open)
        private set

    /**
     * True once the sheet has arrived. What it covers, or is covered by it, may leave the screen only then: a drag ends
     * without a word when the thing under the finger goes away.
     */
    val restsOpen get() = isOpen && fraction == 1f
    val restsClosed get() = !isOpen && fraction == 0f

    fun open() = settle(true)
    fun close() = settle(false)

    internal fun drag(delta: Float) { scope.launch { position.snapTo((position.value - delta / travel).coerceIn(0f, 1f)) } }

    /** A quick flick decides by its direction, a slow release by how far the sheet has come. */
    internal fun release(velocity: Float) = settle(
        when {
            abs(velocity) > fling -> velocity < 0
            isOpen -> fraction > 0.75f
            else -> fraction > 0.25f
        },
        velocity,
    )

    /** The back gesture shows a little of what is behind the sheet, before the finger is lifted. */
    internal fun pull(progress: Float) { scope.launch { position.snapTo(1 - 0.14f * progress) } }
    internal fun letGo() = settle(isOpen)

    /** [velocity] is what the finger left with, in pixels per second downwards. */
    private fun settle(open: Boolean, velocity: Float = 0f) {
        val to = if (open) 1f else 0f
        val rested = position.value == 1 - to && !position.isRunning
        isOpen = open
        moving?.cancel()
        moving = scope.launch {
            if (rested) firstFrame()
            position.animateTo(to, if (velocity == 0f) Nour.settle(420) else Nour.glide(), -velocity / travel)
            // A flick against the way it goes can end at the wrong side.
            if (position.value != to) position.animateTo(to, Nour.settle())
        }
    }

    /** Lets a list inside the sheet pull it down once the list is at its top. */
    internal val listConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (fraction == 1f || available.y >= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
            drag(available.y)
            return Offset(0f, available.y)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
            drag(available.y)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (fraction == 1f) return Velocity.Zero
            release(available.y)
            return available
        }
    }
}

/**
 * Lets [follower] have what is left when the lists inside have come to their end, but only while a finger moves them. Screen readers,
 * the wheel of a mouse and the keys of a keyboard scroll as well, but they never let go: what they pulled would stay halfway.
 */
@Composable
internal fun Modifier.followsLists(follower: NestedScrollConnection): Modifier {
    val hand = remember(follower) { Hand(follower) }
    return pointerInput(hand) { hand.watch(this) }.nestedScroll(hand)
}

private class Hand(private val follower: NestedScrollConnection) : NestedScrollConnection by follower {
    private var isThere = false

    suspend fun watch(input: PointerInputScope) = coroutineScope {
        var leaving: Job? = null
        input.awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }) { leaving?.cancel(); isThere = true }
                // A list hears of the last movement a little later than this.
                else if (isThere && leaving?.isActive != true) leaving = launch { delay(100); isThere = false }
            }
        }
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (isThere) follower.onPreScroll(available, source) else Offset.Zero
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        if (isThere) follower.onPostScroll(consumed, available, source) else Offset.Zero
}

@Composable
fun rememberSheetState(): SheetState {
    val scope = rememberCoroutineScope()
    val fling = with(LocalDensity.current) { 400.dp.toPx() }
    var open by rememberSaveable { mutableStateOf(false) }
    val state = remember { SheetState(scope, open, fling) }
    open = state.isOpen
    return state
}

@Composable
fun Modifier.dragsSheet(sheet: SheetState): Modifier = draggable(
    rememberDraggableState(sheet::drag), Orientation.Vertical, startDragImmediately = sheet.isMoving, onDragStopped = { sheet.release(it) },
)

/** Goes back from a sheet. Where Android tells how far the gesture has come, the sheet follows it. */
@Composable
internal fun SheetBack(sheet: SheetState, enabled: Boolean = sheet.isOpen, onBack: () -> Unit = sheet::close) = PredictiveBackHandler(enabled) { events ->
    try {
        events.collect { sheet.pull(it.progress) }
        onBack()
    } catch (e: CancellationException) {
        sheet.letGo()
        throw e
    }
}

/** The upper edge of a sheet: a glowing curve while it moves, like the horizon before the sun comes up, and flat when it rests. */
@Composable
internal fun Modifier.horizon(sheet: SheetState, fill: Color): Modifier {
    val accent = Nour.colors.accent
    return drawWithCache {
        val path = Path()
        onDrawBehind {
            val light = sin(sheet.fraction * PI).toFloat()
            if (light < 0.004f) return@onDrawBehind
            path.rewind()
            path.moveTo(0f, 1f)
            path.quadraticTo(size.width / 2, -size.width * 0.17f * light, size.width, 1f)
            drawPath(path, fill)
            drawPath(path, accent, 0.14f * light, Stroke(12.dp.toPx()))
            drawPath(path, accent, (3 * light).coerceAtMost(1f), Stroke(2.dp.toPx()))
        }
    }
}

/** Something that can be done with a row. */
class RowAction(val label: String, val icon: Glyph, val removesRow: Boolean = false, val run: () -> Unit)

/** Offers [actions] to screen readers and switches, which cannot swipe. */
fun Modifier.rowActions(vararg actions: RowAction?) = semantics {
    customActions = actions.filterNotNull().map { CustomAccessibilityAction(it.label) { it.run(); true } }
}

/** A row that slides sideways with the finger. Letting go past the mark runs [toEnd] or [toStart], named after the direction. */
@Composable
fun SwipeRow(toEnd: RowAction?, toStart: RowAction?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) } // positive towards the end of the line
    val haptics = LocalHapticFeedback.current
    val mark = with(LocalDensity.current) { 88.dp.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var width by remember { mutableFloatStateOf(1f) }
    fun action(at: Float) = if (at > 0) toEnd else if (at < 0) toStart else null
    Box(
        modifier.onSizeChanged { width = it.width.toFloat() }.draggable(
            rememberDraggableState { delta ->
                scope.launch {
                    val old = offset.value
                    val new = (old + delta).coerceIn(if (toStart == null) 0f else -width, if (toEnd == null) 0f else width)
                    if ((abs(old) < mark) != (abs(new) < mark)) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    offset.snapTo(new)
                }
            },
            // Without anything to do here, the page can be moved instead.
            Orientation.Horizontal, enabled = toEnd != null || toStart != null, reverseDirection = rtl, startDragImmediately = offset.isRunning,
            onDragStopped = {
                scope.launch {
                    val action = action(offset.value).takeIf { abs(offset.value) >= mark }
                    if (action?.removesRow == true) offset.animateTo(if (offset.value > 0) width else -width, Nour.settle())
                    action?.run()
                    if (action?.removesRow != true) offset.animateTo(0f, Nour.settle())
                }
            },
        ),
    ) {
        action(offset.value)?.let { action ->
            val toEndNow = offset.value > 0
            val armed by remember { derivedStateOf { abs(offset.value) >= mark } }
            val fill = Nour.colors.raised
            val accent = Nour.colors.accent
            val tint = if (armed) accent else Nour.colors.muted
            val path = remember { Path() }
            Row(
                Modifier.matchParentSize().drawWithContent {
                    val open = abs(offset.value)
                    val fromLeft = toEndNow != rtl
                    val near = (open / mark).coerceAtMost(1f)
                    // The edge of the row is the rim of a shadow, which starts to glow where letting go does something.
                    val edge = if (fromLeft) open else size.width - open
                    val bulge = 9.dp.toPx() * near * if (fromLeft) 1 else -1
                    path.rewind()
                    path.moveTo(edge - bulge, 0f)
                    path.quadraticTo(edge + bulge, size.height / 2, edge - bulge, size.height)
                    clipRect(if (fromLeft) 0f else edge - 1, right = if (fromLeft) edge + 1 else size.width) {
                        drawRect(fill)
                        this@drawWithContent.drawContent()
                        drawPath(path, accent, near * near * if (armed) 1f else 0.35f, Stroke((if (armed) 2 else 1).dp.toPx()))
                    }
                }.padding(horizontal = 20.dp),
                Arrangement.spacedBy(12.dp, if (toEndNow) Alignment.Start else Alignment.End), Alignment.CenterVertically,
            ) {
                Box(Modifier.graphicsLayer {
                    val near = (abs(offset.value) / mark).coerceAtMost(1f)
                    scaleX = 0.5f + 0.5f * near
                    scaleY = scaleX
                    alpha = near
                    rotationZ = -90f * (1 - near) * if (toEndNow) 1 else -1
                }) { LiveIcon(action.icon, tint) }
                Text(action.label, style = Nour.type.small, color = tint)
            }
        }
        Box(Modifier.graphicsLayer { translationX = if (rtl) -offset.value else offset.value }) { content() }
    }
}

/**
 * Changes how many [columns] a grid has by pinching. The grid grows and shrinks with the fingers; a column goes away or
 * comes back whenever that makes the cells about the size the fingers ask for.
 */
@Composable
fun Modifier.pinchesColumns(columns: Int, range: IntRange, onChange: (Int) -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    var origin by remember { mutableStateOf(TransformOrigin.Center) }
    val latest by rememberUpdatedState(columns)
    val change by rememberUpdatedState(onChange)
    return pointerInput(range) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var pinching = false
            var count = latest
            var value = 1f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.none { it.pressed }) break
                if (event.changes.count { it.pressed } < 2) { if (pinching) event.changes.forEach { it.consume() }; continue }
                if (!pinching) {
                    pinching = true
                    count = latest
                    value = scale.value
                    val center = event.calculateCentroid()
                    origin = TransformOrigin(center.x / size.width, center.y / size.height)
                }
                value *= event.calculateZoom()
                val step = nextColumns(count, value, range)
                if (step != count) {
                    value *= step.toFloat() / count
                    count = step
                    change(step)
                }
                // Past the last step the grid still gives a little, so that it never feels stuck.
                value = value.coerceIn(0.85f, 1.25f)
                val now = value
                scope.launch { scale.snapTo(now) }
                event.changes.forEach { it.consume() }
            }
            if (pinching) scope.launch { scale.animateTo(1f, Nour.settle()) }
        }
    }.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        transformOrigin = origin
    }
}

/** The number of columns whose cells come closest to cells of [columns] columns scaled by [scale]. */
internal fun nextColumns(columns: Int, scale: Float, range: IntRange): Int = when {
    columns > range.first && scale >= sqrt(columns / (columns - 1f)) -> columns - 1
    columns < range.last && scale <= sqrt(columns / (columns + 1f)) -> columns + 1
    else -> columns
}
