// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import java.time.Instant
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoonTest {
    private fun at(time: String) = Moon.phase(Instant.parse(time).toEpochMilli())

    /** How far two places in the month are apart, in hours. */
    private fun hours(phase: Float, expected: Float): Double = abs((phase - expected + 1.5) % 1 - 0.5) * Moon.MONTH * 24

    /** Times published for these moons. The one of August 2026 is known to the minute, because it covered the sun. */
    @Test fun knowsWhenTheMoonIsNewAndFull() {
        for ((time, phase) in listOf(
            "2024-04-08T18:21:00Z" to 0f, "2026-08-12T17:37:00Z" to 0f, "2017-08-21T18:30:00Z" to 0f,
            "2000-01-21T04:40:00Z" to 0.5f, "2015-09-28T02:50:00Z" to 0.5f, "2026-03-03T11:38:00Z" to 0.5f, "2026-12-24T01:28:00Z" to 0.5f,
        )) assertTrue("$time: ${at(time)}", hours(at(time), phase) < 1)
    }

    @Test fun lightGrowsAndShrinks() {
        assertEquals(0f, Moon.lit(0f), 0.001f)
        assertEquals(0.5f, Moon.lit(0.25f), 0.001f)
        assertEquals(1f, Moon.lit(0.5f), 0.001f)
        assertEquals(0.5f, Moon.lit(0.75f), 0.001f)
    }
}
