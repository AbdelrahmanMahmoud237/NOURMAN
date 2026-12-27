// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PulseTest {
    private val pulse = Pulse()
    private fun Int.ms() = this * 1_000_000L
    /** The song [key], [ms] after the start, at [positionMs]. */
    private fun look(ms: Int, positionMs: Double, key: Long = 1, speed: Float = 1f) = pulse.playing(key, positionMs, ms.ms(), speed, 1f)

    @Test fun `says nothing before the sound runs`() {
        pulse.turn(0)
        assertNull(look(10, 5000.0))
        assertNull("it still stands", look(60, 5000.0))
        assertNull(look(110, 5012.0))
        val beat = look(160, 5062.0)
        assertNotNull(beat)
        assertFalse("not sure of its own delay yet", beat!!.exact)
        assertTrue(look(1300, 6202.0)!!.exact)
    }

    @Test fun `every turn is another round`() {
        pulse.turn(0)
        look(10, 0.0)
        val first = look(60, 50.0)!!.round
        pulse.turn(100.ms())
        val paused = pulse.paused(1, 90.0, 100.ms(), 1f, 1f)
        assertFalse(paused.playing)
        assertEquals(first + 1, paused.round)
    }

    @Test fun `another song has to run first, too`() {
        pulse.turn(0)
        look(10, 9000.0)
        assertNotNull(look(60, 9050.0))
        assertNull(look(110, -300.0, key = 2))
        assertEquals(-250.0, look(160, -250.0, key = 2)!!.positionMs, 0.0)
    }

    @Test fun `knows the speed`() {
        pulse.turn(0)
        look(0, 0.0, speed = 2f)
        assertNotNull(look(100, 200.0, speed = 2f))
        assertNull(look(200, 300.0, speed = 2f))
    }

    @Test fun `an output that never runs evenly is taken as it is`() {
        pulse.turn(0)
        look(0, 0.0)
        assertNull(look(1000, 900.0))
        assertNotNull(look(3100, 3500.0))
    }
}
