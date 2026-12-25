// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import io.github.abdelrahmanmahmoud237.nourman.player.SoundAnalysis.Measures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimatesTest {
    private val song = SongToHear(1, "", "", "h", 0, null)

    @Test fun loudBusySongsHaveMoreEnergy() {
        val quiet = Estimates.of(song, Measures(70f, 0.6f, -24f, 9f, 700f, 1f))
        val middle = Estimates.of(song, Measures(100f, 0.6f, -14f, 9f, 1500f, 3f))
        val loud = Estimates.of(song, Measures(128f, 0.6f, -7f, 4f, 3000f, 7f))
        assertTrue("$quiet $middle $loud", quiet.energy!! < 25 && middle.energy!! in 45..65 && loud.energy!! > 85)
        assertEquals(0, Estimates.energy(-60f, 0f, 0))
        assertEquals(100, Estimates.energy(0f, 50f, 100))
    }

    @Test fun saysNothingWhereThereIsNothingToSay() {
        assertNull("no steady beat", Estimates.of(song, Measures(120f, 0.05f, -14f, 9f, 1500f, 3f)).tempo)
        assertNull("silence", Estimates.of(song, Measures(0f, 0f, -70f, 0f, 0f, 0f)).energy)
        assertNull(Estimates.of(song, null).loudness)
        assertEquals(0, Estimates.brightness(0f))
        assertEquals(100, Estimates.brightness(9000f))
    }

    @Test fun rulesOnEstimatesCanBeBelowZero() {
        assertTrue(Rule(Field.LOUDNESS, Test1.AT_LEAST, "-20").isComplete)
        assertFalse(Rule(Field.YEAR, Test1.AT_LEAST, "-20").isComplete)
        assertTrue(Vibe.FIELDS.all { Rule.of(it).isComplete == (it.range != null) })
        assertEquals("-20", Rule.of(Field.LOUDNESS).value)
        for (rules in Vibe.DEFAULTS) assertEquals(rules, Rules.decode(rules.encode()))
    }
}
private typealias Test1 = io.github.abdelrahmanmahmoud237.nourman.library.Test
