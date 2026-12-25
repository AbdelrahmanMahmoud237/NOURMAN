// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.random.Random

/** Grain and fog are drawn into small bitmaps once. Frames only copy them, which keeps slow phones fast. */
private object Texture {
    private const val GRAIN = 192
    private const val FOG_W = 158
    private const val FOG_H = 105
    private val cache = HashMap<Pair<String, Int>, ImageBitmap>()

    /** The surface color with grain in it, as an opaque tile: one plain copy instead of two blended layers. */
    fun surface(color: Color) = cache.getOrPut("surface" to color.toArgb()) {
        val random = Random(237)
        val base = color.toArgb()
        val pixels = IntArray(GRAIN * GRAIN) {
            val add = (random.nextFloat() * random.nextFloat() * 22).toInt()
            fun channel(shift: Int) = ((base shr shift and 0xFF) + add).coerceAtMost(255) shl shift
            0xFF shl 24 or channel(16) or channel(8) or channel(0)
        }
        bitmap(pixels, GRAIN, GRAIN)
    }

    /** A soft light. Noise hides the steps a dark gradient would show. */
    fun fog(color: Color) = cache.getOrPut("fog" to color.toArgb()) {
        val random = Random(1969)
        val rgb = color.toArgb() and 0xFFFFFF
        val pixels = IntArray(FOG_W * FOG_H) { i ->
            val x = (i % FOG_W + 0.5f) / FOG_W * 2 - 1
            val y = (i / FOG_W + 0.5f) / FOG_H * 2 - 1
            val alpha = (1 - hypot(x, y)).coerceAtLeast(0f) * 255
            (alpha + random.nextFloat()).toInt().coerceAtMost(255) shl 24 or rgb
        }
        bitmap(pixels, FOG_W, FOG_H)
    }

    private fun bitmap(pixels: IntArray, w: Int, h: Int) = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** The grainy surface with one patch of light. [fogTop] is where the light begins, [fog] how strong it is. */
@Composable
fun Modifier.nightSky(fogTop: Dp, fog: Float): Modifier {
    val colors = Nour.colors
    val brush = ShaderBrush(ImageShader(Texture.surface(colors.surface), TileMode.Repeated, TileMode.Repeated))
    val light = Texture.fog(colors.fog)
    return drawBehind {
        drawRect(brush)
        // The proportions of the mockup, which is 390 wide.
        val unit = size.width.coerceAtMost(560.dp.toPx()) / 390
        drawImage(
            light, dstOffset = IntOffset((-120 * unit).toInt(), fogTop.roundToPx()),
            dstSize = IntSize((630 * unit).toInt(), (420 * unit).toInt()), alpha = fog, filterQuality = FilterQuality.Low,
        )
    }
}
