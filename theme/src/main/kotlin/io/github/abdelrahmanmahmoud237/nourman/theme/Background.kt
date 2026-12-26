// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Grain, fog and gradients are drawn into small bitmaps once. Frames only copy them, which keeps slow phones fast. */
private object Texture {
    private const val GRAIN = 192
    private const val FOG_W = 158
    private const val FOG_H = 105
    private const val CELL = 12
    /** Few are needed at a time, but somebody who drags a color makes many. */
    private val cache = LruCache<Any, ImageBitmap>(8)
    private val grain by lazy { Random(237).let { random -> FloatArray(GRAIN * GRAIN) { random.nextFloat() * random.nextFloat() } } }

    private inline fun cached(key: Any, make: () -> ImageBitmap): ImageBitmap = cache[key] ?: make().also { cache.put(key, it) }

    /** The surface color with grain in it, as an opaque tile: one plain copy instead of two blended layers. */
    fun surface(color: Int, noise: Int) = cached(Triple("surface", color, noise)) {
        val strength = noise * 0.44f
        bitmap(GRAIN, GRAIN) { i ->
            val add = (grain[i] * strength).toInt()
            fun channel(shift: Int) = ((color shr shift and 0xFF) + add).coerceAtMost(255) shl shift
            0xFF shl 24 or channel(16) or channel(8) or channel(0)
        }
    }

    /** Only the grain, to lie on gradients and pictures. */
    fun grain(noise: Int) = cached("grain" to noise) {
        bitmap(GRAIN, GRAIN) { i -> (grain[i] * noise * 0.6f).toInt() shl 24 or 0xFFFFFF }
    }

    /** A soft light, to be tinted. Noise hides the steps a dark gradient would show. */
    val fog by lazy {
        val random = Random(1969)
        bitmap(FOG_W, FOG_H) { i ->
            val x = (i % FOG_W + 0.5f) / FOG_W * 2 - 1
            val y = (i / FOG_W + 0.5f) / FOG_H * 2 - 1
            val alpha = (1 - hypot(x, y)).coerceAtLeast(0f) * 255
            (alpha + random.nextFloat()).toInt().coerceAtMost(255) shl 24 or 0xFFFFFF
        }
    }

    /** For an area of [size] pixels. */
    fun gradient(gradient: Gradient, size: Size): ImageBitmap {
        val w = (size.width / CELL).toInt().coerceIn(1, 200)
        val h = (size.height / CELL).toInt().coerceIn(1, 300)
        return cached(Triple(gradient, w, h)) {
            val colors = IntArray(256) { gradient.colorAt(it / 2.55f) }
            val angle = Math.toRadians(gradient.angle.toDouble())
            val (dx, dy) = sin(angle).toFloat() to -cos(angle).toFloat()
            val length = abs(w * dx) + abs(h * dy)
            bitmap(w, h) { i ->
                val along = ((i % w + 0.5f - w / 2f) * dx + (i / w + 0.5f - h / 2f) * dy) / length + 0.5f
                colors[(along * 255).roundToInt().coerceIn(0, 255)]
            }
        }
    }

    private inline fun bitmap(w: Int, h: Int, pixel: (Int) -> Int) =
        Bitmap.createBitmap(IntArray(w * h) { pixel(it) }, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun tiles(image: ImageBitmap) = ShaderBrush(ImageShader(image, TileMode.Repeated, TileMode.Repeated))

/** Everything a background is made of, ready to be drawn. */
class Sky internal constructor(private val look: Look, private val picture: ImageBitmap?, private val fogTop: Dp, private val fog: Float) {
    private val picked = look.backdrop.takeUnless { it == Backdrop.IMAGE && picture == null } ?: Backdrop.PLAIN
    private val base = if (picked == Backdrop.PLAIN && look.noise == 0) SolidColor(Color(look.surface)) else if (picked == Backdrop.PLAIN) tiles(Texture.surface(look.surface, look.noise)) else null
    private val grain = if (picked != Backdrop.PLAIN && look.noise > 0) tiles(Texture.grain(look.noise)) else null
    private val light = ColorFilter.tint(Color(look.fogColor))
    // Mixes the surface color in while the picture is copied, instead of laying a second layer over it.
    private val dimmed = (look.dim / 100f).let { dim ->
        ColorFilter.lighting(Color(1 - dim, 1 - dim, 1 - dim), Color(mix(0xFF000000.toInt(), look.surface, dim)))
    }

    /** Fills the whole area. */
    fun DrawScope.draw(alpha: Float = 1f) {
        when (picked) {
            Backdrop.PLAIN -> drawRect(base!!, alpha = alpha)
            Backdrop.GRADIENT -> drawImage(Texture.gradient(look.gradient, size), dstSize = whole(), alpha = alpha, filterQuality = FilterQuality.Low)
            Backdrop.IMAGE -> {
                // The middle of the picture, as large as fits.
                val image = picture!!
                val scale = maxOf(size.width / image.width, size.height / image.height)
                val part = IntSize((size.width / scale).toInt().coerceIn(1, image.width), (size.height / scale).toInt().coerceIn(1, image.height))
                drawImage(
                    image, IntOffset((image.width - part.width) / 2, (image.height - part.height) / 2), part, dstSize = whole(), alpha = alpha,
                    colorFilter = dimmed, filterQuality = FilterQuality.Low,
                )
            }
        }
        if (look.fog > 0) {
            // The proportions of the mockup, which is 390 wide.
            val unit = size.width.coerceAtMost(560.dp.toPx()) / 390
            drawImage(
                Texture.fog, dstOffset = IntOffset((-120 * unit).toInt(), fogTop.roundToPx()), dstSize = IntSize((630 * unit).toInt(), (420 * unit).toInt()),
                alpha = (fog * look.fog / 50f).coerceAtMost(1f) * alpha, colorFilter = light, filterQuality = FilterQuality.Low,
            )
        }
        if (grain != null) drawRect(grain, alpha = alpha)
    }

    private fun DrawScope.whole() = IntSize(size.width.roundToInt(), size.height.roundToInt())
}

/**
 * This look without what is only there for its beauty: grain, fog and pictures. A gradient stays, because it costs no more than
 * a plain color. So does a picture if the text could not be read on the surface color below it.
 */
fun Look.calm(): Look {
    val still = copy(noise = 0, fog = 0)
    return if (backdrop != Backdrop.IMAGE) still else still.copy(backdrop = Backdrop.PLAIN).takeIf { Contrast.check(it).isEmpty() } ?: still
}

/** The background of the current look, for those who draw it themselves. */
@Composable
fun rememberSky(fogTop: Dp, fog: Float): Sky {
    val look = Nour.look
    val picture = Nour.picture
    return remember(look, picture, fogTop, fog) { Sky(look, picture, fogTop, fog) }
}

/**
 * The background of the current look, with one patch of light. [fogTop] is where the light begins, [fog] how strong it is.
 * [smooth] fades from one look to the next, for screens where it changes by itself.
 */
@Composable
fun Modifier.nightSky(fogTop: Dp, fog: Float, smooth: Boolean = false): Modifier {
    val sky = rememberSky(fogTop, fog)
    if (!smooth) return drawBehind { with(sky) { draw(1f) } }
    var before by remember { mutableStateOf(sky) }
    val shown = remember(sky) { Animatable(if (before === sky) 1f else 0f) }
    LaunchedEffect(sky) {
        shown.animateTo(1f, Nour.settle())
        before = sky
    }
    return drawBehind {
        if (shown.value < 1f) with(before) { draw(1f) }
        with(sky) { draw(shown.value) }
    }
}
