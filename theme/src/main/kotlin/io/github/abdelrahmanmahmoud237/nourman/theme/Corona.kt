// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.lang.ref.SoftReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Stays only as long as there is room, like the picture of the moon. */
private var kept = SoftReference<ImageBitmap>(null)

/** The corona in the accent of this look. Its picture is made when it is [needed] for the first time, which takes a moment. */
@Composable
fun rememberCorona(needed: Boolean = true): Corona? {
    val picture by produceState(kept.get(), needed) {
        if (needed && value == null) value = withContext(Dispatchers.Default) { Corona.picture() }.also { kept = SoftReference(it) }
    }
    val color = Nour.colors.accent
    return remember(picture, color) { picture?.let { Corona(it, color) } }
}

/** The light around the sun, which can only be seen while something covers the sun itself. */
@Stable
class Corona internal constructor(private val picture: ImageBitmap, color: Color) {
    private val outer = ColorFilter.tint(color)
    private val inner = ColorFilter.tint(lerp(color, Color.White, 0.85f))

    /** Shines around a sun of this [radius]. Whatever covers it is drawn afterwards. [sway] turns the rays, in degrees. */
    fun DrawScope.shine(middle: Offset, radius: Float, strength: Float = 1f, sway: Float = 0f) {
        if (strength < 0.004f || radius < 1) return
        rays(middle, radius, outer, 0.95f * strength, sway, 1f)
        // The same rays once more, smaller, nearly white and the other way round. The two together never look like a pattern.
        rays(middle, radius * 0.88f, inner, 0.85f * strength, 8 - sway, -1f)
    }

    private fun DrawScope.rays(middle: Offset, radius: Float, tint: ColorFilter, alpha: Float, turn: Float, side: Float) {
        val half = (radius / SUN).roundToInt()
        withTransform({ rotate(turn, middle); scale(side, 1f, middle) }) {
            drawImage(
                picture, dstOffset = IntOffset(middle.x.roundToInt() - half, middle.y.roundToInt() - half), dstSize = IntSize(2 * half, 2 * half),
                alpha = alpha.coerceIn(0f, 1f), colorFilter = tint, filterQuality = FilterQuality.Low,
            )
        }
    }

    companion object {
        private const val SIDE = 256

        /** The radius of the sun in the picture, whose own edges are 1 away from the middle. */
        internal const val SUN = 0.36f

        /** Where each ray points (in degrees), how wide it is, how many radii of the sun it reaches, and how bright it is. */
        private val RAYS = arrayOf(
            floatArrayOf(4f, .30f, 3.0f, .050f), floatArrayOf(28f, .17f, 2.2f, .034f), floatArrayOf(58f, .24f, 1.9f, .026f), floatArrayOf(94f, .20f, 1.7f, .022f),
            floatArrayOf(127f, .22f, 2.0f, .030f), floatArrayOf(158f, .26f, 2.7f, .044f), floatArrayOf(183f, .20f, 3.1f, .050f), floatArrayOf(214f, .28f, 2.3f, .036f),
            floatArrayOf(247f, .18f, 1.8f, .022f), floatArrayOf(276f, .24f, 1.7f, .020f), floatArrayOf(305f, .18f, 2.0f, .028f), floatArrayOf(334f, .24f, 2.6f, .042f),
        )

        /**
         * How bright the corona is at a place of the picture. The even part of it follows the measurements of Baumbach (1937). The rays are
         * longer at the sides, as in years with a quiet sun. What the eye sees is less steep than what is there, hence the last power.
         */
        internal fun light(x: Float, y: Float): Float {
            val far = hypot(x, y)
            if (far >= 1) return 0f
            val radii = (far / SUN).coerceAtLeast(1f)
            val angle = atan2(y, x)
            var light = (0.0532f * radii.pow(-2.5f) + 1.425f * radii.pow(-7) + 2.565f * radii.pow(-17)) / 4.0432f
            for ((at, width, reach, height) in RAYS) {
                val beside = abs((angle - at * RADIAN + 3 * PI.toFloat()).mod(2 * PI.toFloat()) - PI.toFloat()) * radii / width
                if (beside < 3) light += height * exp(-beside * beside - 1.5f * ((radii - 1) / (reach - 1)).pow(1.6f))
            }
            val threads = (sin(19 * angle + 0.4f) + sin(29 * angle + 2.1f) + sin(37 * angle + 4f) + sin(53 * angle + 5.2f)) / 4
            light *= 1 + 0.22f * threads * (2 * (radii - 1)).coerceAtMost(1f)
            val edge = ((1 - far) / 0.35f).coerceAtMost(1f)
            return (light.pow(0.45f) * 1.05f).coerceAtMost(1f) * edge * edge * (3 - 2 * edge)
        }

        /** The light as a white picture that can take any color. A little noise hides the steps between its 256 shades. */
        internal fun picture(): ImageBitmap {
            val noise = Random(1)
            val pixels = IntArray(SIDE * SIDE) { i ->
                val light = light((i % SIDE + 0.5f) / SIDE * 2 - 1, (i / SIDE + 0.5f) / SIDE * 2 - 1)
                (if (light == 0f) 0 else (light * 255 + noise.nextFloat()).toInt().coerceAtMost(255)) shl 24 or 0xFFFFFF
            }
            return Bitmap.createBitmap(pixels, SIDE, SIDE, Bitmap.Config.ARGB_8888).asImageBitmap()
        }

        private const val RADIAN = (PI / 180).toFloat()
    }
}
