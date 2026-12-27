// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import kotlin.math.abs
import kotlin.math.roundToInt

/** Finds the color that a picture would throw into a dark room. */
object Tone {
    private const val HUES = 18
    /** Pictures with less color than this are gray to the eye. */
    private const val GRAY = 0.035f

    /** The color that stands out most among [pixels], as light: bright, and not stronger than light can be. Null for gray pictures. */
    fun of(pixels: IntArray): Int? {
        val weights = FloatArray(HUES)
        val hues = FloatArray(HUES)
        val strengths = FloatArray(HUES)
        for (pixel in pixels) {
            val (hue, strength, value) = hsv(pixel)
            val weight = strength * value * value
            val at = (hue / 360 * HUES).toInt().coerceAtMost(HUES - 1)
            weights[at] += weight
            hues[at] += hue * weight
            strengths[at] += strength * weight
        }
        // A color lies on the border of two steps as often as inside of one, so neighbors count as well.
        fun around(at: Int) = weights[at] + 0.5f * (weights[(at + 1) % HUES] + weights[(at + HUES - 1) % HUES])
        val best = (0 until HUES).maxByOrNull(::around) ?: return null
        if (pixels.isEmpty() || weights[best] <= 0f || around(best) / pixels.size < GRAY) return null
        return rgb(hues[best] / weights[best], (strengths[best] / weights[best]).coerceIn(0.3f, 0.68f), 0.92f)
    }

    private fun hsv(color: Int): Triple<Float, Float, Float> {
        val r = (color shr 16 and 0xFF) / 255f
        val g = (color shr 8 and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val range = max - minOf(r, g, b)
        if (range == 0f) return Triple(0f, 0f, max)
        val hue = when (max) {
            r -> 60 * ((g - b) / range)
            g -> 60 * ((b - r) / range + 2)
            else -> 60 * ((r - g) / range + 4)
        }
        return Triple((hue + 360) % 360, range / max, max)
    }

    private fun rgb(hue: Float, strength: Float, value: Float): Int {
        val chroma = value * strength
        val x = chroma * (1 - abs(hue / 60 % 2 - 1))
        val (r, g, b) = when ((hue / 60).toInt() % 6) {
            0 -> Triple(chroma, x, 0f); 1 -> Triple(x, chroma, 0f); 2 -> Triple(0f, chroma, x)
            3 -> Triple(0f, x, chroma); 4 -> Triple(x, 0f, chroma); else -> Triple(chroma, 0f, x)
        }
        fun channel(part: Float) = ((part + value - chroma) * 255).roundToInt().coerceIn(0, 255)
        return 0xFF shl 24 or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }
}
