// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** What lists do at their ends: the whole table sinks where it is pulled, like a plate that is held at its other end. */
internal object TableFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = Table()
    override fun hashCode() = 239
    override fun equals(other: Any?) = other === this
}

internal class Table : OverscrollEffect {
    /** How far the finger went on after the end, in pixels. */
    var pull by mutableStateOf(Offset.Zero)
        private set

    override val isInProgress get() = pull != Offset.Zero

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        // On the way back the table comes up first, and only then the list moves.
        val back = Offset(back(pull.x, delta.x), back(pull.y, delta.y))
        pull += back
        val rest = delta - back
        val scrolled = performScroll(rest)
        if (source != NestedScrollSource.UserInput) return back + scrolled
        val left = rest - scrolled
        pull += Offset(if (abs(left.x) < 0.5f) 0f else left.x, if (abs(left.y) < 0.5f) 0f else left.y)
        return delta
    }

    private fun back(pull: Float, delta: Float) = if (pull * delta < 0) sign(delta) * minOf(abs(delta), abs(pull)) else 0f

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) = coroutineScope {
        val held = pull
        if (held != Offset.Zero) launch { rise(Offset.Zero) }
        val on = if (held.x * velocity.x > 0 || held.y * velocity.y > 0) Velocity.Zero else velocity
        val left = on - performFling(on)
        // A list that arrives at its end with a lot of speed gives a little, as far as the speed goes.
        if (held == Offset.Zero && abs(left.x) + abs(left.y) > 300) rise(Offset(left.x.coerceIn(-9000f, 9000f), left.y.coerceIn(-9000f, 9000f)))
    }

    /** Damped so strongly that it cannot bounce. */
    private suspend fun rise(speed: Offset) = animate(Offset.VectorConverter, pull, Offset.Zero, speed, spring(Spring.DampingRatioNoBouncy, 240f)) { value, _ -> pull = value }

    override val node: DelegatableNode = object : Modifier.Node(), DrawModifierNode {
        private var layer: GraphicsLayer? = null

        override fun onDetach() {
            layer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
            layer = null
        }

        override fun ContentDrawScope.draw() {
            val x = give(pull.x, size.width)
            val y = give(pull.y, size.height)
            if (x == 0f && y == 0f) return drawContent()
            val table = layer ?: requireGraphicsContext().createGraphicsLayer().also { layer = it }
            table.record { this@draw.drawContent() }
            table.cameraDistance = camera(900.dp.toPx())
            table.pivotOffset = Offset(if (x == 0f) center.x else if (x > 0) size.width else 0f, if (y == 0f) center.y else if (y > 0) size.height else 0f)
            table.rotationX = MOST * y
            table.rotationY = -MOST * x
            drawLayer(table)
        }

        /** The further it is pulled, the less it gives. */
        private fun give(pull: Float, length: Float) = if (length <= 0f) 0f else sign(pull) * (1 - exp(-abs(pull) / (0.4f * length)))
    }

    private companion object {
        /** The largest angle, in degrees. */
        const val MOST = 15f
    }
}
