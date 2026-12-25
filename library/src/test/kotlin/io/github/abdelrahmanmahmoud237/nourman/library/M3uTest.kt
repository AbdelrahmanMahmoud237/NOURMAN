// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uTest {
    private fun song(id: Long, location: String, title: String, artist: String? = null, seconds: Int = 200) =
        SongFile(id, title, TextKey.of(title), artist, TextKey.of(artist.orEmpty()), seconds * 1000L, location)

    private val songs = listOf(
        song(1, "primary:Music/Moon/01.mp3", "Tide", "Lune Atlas"),
        song(2, "primary:Music/Sun/01.mp3", "Noon", "Sol", 100),
        song(3, "1A2B-3C4D:Songs/قمر.flac", "قمر", "نور"),
        song(4, "primary:Music/Mix/live.wav", "High", "Duo", 2),
        song(5, "primary:Music/Mix/live.wav", "Low", "Duo", 3),
        song(6, "primary:Music/Caf\u00e9 100%.mp3", "Café 100%"),
    )
    private val finder = M3u.Finder(songs)
    private fun find(path: String, name: String? = null, seconds: Int? = null) = finder.find(M3u.Entry(path, name, seconds))

    @Test fun readsNamesLengthsAndPaths() {
        val text = "\uFEFF#EXTM3U\r\n#EXTINF:200,Lune Atlas - Tide\r\nMoon\\01.mp3\r\n\r\n#EXTINF:-1 logo=\"a,b\",Radio\n#EXTGRP:x\nlive.wav\nplain.mp3"
        assertEquals(
            listOf(M3u.Entry("Moon\\01.mp3", "Lune Atlas - Tide", 200), M3u.Entry("live.wav", "Radio", null), M3u.Entry("plain.mp3", null, null)),
            M3u.parse(text),
        )
        assertTrue(M3u.parse("").isEmpty())
    }

    @Test fun findsSongsFromOtherPlaces() {
        assertEquals(1L, find("C:\\Users\\Me\\Music\\Moon\\01.mp3"))
        assertEquals(2L, find("../Sun/01.mp3"))
        assertEquals(3L, find("/storage/1A2B-3C4D/Songs/قمر.flac"))
        assertEquals(6L, find("Cafe\u0301 100%.mp3"))
        assertEquals(6L, find("file:///home/me/Caf%C3%A9%20100%25.mp3"))
        assertEquals("by name only", 1L, find("/gone/other.ogg", "Lune Atlas - Tide", 201))
        assertEquals("the length decides", 2L, find("01.mp3", null, 100))
    }

    @Test fun tellsSongsOfOneFileApart() {
        assertEquals(5L, find("Mix/live.wav", "Duo - Low", 3))
        assertEquals(4L, find("Mix/live.wav", "Duo - High", 2))
    }

    @Test fun doesNotGuess() {
        assertEquals("two files have this name", null, find("01.mp3"))
        assertEquals(null, find("/x/live2.wav", "Duo - Low", 90))
        assertEquals(null, find("nothing.mp3"))
        assertEquals("another length", null, find("elsewhere/قمر.flac", null, 20))
        assertEquals(null, find("100%zz.mp3"))
    }

    @Test fun whatWasWrittenIsFoundAgain() {
        val text = M3u.write("My\nlist", songs)
        assertTrue(text.startsWith("#EXTM3U\n#PLAYLIST:My list\n"))
        assertTrue(text.contains("#EXTINF:200,نور - قمر\n/storage/1A2B-3C4D/Songs/قمر.flac\n"))
        assertEquals(songs.map { it.id }, M3u.parse(text).map(finder::find))
        assertEquals(null, M3u.path("content://x/y"))
    }

    @Test fun rulesSurviveSaving() {
        val rules = Rules(false, listOf(Rule(Field.TITLE, Test1.CONTAINS, "a\tb"), Rule(Field.LAST_PLAYED, Test1.NOT_WITHIN, "30")), SongSort.PLAYS, false, 50)
        assertEquals(rules.copy(rules = listOf(rules.rules[0].copy(value = "a b"), rules.rules[1])), Rules.decode(rules.encode()))
        assertEquals(Rules(), Rules.decode(null))
        assertEquals(Rules(), Rules.decode("nonsense\nWHAT\tIS"))
        assertFalse(Rule(Field.YEAR, Test1.AT_LEAST, "soon").isComplete)
        assertFalse(Rule(Field.TITLE, Test1.IS, " ").isComplete)
        assertFalse("not a test for this field", Rule(Field.TITLE, Test1.YES).isComplete)
        assertTrue(Rule(Field.MINUTES, Test1.AT_LEAST, "2,5").isComplete)
        for (kind in FieldKind.entries) assertTrue(kind.tests.isNotEmpty())
    }
}

private typealias Test1 = io.github.abdelrahmanmahmoud237.nourman.library.Test
