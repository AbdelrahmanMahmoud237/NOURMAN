// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import io.github.abdelrahmanmahmoud237.nourman.lyrics.Line
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTextTest {
    private fun marks(query: String, text: String) = SearchText.query(query).marks(text).map { text.substring(it) }

    @Test fun cutsTextIntoWords() {
        assertEquals("dont stop the cafe noir", SearchText.index("Don't stop — the CAFÉ-Noir!"))
        assertEquals("月 の 光 love", SearchText.index("月の光 Love"))
        assertEquals("marks inside Hindi words stay", "किताब", SearchText.index("किताब"))
        assertEquals("", SearchText.index("... !"))
        assertTrue(SearchText.query("\"* OR (").allWords().all { it.isLetterOrDigit() || it in "\"* " })
        assertTrue(SearchText.query(" ?!").isEmpty)
    }

    @Test fun marksWhatWasSearchedFor() {
        assertEquals(listOf("paper", "Moons"), marks("moon pap", "I was counting paper Moons"))
        assertEquals(listOf("Café"), marks("cafe", "Le Café"))
        assertEquals(listOf("の光"), marks("の光", "月の光、の"))
        assertEquals(emptyList<String>(), marks("光月", "月の光"))
        assertEquals(listOf("Don’t"), marks("dont", "Don’t"))
    }

    @Test fun findsArabicWithAndWithoutWhatIsAttached() {
        assertEquals(listOf("القَمَر"), marks("قمر", "ضوء القَمَر"))
        assertEquals(listOf("قمر"), marks("القمر", "يا قمر الليل"))
        assertEquals(listOf("والقمر"), marks("القمر", "الليل والقمر"))
        assertEquals(listOf("وكنت"), marks("كنت", "وكنت أعد"))
        assertEquals(listOf("أحبك"), marks("احبك", "كم أحبك"))
        assertEquals(listOf("نهاية"), marks("نهايه", "بلا نهاية"))
    }

    @Test fun findsTheBestLine() {
        val lines = Lrc.parse("[00:01.00]Paper on the floor\n[00:02.00]Moons made of paper\n[00:03.00]Counting paper moons\n[00:04.00]paper moons").lines
        assertEquals(3000L, SearchText.query("paper moon").find(lines)?.line?.startMs)
        assertEquals("one word is better than none", 1000L, SearchText.query("paper elephants").find(lines)?.line?.startMs)
        assertNull(SearchText.query("elephants").find(lines))
    }

    @Test fun readsTimesFromTags() {
        fun lines(vararg entries: Pair<Int, String>) = Lrc.parse(FileTags.synced(entries.joinToString("") { "${it.first}\u001F${it.second}\u001E" }.trim())).lines
        assertEquals(listOf(Line("One", 1000), Line("Two", 2500)), lines(1000 to "One", 2500 to "Two"))
        assertEquals(
            listOf(Line("I was", 1000, listOf(Word(1000, 0, 1), Word(1400, 2, 5))), Line("here", 2000, listOf(Word(2000, 0, 4)))),
            lines(1000 to "I", 1400 to " was", 2000 to "\nhere"),
        )
        val tags = FileTags.of(arrayOf("LYRICS:deu", "Plain", "lyrics-eng", "[00:01.00]Timed", "TITLE", "T"))
        assertEquals("[00:01.00]Timed", tags.lyrics)
    }
}
