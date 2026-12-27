// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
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
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A layer that is dragged up over the screen and down again. It is always exactly under the finger, can be caught
 * while it is moving, and slows down to a stop without bouncing.
 */
@Stable
class SheetState internal constructor(private val scope: CoroutineScope, open: Boolean, private val fling: Float) {
    private val position = Animatable(if (open) 1f else 0f)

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
    )

    private fun settle(open: Boolean) {
        isOpen = open
        scope.launch { position.animateTo(if (open) 1f else 0f, Nour.settle()) }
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

/** Something that can be done with a row. */
class RowAction(val label: String, val icon: ImageVector, val removesRow: Boolean = false, val run: () -> Unit)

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
            Orientation.Horizontal, reverseDirection = rtl, startDragImmediately = offset.isRunning,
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
            val armed = abs(offset.value) >= mark
            val fill = Nour.colors.raised
            val tint = if (armed) Nour.colors.accent else Nour.colors.muted
            Row(
                Modifier.matchParentSize().drawWithContent {
                    val open = abs(offset.value)
                    val left = if (toEndNow != rtl) 0f else size.width - open
                    clipRect(left = left, right = left + open) {
                        drawRect(fill, Offset(left, 0f), Size(open, size.height))
                        this@drawWithContent.drawContent()
                    }
                }.padding(horizontal = 20.dp),
                Arrangement.spacedBy(12.dp, if (toEndNow) Alignment.Start else Alignment.End), Alignment.CenterVertically,
            ) {
                Icon(action.icon, tint)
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
