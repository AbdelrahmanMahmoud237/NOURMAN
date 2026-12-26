// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixesTest {
    private fun song(id: Long, artist: Long = id, year: Int? = 2000, tempo: Int? = 120, energy: Int? = 50, brightness: Int? = 50, genre: Boolean = false, together: Boolean = false) =
        MixRow(id, artist, year, tempo, energy, brightness, genre, together)

    @Test fun risesToTheMiddleAndSetsAgain() {
        assertEquals(listOf(1, 3, 5, 7, 6, 4, 2), Mixes.riseAndSet((7 downTo 1).toList()) { it })
        assertEquals(listOf(1, 2), Mixes.riseAndSet(listOf(2, 1)) { it })
        assertEquals(emptyList<Int>(), Mixes.riseAndSet(emptyList<Int>()) { it })
    }

    @Test fun chanceIsTheSameAllDayAndSpreadsEvenly() {
        assertEquals(Mixes.chance(17, 20_800), Mixes.chance(17, 20_800), 0f)
        for (day in listOf(20_800L, 20_801L)) {
            val tenths = (1L..10_000L).groupingBy { (Mixes.chance(it, day) * 10).toInt() }.eachCount()
            assertEquals((0..9).toSet(), tenths.keys)
            assertTrue("$tenths", tenths.values.all { it in 900..1100 })
        }
        fun first(day: Long) = (1L..10_000L).sortedBy { Mixes.chance(it, day) }.take(30)
        assertTrue("two days have few songs in common", first(20_800).intersect(first(20_801).toSet()).size < 5)
    }

    @Test fun halfTheTempoIsClose() {
        val a = song(1)
        assertEquals(0f, Mixes.distance(a, song(2)), 0.001f)
        assertTrue(Mixes.distance(a, song(2, tempo = 60)) < Mixes.distance(a, song(2, tempo = 100)))
        assertTrue(Mixes.distance(a, song(2, energy = 90)) > Mixes.distance(a, song(2, energy = 60)))
        assertTrue("songs nobody heard are further away than similar ones", Mixes.distance(a, song(2, tempo = null, energy = null, brightness = null)) > Mixes.distance(a, song(2, tempo = 130, energy = 65)))
        assertTrue(Mixes.distance(a, song(2, energy = 80, genre = true)) < Mixes.distance(a, song(2, energy = 80)))
    }

    @Test fun similarSongsComeFirstAndFromManyArtists() {
        val close = List(20) { song(100L + it, artist = 7, tempo = 121, energy = 51, genre = true) }
        val others = List(20) { song(200L + it, tempo = 128, energy = 58, genre = true) }
        val far = List(20) { song(300L + it, tempo = 90, energy = 5) }
        val chosen = Mixes.closest(song(1), (far + others + close).shuffled(), 20, 5)
        assertEquals(20, chosen.toSet().size)
        assertEquals("one artist does not fill the list", 3, chosen.count { it in 100..199 })
        assertEquals(17, chosen.count { it in 200..299 })
        assertTrue("$chosen", chosen.zipWithNext().none { (a, b) -> a in 100..199 && b in 100..199 })
        // Without others the artist may go on.
        assertEquals(20, Mixes.closest(song(1), close, 20, 5).size)
        assertNotEquals("another choice each time", chosen, Mixes.closest(song(1), far + others + close, 20, 6))
    }
}
