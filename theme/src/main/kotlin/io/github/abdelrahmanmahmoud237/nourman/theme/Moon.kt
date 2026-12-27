// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapFactory.Options
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.lang.ref.SoftReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The picture of the full moon. It was drawn by tools/branding/moon.py, and stays in memory only as long as there is room. */
private var kept = SoftReference<ImageBitmap>(null)

@Composable
fun rememberMoon(): ImageBitmap? {
    val context = LocalContext.current
    val moon by produceState(kept.get()) { if (value == null) value = fullMoon(context) }
    return moon
}

suspend fun fullMoon(context: Context): ImageBitmap = kept.get() ?: withContext(Dispatchers.IO) {
    BitmapFactory.decodeResource(context.resources, R.drawable.moon, Options().apply { inScaled = false }).asImageBitmap()
}.also { kept = SoftReference(it) }

/** Draws the [picture] of the full moon, and over it its [night] at [phase]. */
fun DrawScope.moonlight(picture: ImageBitmap, middle: Offset, radius: Float, night: Night? = null, phase: Float = 0.5f) {
    val side = (2 * radius).roundToInt().coerceAtLeast(1)
    drawImage(picture, dstOffset = IntOffset((middle.x - radius).roundToInt(), (middle.y - radius).roundToInt()), dstSize = IntSize(side, side), filterQuality = FilterQuality.Medium)
    if (night != null) nightfall(night, middle, radius, phase)
}

/** Lays the [night] at [phase] over a disc. */
fun DrawScope.nightfall(night: Night, middle: Offset, radius: Float, phase: Float) {
    if (Moon.lit(phase) < 0.995f) drawCircle(night.over(middle, radius, phase), radius + 0.5f, middle)
}

/**
 * Paints the dark side of one moon in [color]. The side can still be made out, as on the real moon: [depth] is how much of it is lost.
 * [fade] is how wide the border of the light is, in halves of the disc.
 */
class Night(private val color: Color, private val depth: Float = 0.945f, private val fade: Float = 0.26f) {
    private var brush: Brush? = null
    private var disc = Rect.Zero
    private var phase = 0f

    internal fun over(middle: Offset, radius: Float, phase: Float): Brush {
        val disc = Rect(middle, radius)
        brush?.let { if (disc == this.disc && phase == this.phase) return it }
        val shader = BitmapShader(Moon.night(phase, color.toArgb(), depth, fade), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply { setScale(disc.width / Moon.NIGHT, disc.height / Moon.NIGHT); postTranslate(disc.left, disc.top) })
        this.disc = disc
        this.phase = phase
        return ShaderBrush(shader).also { brush = it }
    }
}

/** The real moon. Everything is calculated on the device, from the clock alone. */
object Moon {
    /** From one new moon to the next, in days. */
    const val MONTH = 29.530588853

    /**
     * Where the moon is in its month at [time] (milliseconds since 1970): 0 is new, 0.25 the first quarter, 0.5 full, 0.75 the last
     * quarter. After Jean Meeus, "Astronomical Algorithms", chapter 48. It is off by minutes, not by hours.
     */
    fun phase(time: Long): Float {
        val t = (time / 86_400_000.0 + 2440587.5 - 2451545.0) / 36525
        val fromSun = 297.8501921 + 445267.1114034 * t
        val sun = Math.toRadians(357.5291092 + 35999.0502909 * t)
        val moon = Math.toRadians(134.9633964 + 477198.8675055 * t)
        val d = Math.toRadians(fromSun)
        val angle = fromSun + 6.289 * sin(moon) - 2.100 * sin(sun) + 1.274 * sin(2 * d - moon) + 0.658 * sin(2 * d) + 0.214 * sin(2 * moon) + 0.110 * sin(d)
        return ((angle / 360) % 1).let { if (it < 0) it + 1 else it }.toFloat()
    }

    /** How much of the disc is lit at this [phase], from 0 to 1. */
    fun lit(phase: Float) = ((1 - cos(phase * 2 * PI)) / 2).toFloat()

    /** The side of the picture that [night] makes. */
    const val NIGHT = 96

    /**
     * The dark side at [phase] in [color], as a small picture to be stretched over the disc. The light fades along its border, where the
     * sun stands low, and the stretching makes that soft at any size.
     */
    internal fun night(phase: Float, color: Int, depth: Float, fade: Float): Bitmap {
        val side = if (phase <= 0.5f) 1 else -1
        // Where the light begins in each row: 1 is the edge at the lit side, -1 the other one. At new and at full moon it is outside the disc.
        val from = cos(phase * 2 * PI).toFloat() * (1 + fade / 2) - fade / 2
        val pixels = IntArray(NIGHT * NIGHT) { i ->
            val x = (i % NIGHT + 0.5f) / NIGHT * 2 - 1
            val y = (i / NIGHT + 0.5f) / NIGHT * 2 - 1
            val across = (side * x / sqrt(1 - y * y)).coerceIn(-1f, 1f)
            val light = ((across - from) / fade).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            ((1 - light) * depth * 255).roundToInt() shl 24 or (color and 0xFFFFFF)
        }
        return Bitmap.createBitmap(pixels, NIGHT, NIGHT, Bitmap.Config.ARGB_8888)
    }

    /**
     * Adds the lit part of a disc to [path]. A growing moon is lit on the right and a shrinking one on the left, as seen from the
     * northern half of the earth.
     */
    fun outline(path: Path, center: Offset, radius: Float, phase: Float) {
        val grows = phase <= 0.5f
        val side = if (grows) 1 else -1
        // The border of the light is half an ellipse. It bulges to the lit side as a crescent and to the other side when more than half is lit.
        val bulge = cos(phase * 2 * PI).toFloat()
        path.moveTo(center.x, center.y - radius)
        path.arcTo(Rect(center, radius), -90f, 180f * side, false)
        val half = abs(bulge) * radius
        path.arcTo(Rect(center.x - half, center.y - radius, center.x + half, center.y + radius), 90f, (if (bulge > 0) -180f else 180f) * side, false)
        path.close()
    }
}
