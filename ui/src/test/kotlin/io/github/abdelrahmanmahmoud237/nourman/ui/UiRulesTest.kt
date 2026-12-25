// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.library.SongDetails
import io.github.abdelrahmanmahmoud237.nourman.player.RepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UiRulesTest {
    @Test fun `a dragged entry shows the queue as it will be`() {
        fun order(from: Int, to: Int) = List(5) { Reorder.source(it, from, to) }
        assertEquals(listOf(0, 1, 2, 3, 4), order(-1, -1))
        assertEquals(listOf(0, 1, 2, 3, 4), order(2, 2))
        for (from in 0..4) for (to in 0..4) {
            val expected = (0..4).toMutableList().apply { add(to, removeAt(from)) }
            assertEquals("$from to $to", expected, order(from, to))
        }
    }

    @Test fun `pinching changes columns at the middle between two sizes and stops at the ends`() {
        assertEquals(3, nextColumns(3, 1.2f, 2..5))
        assertEquals(2, nextColumns(3, 1.23f, 2..5))
        assertEquals(3, nextColumns(3, 0.88f, 2..5))
        assertEquals(4, nextColumns(3, 0.86f, 2..5))
        assertEquals(2, nextColumns(2, 9f, 2..5))
        assertEquals(5, nextColumns(5, 0.1f, 2..5))
        // After a step the leftover scale must not ask for the way back at once.
        for (n in 3..5) {
            val scale = 1.0001f * kotlin.math.sqrt(n / (n - 1f))
            assertEquals(n - 1, nextColumns(n, scale, 2..5))
            assertEquals(n - 1, nextColumns(n - 1, scale * (n - 1) / n, 2..5))
        }
    }

    @Test fun `next and previous wrap only when the queue repeats`() {
        val last = PlayerState(count = 3, currentIndex = 2)
        assertNull(last.nextIndex)
        assertEquals(1, last.previousIndex)
        assertEquals(0, last.copy(repeat = RepeatMode.ALL).nextIndex)
        assertEquals(2, last.copy(currentIndex = 0, repeat = RepeatMode.ALL).previousIndex)
        assertNull(PlayerState().nextIndex)
        assertNull(PlayerState(repeat = RepeatMode.ALL).previousIndex)
    }

    @Test fun `formats say what matters`() {
        fun details(codec: String, lossless: Boolean, bits: Int, rate: Int, bitrate: Int) =
            format(SongDetails(null, "", false, codec, lossless, bits, rate, bitrate))
        assertEquals("FLAC 24/96", details("flac", true, 24, 96000, 2500))
        assertEquals("FLAC 16/44.1", details("flac", true, 16, 44100, 900))
        assertEquals("MP3 320 kbps", details("mp3", false, 0, 44100, 320))
        assertEquals("DSD 2822.4 kHz", details("dsd", true, 1, 2822400, 5645))
        assertEquals("MOD", details("mod", false, 0, 0, 0))
    }

    @Test fun `times are short`() {
        assertEquals("0:07", time(7_900))
        assertEquals("12:03", time(723_000))
        assertEquals("1:00:00", time(3_600_000))
    }

    @Test fun backLeavesNoListWithoutAWayOut() {
        val album = io.github.abdelrahmanmahmoud237.nourman.library.Group("1", null, null, 1, 1, null)
        fun steps(from: LibraryUi) = generateSequence(from) { it.back() }.take(20).toList()
        assertEquals(1, steps(LibraryUi()).size)
        // A selection and a filter close before the album does.
        val deep = steps(LibraryUi(tab = Tab.ALBUMS, opened = album, filtering = true, selected = setOf(1)))
        assertEquals(listOf(1, 0, 0, 0), deep.map { it.selected.size })
        assertEquals(listOf(true, true, false, false), deep.map { it.filtering })
        assertEquals(listOf(album, album, album, null), deep.map { it.opened })
        // Lists from the More panel go back to it.
        assertEquals(
            listOf(Tab.FAVORITES to null, Tab.SONGS to Panel.MORE, Tab.SONGS to null),
            steps(LibraryUi(tab = Tab.FAVORITES)).map { it.tab to it.panel },
        )
    }
}
