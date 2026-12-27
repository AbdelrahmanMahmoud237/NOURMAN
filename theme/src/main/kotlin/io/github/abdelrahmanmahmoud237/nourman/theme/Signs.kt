// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import android.graphics.PathMeasure
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.cos
import kotlin.math.sin

/** The side of the square all icons are drawn in. */
private const val GRID = 24f

/** For a change of something small, such as a sign. */
private fun <T> swift(millis: Int): FiniteAnimationSpec<T> = if (Nour.calm) snap() else tween(millis, easing = Landing)

private fun stroke(glyph: Glyph, style: IconStyle) = Stroke(
    glyph.width(style), cap = if (style == IconStyle.ROUND) StrokeCap.Round else StrokeCap.Square,
    join = if (style == IconStyle.ROUND) StrokeJoin.Round else StrokeJoin.Miter,
)

/** Draws in the units of an icon instead of pixels. */
private inline fun DrawScope.onGrid(mirror: Boolean = false, crossinline draw: DrawScope.() -> Unit) = withTransform({
    scale(size.width / GRID, size.height / GRID, Offset.Zero)
    if (mirror) scale(-1f, 1f, Offset(GRID / 2, GRID / 2))
}) { draw() }

/** Play and pause in one: the triangle splits into the two bars, and the bars join to the triangle. */
@Composable
fun PlayPause(playing: Boolean, tint: Color = Nour.colors.text, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val bars by animateFloatAsState(if (playing) 1f else 0f, swift(340), label = "bars")
    val round = Nour.look.icons == IconStyle.ROUND
    Spacer(modifier.size(size).drawWithCache {
        val path = Path()
        onDrawBehind {
            path.rewind()
            // Both halves of the triangle, corner by corner, on their way to the bars.
            half(path, bars, 0)
            half(path, bars, 4)
            onGrid {
                drawPath(path, tint)
                if (round) drawPath(path, tint, style = Stroke(1.6f, join = StrokeJoin.Round))
            }
        }
    })
}

private val Triangle = arrayOf(7f to 4f, 13.5f to 8f, 13.5f to 16f, 7f to 20f, 13.5f to 8f, 20f to 12f, 20f to 12f, 13.5f to 16f)
private val Bars = arrayOf(6f to 4f, 10f to 4f, 10f to 20f, 6f to 20f, 14f to 4f, 18f to 4f, 18f to 20f, 14f to 20f)

