// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoronaTest {
    /** The light all around the sun, [radii] of the sun away from its middle. */
    private fun ring(radii: Float) = List(360) { degrees ->
        val angle = degrees * PI / 180
        Corona.light((radii * Corona.SUN * cos(angle)).toFloat(), (radii * Corona.SUN * sin(angle)).toFloat())
    }

    @Test fun isBrightestAtTheSunAndFadesAway() {
        val rings = listOf(1f, 1.1f, 1.3f, 1.6f, 2f, 2.4f, 2.7f).map { ring(it).average() }
        assertEquals("the edge of the sun is as bright as can be", 1.0, rings[0], 0.01)
        assertEquals("$rings", rings.sortedDescending(), rings)
    }

    /** Otherwise one would see that it is a square picture. */
    @Test fun nothingIsLeftAtTheEdgesOfThePicture() {
        for (i in -20..20) for (edge in listOf(-0.996f, 0.996f)) {
            assertTrue(Corona.light(i / 20f, edge) < 0.002f)
            assertTrue(Corona.light(edge, i / 20f) < 0.002f)
        }
    }

    @Test fun raysReachFartherAtTheSides() {
        val ring = ring(1.8f)
        assertTrue("some are much brighter than what lies between them", ring.max() > 1.5 * ring.min())
        val sides = (ring.take(20) + ring.takeLast(20) + ring.subList(160, 200)).average()
        val poles = (ring.subList(75, 105) + ring.subList(255, 285)).average()
        assertTrue("sides $sides, poles $poles", sides > poles)
    }

    @Test fun hasNoSeam() {
        val ring = ring(1.4f)
        val steps = (ring + ring.first()).zipWithNext { a, b -> kotlin.math.abs(a - b) }
        assertTrue("${steps.max()}", steps.max() < 0.03f)
    }
}
