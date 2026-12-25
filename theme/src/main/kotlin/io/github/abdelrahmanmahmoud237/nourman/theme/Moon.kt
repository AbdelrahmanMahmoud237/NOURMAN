// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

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
