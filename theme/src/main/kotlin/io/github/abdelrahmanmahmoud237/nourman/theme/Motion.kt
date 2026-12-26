// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take

/** Fast at first, then slower and slower. Everything in the app that comes to rest does it like this. */
val Landing = CubicBezierEasing(0.16f, 0.84f, 0.24f, 1f)

/** Android measures the distance to the eye in units of 72 pixels. [away] is in pixels. */
internal fun camera(away: Float) = away / 72f

/** How one part of a page comes in. */
fun interface Arrival {
    /** [away] goes from 1 to 0. [side] is 1 where text runs to the right and -1 where it runs to the left. */
    fun GraphicsLayerScope.at(away: Float, side: Float)
}

/** Each kind of page has its own way in. All of them only move layers, so nothing is measured or drawn again meanwhile. */
object Arrivals {
    /** Rows of a table swing up around their upper edge. */
    val Swing = Arrival { away, _ ->
        transformOrigin = TransformOrigin(0.5f, 0f)
        cameraDistance = camera(900.dp.toPx())
        rotationX = -62f * away
        translationY = 34.dp.toPx() * away
        alpha = 1 - away * away
    }

    /** Covers turn towards the viewer out of the dark, around the edge where reading begins. */
    val Turn = Arrival { away, side ->
        transformOrigin = TransformOrigin(if (side > 0) 0f else 1f, 0.5f)
        cameraDistance = camera(620.dp.toPx())
        rotationY = 58f * away * side
        scaleX = 1 - 0.06f * away
        scaleY = scaleX
        alpha = 1 - away * away
    }

    /** Lines come in from the side, the later the farther. */
    val Side = Arrival { away, side ->
        translationX = 72.dp.toPx() * away * side
        alpha = 1 - away * away
    }

    /** Straight up. */
    val Rise = Arrival { away, _ ->
        translationY = 30.dp.toPx() * away
        alpha = 1 - away * away
    }

    /** From below an edge, as the moon comes up behind the horizon. The parent has to clip. */
    val Moonrise = Arrival { away, _ -> translationY = size.height * 1.05f * away }

    /** Grows out of its middle. */
    val Wax = Arrival { away, _ ->
        scaleX = 1 - 0.35f * away
        scaleY = scaleX
        alpha = 1 - away * away
    }
}

/** Whether the picture that Android shows at the start of the app may still hide everything. */
val LocalVeil = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/** Plays a movement. Nobody sees what moves behind the picture of the start, so [play] is called again when that goes. */
suspend fun State<Boolean>.playSeen(play: suspend (again: Boolean) -> Unit) {
    if (!value) return play(false)
    snapshotFlow { value }.take(2).collectLatest { isHidden -> play(!isHidden) }
}

/** Brings the parts of a page in one after the other. One clock drives them all. */
@Stable
class Entrance internal constructor(over: Boolean) {
    private val clock = Animatable(if (over) 1f else 0f)

    /** Everything has arrived. Hardly ever changes, so it may be read anywhere. */
    var over by mutableStateOf(over)
        private set

    /** From 0 to 1, for the part that is number [place] in the order. */
    fun progress(place: Int): Float = when {
        over || place > PLACES -> 1f
        else -> Landing.transform(((clock.value * TOTAL - place * STEP) / LENGTH).coerceIn(0f, 1f))
    }

    internal suspend fun play(again: Boolean, isBlocked: () -> Boolean) {
        if (again) {
            clock.snapTo(0f)
            over = false
        }
        snapshotFlow(isBlocked).first { !it }
        clock.animateTo(1f, tween(TOTAL, easing = LinearEasing))
        over = true
    }

    companion object {
        /** Later parts are there at once: they are below the edge of the screen, or were scrolled to. */
        const val PLACES = 14
        private const val STEP = 32
        private const val LENGTH = 460
        private const val TOTAL = PLACES * STEP + LENGTH

        /** For content that is simply there. */
        val Done = Entrance(true)
    }
}

/**
 * The entrance of a page. It plays once, as soon as the page is [ready], and never again for the same page, also after the
 * screen was turned. It waits while its place [isBlocked] by something else. In low-power mode everything is there at once.
 */
@Composable
fun rememberEntrance(ready: Boolean = true, isBlocked: () -> Boolean = { false }): Entrance {
    var played by rememberSaveable { mutableStateOf(false) }
    val entrance = remember { if (played || Nour.calm) Entrance.Done else Entrance(false) }
    val veil = LocalVeil.current
    val blocked by rememberUpdatedState(isBlocked)
    LaunchedEffect(entrance, ready) {
        if (!ready || entrance.over) return@LaunchedEffect
        played = true
        veil.playSeen { again -> entrance.play(again) { blocked() } }
    }
    return entrance
}

/** This part comes in with [entrance], as number [place] in the order. */
fun Modifier.arrives(entrance: Entrance, place: Int, how: Arrival): Modifier =
    if (place > Entrance.PLACES || entrance === Entrance.Done) this else this then ArrivesElement(entrance, place, how)

private data class ArrivesElement(val entrance: Entrance, val place: Int, val how: Arrival) : ModifierNodeElement<ArrivesNode>() {
    override fun create() = ArrivesNode(entrance, place, how)
    override fun update(node: ArrivesNode) {
        node.entrance = entrance
        node.place = place
        node.how = how
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "arrives"
    }
}

/** Has a layer only until everything has arrived. */
private class ArrivesNode(var entrance: Entrance, var place: Int, var how: Arrival) : Modifier.Node(), LayoutModifierNode {
    private var side = 1f
    private val layer: GraphicsLayerScope.() -> Unit = {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        with(how) { at(1 - entrance.progress(place), side) }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        side = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
        return layout(placeable.width, placeable.height) {
            if (entrance.over) placeable.place(0, 0) else placeable.placeWithLayer(0, 0, layerBlock = layer)
        }
    }
}
