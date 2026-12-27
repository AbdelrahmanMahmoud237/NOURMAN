// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.lyrics

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatcherTest {
    private val matcher = Matcher(
        listOf(
            SongFacts(1, "Paper Moons", "Lune Atlas", "01 Paper Moons", "Slow Tides", 328_000),
            SongFacts(2, "Paper Moons (Live)", "Lune Atlas", "07 Paper Moons Live", "Live", 401_000),
            SongFacts(3, "Harbour", "Nadir", "track03", "Mixtape", 200_000),
            SongFacts(4, "Harbour", "Kestrel", "Harbour", "Kestrel", 180_000),
            SongFacts(5, "قمر من ورق", "ليلى", "قمر", "عربي", 240_000),
            SongFacts(6, "Glass Letters", "Nadir", "Nadir - Glass Letters", "Album", 210_000),
            SongFacts(7, "Glass Letters", "Nadir", "12 Glass Letters", "Best Of", 211_000),
            SongFacts(8, "Intro", null, "01 Intro", "One", 60_000),
            SongFacts(9, "Intro", null, "01 Intro", "Two", 60_000),
        ),
    ) { it.lowercase(Locale.ROOT) }

    private fun sure(id: Long, file: String, folder: String = "", info: LrcInfo = LrcInfo()) = assertEquals(file, Match(listOf(id), true), matcher.match(file, folder, info))
    private fun unsure(first: Long?, file: String, folder: String = "", info: LrcInfo = LrcInfo()) = matcher.match(file, folder, info).let {
        assertTrue("$file: $it", !it.sure)
        assertEquals(file, first, it.songs.firstOrNull())
    }

    @Test fun isSureWhenTwoThingsAgree() {
        sure(1, "Lune Atlas - Paper Moons.lrc")
        sure(1, "Paper_Moons.lrc", info = LrcInfo("Paper Moons", "Lune Atlas"))
        sure(1, "01 Paper Moons.txt")
        sure(3, "03. Harbour - Nadir.lrc")
        sure(3, "track03.lrc", "Mixtape")
        sure(5, "ليلى - قمر من ورق.lrc")
        sure(8, "01 Intro.lrc", "One")
    }

    @Test fun asksWhenItCouldBeAnother() {
        unsure(1, "Paper Moons.lrc")
        sure(3, "Harbour.lrc", info = LrcInfo("Harbour", "Nadir", lengthMs = 200_000))
        unsure(1, "Paper Moon.lrc")
        unsure(3, "track03.lrc")
        unsure(8, "01 Intro.lrc")
        unsure(null, "Something else.lrc")
        unsure(6, "Nadir - Glass Letters 2024 demo.lrc")
        unsure(1, "Paper Moons in the rain.lrc")
        unsure(null, "Harbour lights.lrc") // one common word is no reason to ask
        unsure(null, "2.lrc")
    }

    @Test fun theLengthTellsVersionsApart() {
        unsure(2, "Lune Atlas - Paper Moons.lrc", info = LrcInfo(lengthMs = 401_000))
        assertEquals(Match(listOf(6, 7), true), matcher.match("Nadir - Glass Letters (Remastered).lrc", "", LrcInfo(lengthMs = 210_000)).let { it.copy(songs = it.songs.sorted()) })
    }

    @Test fun staysFastWithBigLibraries() {
        val big = Matcher(List(10_000) { SongFacts(it.toLong(), "The Song of Number $it", "Artist ${it % 500}", "$it", "", 1000) }) { it.lowercase(Locale.ROOT) }
        val start = System.nanoTime()
        repeat(500) { assertEquals(it.toLong(), big.match("Artist ${it % 500} - The Song of Number $it.lrc", "", LrcInfo()).songs[0]) }
        repeat(100) { big.match("The unknown song of $it nights.lrc", "", LrcInfo()) }
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("$ms ms", ms < 3000)
    }
}
