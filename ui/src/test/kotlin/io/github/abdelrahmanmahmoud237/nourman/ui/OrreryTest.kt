// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.ui.geometry.Size
import io.github.abdelrahmanmahmoud237.nourman.player.Outputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrreryTest {
    @Test fun everyTimingHasAPlaceOfItsOwn() {
        for (ms in Outputs.TRIMS step 5) assertEquals(if (ms in -8..8) 0 else ms, Swing.trim(Swing.angle(ms)))
        assertEquals("zero is at the top", 0f, Swing.angle(0), 0f)
        assertEquals("nobody has to hit it exactly", 0, Swing.trim(Swing.angle(0) + 1.5f))
        assertEquals("nothing leads beyond the end", Outputs.TRIMS.last, Swing.trim(400f))
        assertEquals(Outputs.TRIMS.first, Swing.trim(-400f))
    }

    @Test fun aFingerMayPassTheBottom() {
        assertEquals(10f, Swing.turn(175f, -175f), 0.001f)
        assertEquals(-10f, Swing.turn(-175f, 175f), 0.001f)
        assertEquals(90f, Swing.turn(-45f, 45f), 0.001f)
    }

    @Test fun orbitsLieBetweenTheSunAndTheScale() {
        for (count in 1..8) {
            val orbits = Stage.orbits(count)
            assertEquals(count, orbits.size)
            assertEquals("from the inside out", orbits.sorted(), orbits)
            assertTrue("$count: ${orbits.first()} is in the sun", orbits.first() - MOON >= Stage.SUN)
            assertTrue("$count: ${orbits.last()} is on the scale", orbits.last() < Stage.SCALE)
            if (count in 2..4) assertTrue("$count: names touch each other", orbits.zipWithNext { a, b -> b - a }.min() >= NAME)
        }
        assertTrue("two moons at the top do not touch", Stage.orbits(3).zipWithNext { a, b -> b - a }.min() >= 2 * MOON - 4)
    }

    @Test fun whatIsDrawnIsFoundAgain() {
        for (size in listOf(Size(720f, 636f), Size(400f, 900f), Size(1200f, 500f))) {
            val stage = Stage(size)
            for (angle in listOf(-119f, -90f, 0f, 45f, 118f)) {
                val at = stage.at(136f, angle)
                assertEquals(angle, stage.angle(at), 0.01f)
                assertTrue("$at is not in $size", at.x in 0f..size.width && at.y in 0f..size.height)
            }
        }
    }

    @Test fun theCoronaWaitsForTheEnd() {
        assertEquals(0f, totality(0f), 0f)
        assertEquals(0f, totality(0.8f), 0f)
        assertEquals(1f, totality(1f), 0f)
    }

    private companion object {
        /** A moon that is on, with its ring. */
        const val MOON = 15f
        /** The height of a name on an orbit. */
        const val NAME = 17f
    }
}