private fun half(path: Path, bars: Float, first: Int) {
    for (i in first until first + 4) {
        val x = lerp(Triangle[i].first, Bars[i].first, bars)
        val y = lerp(Triangle[i].second, Bars[i].second, bars)
        if (i == first) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
}

/** What a [LiveIcon] shows, and what it showed before. */
private class Sign(var icon: Glyph, var tint: Color) {
    var old: Pair<Glyph, Color>? = null
    /** Changed, but the first frame of the change is not there yet. */
    var waits = false
    val drawn = Animatable(1f)
}

/** An icon that shows a state. When the state changes, the new sign is drawn stroke by stroke while the old one goes. */
@Composable
fun LiveIcon(icon: Glyph, tint: Color = Nour.colors.text, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val style = Nour.look.icons
    val sign = remember { Sign(icon, tint) }
    if (sign.icon !== icon || sign.tint != tint) {
        if (!Nour.calm) sign.old = sign.icon to sign.tint
        sign.waits = !Nour.calm
        sign.icon = icon
        sign.tint = tint
    }
    LaunchedEffect(icon, tint) {
        if (!sign.waits) return@LaunchedEffect
        sign.drawn.snapTo(0f)
        sign.waits = false
        sign.drawn.animateTo(1f, tween(520, easing = Landing))
        sign.old = null
    }
    Spacer(modifier.size(size).drawWithCache {
        val part = android.graphics.Path()
        val measure = PathMeasure()
        val rtl = layoutDirection == LayoutDirection.Rtl
        onDrawBehind {
            val done = if (sign.waits) 0f else sign.drawn.value
            if (done < 1f) sign.old?.let { (old, was) -> glyph(old, was, style, rtl, (1 - done * 1.8f).coerceAtLeast(0f)) }
            if (done == 1f || icon.solid) return@onDrawBehind glyph(icon, tint, style, rtl, done)
            part.rewind()
            measure.setPath(icon.outline.asAndroidPath(), false)
            do measure.getSegment(0f, measure.length * done, part, true) while (measure.nextContour())
            onGrid(rtl && icon.mirror) { drawPath(part.asComposePath(), tint, style = stroke(icon, style)) }
        }
    })
}

private fun DrawScope.glyph(icon: Glyph, tint: Color, style: IconStyle, rtl: Boolean, alpha: Float) {
    if (alpha <= 0f) return
    onGrid(rtl && icon.mirror) {
        if (icon.solid) drawPath(icon.outline, tint, alpha)
        if (icon.width(style) > 0f) drawPath(icon.outline, tint, alpha, stroke(icon, style))
    }
}

/**
 * The heart of a favorite. A round shadow of light crosses it when it is turned on, as the moon crosses the sun, and at the end
 * rays leave it. [of] is what the heart belongs to: for another song it only changes, without any show.
 */
@Composable
fun Heart(on: Boolean, of: Any?, tint: Color = Nour.colors.accent, off: Color = Nour.colors.text, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val style = Nour.look.icons
    val full = remember(of) { Animatable(if (on) 1f else 0f) }
    val rays = remember(of) { Animatable(1f) }
    LaunchedEffect(of, on) {
        if (full.targetValue == (if (on) 1f else 0f)) return@LaunchedEffect
        full.animateTo(if (on) 1f else 0f, swift(420))
        if (!on || Nour.calm) return@LaunchedEffect
        rays.snapTo(0f)
        rays.animateTo(1f, tween(520, easing = Landing))
    }
    Spacer(modifier.size(size).drawWithCache {
        val edge = Path()
        onDrawBehind {
            val covered = full.value
            if (covered < 1f) glyph(Icons.Heart, off, style, false, 1f)
            if (covered > 0f) {
                val swell = 1 + 0.16f * sin(covered * Math.PI.toFloat())
                scale(swell) {
                    if (covered == 1f) glyph(Icons.HeartFilled, tint, style, false, 1f) else {
                        // A disc larger than the heart, on its way from the left.
                        val r = this.size.width * 1.3f
                        val x = lerp(-r, this.size.width - r * 0.2f, covered)
                        edge.rewind()
                        edge.addOval(Rect(Offset(x, center.y), r))
                        clipPath(edge) { glyph(Icons.HeartFilled, tint, style, false, 1f) }
                    }
                }
            }
            val away = rays.value
            if (away < 1f) for (i in 0 until 10) {
                val angle = (i / 10f * 2 * Math.PI).toFloat()
                val near = lerp(0.62f, 1.02f, away) * this.size.width
                val far = near + this.size.width * 0.2f * (1 - away)
                val way = Offset(cos(angle), sin(angle))
                drawLine(tint, center + way * near, center + way * far, 1.4.dp.toPx(), alpha = 1 - away)
            }
        }
    })
}

/**
 * The signs for next and previous. At every new [count] the sign leaves in its direction and comes in again from the other side.
 * [way] is 1 for to the right and -1 for to the left.
 */
@Composable
fun Conveyor(icon: Glyph, way: Int, count: Int, tint: Color = Nour.colors.text, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val painter = rememberVectorPainter(icon.vector(Nour.look.icons))
    var seen by remember { mutableIntStateOf(count) }
    val gone = remember { Animatable(1f) }
    LaunchedEffect(count) {
        if (seen == count || Nour.calm) return@LaunchedEffect
        seen = count
        gone.snapTo(0f)
        gone.animateTo(1f, tween(380, easing = Landing))
    }
    Spacer(modifier.size(size).drawWithCache {
        val color = ColorFilter.tint(tint)
        onDrawBehind {
            val at = gone.value * this.size.width * way
            if (gone.value == 1f) with(painter) { draw(this@onDrawBehind.size, colorFilter = color) } else clipRect {
                for (x in floatArrayOf(at, at - this.size.width * way)) translate(x) { with(painter) { draw(this@onDrawBehind.size, colorFilter = color) } }
            }
        }
    })
}
