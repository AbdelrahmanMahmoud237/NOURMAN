// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** For rows, tiles and buttons with words: they give way under the finger, and light falls where it is. */
object TiltIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = TiltNode(interactionSource)
    override fun hashCode() = 237
    override fun equals(other: Any?) = other === this
}

/** For icons: they dip under the finger, and a thin ring of light leaves them when it is lifted, brightest where it was. */
object CoronaIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = CoronaNode(interactionSource)
    override fun hashCode() = 238
    override fun equals(other: Any?) = other === this
}

/**
 * Follows the presses on a control. Only drawing changes, never the layout: what is touched stays where it is for the finger,
 * for screen readers and for tests.
 */
private abstract class TouchNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val pressed = Animatable(0f)
    private var at = Offset.Zero
    private var focused = false
    private var layer: GraphicsLayer? = null

    override fun onAttach() {
        coroutineScope.launch {
            var moving: Job? = null
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        at = interaction.pressPosition
                        moving?.cancel()
                        moving = launch { if (Nour.calm) pressed.snapTo(1f) else pressed.animateTo(1f, tween(DOWN, easing = Landing)) }
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        // A short tap lifts the finger before anything could be seen of it, so the way down is finished first.
                        val down = moving
                        moving = launch {
                            down?.join()
                            if (Nour.calm) pressed.snapTo(0f) else pressed.animateTo(0f, tween(UP, easing = Landing))
                        }
                    }
                    is FocusInteraction.Focus, is FocusInteraction.Unfocus -> {
                        focused = interaction is FocusInteraction.Focus
                        invalidateDraw()
                    }
                }
                changed(interaction)
            }
        }
    }

    override fun onDetach() {
        layer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        layer = null
    }

    protected open fun CoroutineScope.changed(interaction: Interaction) = Unit

    /** Draws the content, touched by [amount] from 0 to 1 at [at]. */
    protected abstract fun ContentDrawScope.touched(amount: Float, at: Offset, light: Color)

    /** Draws what lies above the content, also after the finger has left. */
    protected open fun ContentDrawScope.above(light: Color) = Unit

    /** Draws the content as one piece in depth. [change] sets how it lies. */
    protected fun ContentDrawScope.lying(over: ContentDrawScope.() -> Unit = {}, change: GraphicsLayer.() -> Unit) {
        val piece = layer ?: requireGraphicsContext().createGraphicsLayer().also { layer = it }
        piece.record {
            this@lying.drawContent()
            this@lying.over()
        }
        piece.change()
        drawLayer(piece)
    }

    override fun ContentDrawScope.draw() {
        val amount = pressed.value
        val light = currentValueOf(LocalPalette).text
        when {
            amount == 0f -> drawContent()
            Nour.calm -> {
                drawContent()
                drawRect(light, alpha = 0.1f * amount)
            }
            else -> touched(amount, if (at.isSpecified) at else size.center, light)
        }
        above(light)
        if (focused) {
            val w = 2.dp.toPx()
            drawRect(light, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
        }
    }

    private companion object {
        const val DOWN = 110
        const val UP = 420
    }
}

private class TiltNode(source: InteractionSource) : TouchNode(source) {
    private var glow: Pair<Any, Brush>? = null

    override fun ContentDrawScope.touched(amount: Float, at: Offset, light: Color) {
        val reach = hypot(size.width, size.height).coerceAtMost(220.dp.toPx())
        val brush = glow?.takeIf { it.first == Triple(at, reach, light) }?.second
            ?: Brush.radialGradient(listOf(light, light.copy(alpha = 0.34f), Color.Transparent), at, reach).also { glow = Triple(at, reach, light) to it }
        // The middle sinks, the pressed edge sinks twice as far, and the edge across from it stays. The distance is the same
        // everywhere, so a wide row turns by a small angle and a tile by a larger one.
        val sinks = 22.dp.toPx() * amount
        val x = ((at.x / size.width) * 2 - 1).coerceIn(-1f, 1f)
        val y = ((at.y / size.height) * 2 - 1).coerceIn(-1f, 1f)
        lying({ drawRect(brush, alpha = 0.24f * amount) }) {
            val away = 420.dp.toPx()
            cameraDistance = camera(away)
            pivotOffset = this@touched.size.center
            rotationY = turn(sinks, this@touched.size.width) * x
            rotationX = -turn(sinks, this@touched.size.height) * y
            scaleX = away / (away + sinks)
            scaleY = scaleX
        }
    }

    private fun turn(sinks: Float, length: Float) = Math.toDegrees(asin((sinks / (length / 2)).coerceAtMost(1f)).toDouble()).toFloat().coerceAtMost(15f)
}

private class CoronaNode(source: InteractionSource) : TouchNode(source) {
    private val ring = Animatable(1f)
    private var from = Offset.Zero

    override fun CoroutineScope.changed(interaction: Interaction) {
        if (interaction !is PressInteraction.Release || Nour.calm) return
        from = interaction.press.pressPosition
        launch {
            ring.snapTo(0f)
            ring.animateTo(1f, tween(620, easing = Landing))
        }
    }

    override fun ContentDrawScope.touched(amount: Float, at: Offset, light: Color) = lying {
        val middle = this@touched.size.center
        pivotOffset = middle
        scaleX = 1 - 0.2f * amount
        scaleY = scaleX
        cameraDistance = camera(260.dp.toPx())
        rotationY = 26f * amount * ((at.x - middle.x) / middle.x).coerceIn(-1f, 1f)
        rotationX = -26f * amount * ((at.y - middle.y) / middle.y).coerceIn(-1f, 1f)
    }

    override fun ContentDrawScope.above(light: Color) {
        val away = ring.value
        if (away == 1f) return
        val radius = lerp(10.dp.toPx(), size.minDimension / 2 - 1.dp.toPx(), away)
        val fades = (1 - away).pow(0.8f)
        val angle = if (from.isSpecified) atan2(from.y - center.y, from.x - center.x) else -1f
        // The light is strongest on one side, like the last bead of sun beside the moon.
        rotate(Math.toDegrees(angle.toDouble()).toFloat()) {
            val brush = Brush.sweepGradient(0f to light, 0.2f to light.copy(alpha = 0.35f), 0.5f to light.copy(alpha = 0.08f), 0.8f to light.copy(alpha = 0.35f), 1f to light, center = center)
            drawCircle(brush, radius, style = Stroke(lerp(2.2f, 0.6f, away).dp.toPx()), alpha = fades)
            drawCircle(light, lerp(2.4f, 0.8f, away).dp.toPx(), Offset(center.x + radius, center.y), alpha = fades)
        }
    }
}
