// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.lyrics

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LrcTest {
    private fun starts(lyrics: Lyrics) = lyrics.lines.map { it.startMs }
    private fun texts(lyrics: Lyrics) = lyrics.lines.map { it.text }

    @Test fun readsLinesAndTags() {
        val (lyrics, info) = Lrc.read("\uFEFF[ti:Paper Moons]\r\n[ar: Lune Atlas ]\r\n[length: 5:28]\r\n\r\n[00:01.50]One\r\n[00:02.5] Two \r\n[1:03]Three\r\n[01:04:25]Four")
        assertEquals(LrcInfo("Paper Moons", "Lune Atlas", null, 328_000), info)
        assertEquals(listOf(1500L, 2500L, 63_000L, 64_250L), starts(lyrics))
        assertEquals(listOf("One", "Two", "Three", "Four"), texts(lyrics))
        assertEquals(Sync.LINE, lyrics.sync)
    }

    @Test fun plainTextStaysAsItIs() {
        val lyrics = Lrc.parse("\n[Verse 1: Somebody]\nHello <3\n\n\n\nWorld [live]\n\n")
        assertEquals(listOf("[Verse 1: Somebody]", "Hello <3", "", "World [live]"), texts(lyrics))
        assertEquals(Sync.NONE, lyrics.sync)
        assertNull(lyrics.activeStart(99))
    }

    @Test fun repeatedLinesAppearAtEachTime() {
        val lyrics = Lrc.parse("[00:10.00][00:30.00]Chorus <00:11.00>here\n[00:20.00]Verse")
        assertEquals(listOf("Chorus here", "Verse", "Chorus here"), texts(lyrics))
        assertEquals(listOf(30_000L, 31_000L), lyrics.lines[2].words.map { it.startMs })
    }

    @Test fun offsetMovesEverythingEarlier() {
        assertEquals(listOf(0L, 1500L), starts(Lrc.parse("[offset:+500]\n[00:00.20]A\n[00:02.00]B")))
        assertEquals(listOf(2500L), starts(Lrc.parse("[00:02.00]B\n[offset:-500]")))
    }

    @Test fun readsWords() {
        val spaced = Lrc.parse("[00:01.00] <00:01.00> I <00:01.40> was <00:02.00> counting <00:03.00>").lines.single()
        assertEquals("I was counting", spaced.text)
        assertEquals(listOf(Word(1000, 0, 1), Word(1400, 2, 5), Word(2000, 6, 14)), spaced.words)
        assertEquals(3000L, spaced.endMs)
        // Syllables without a space, square brackets, and no time for the line itself.
        assertEquals(Line("counting", 1000, listOf(Word(1000, 0, 5), Word(1500, 5, 8))), Lrc.parse("[00:01.00]count[00:01.50]ing").lines.single())
        assertEquals(Line("ab", 1000, listOf(Word(1000, 0, 1), Word(1500, 1, 2))), Lrc.parse("<00:01.00>a<00:01.50>b").lines.single())
    }

    @Test fun writingAndReadingGivesTheSame() {
        for (text in listOf(
            "[00:01.00]One\n[00:02.00]\n[00:03.00]Two\nno time\n",
            "[00:01.00]<00:01.00>I <00:01.40>was <00:02.00>count<00:02.30>ing<00:03.00>\n",
            "[00:01.00]So <00:01.40>late\n",
            "[00:12.34]<00:12.34>قمر <00:13.00>من <00:13.50>ورق\n",
            "Plain\n\ntext\n",
        )) {
            val lyrics = Lrc.parse(text)
            assertEquals(lyrics, Lrc.parse(Lrc.write(lyrics, LrcInfo("T", "A", "B", 61_000))))
        }
        assertEquals("[ti:T]\n[length:01:01]\n[01:02.03]x\n", Lrc.write(Lyrics(listOf(Line("x", 62_039))), LrcInfo("T", lengthMs = 61_000)))
    }

    @Test fun findsTheLineBeingSung() {
        val lyrics = Lrc.parse("[00:01.00]Hola\n[00:01.00]Hello\n[00:05.00]Adios")
        assertNull(lyrics.activeStart(999))
        assertEquals(1000L, lyrics.activeStart(1000))
        assertEquals(1000L, lyrics.activeStart(4999))
        assertEquals(5000L, lyrics.activeStart(60_000))
        assertEquals(1000L, lyrics.nextStart(0))
        assertEquals(5000L, lyrics.nextStart(1000))
        assertNull(lyrics.nextStart(5000))
    }

    @Test fun wordsEndWhenTheNextBegins() {
        val lyrics = Lrc.parse("[00:01.00]<00:01.00>a <00:02.00>b\n[00:02.40]<00:02.40>c")
        val (first, second) = lyrics.lines
        assertEquals(listOf(2000L, 2400L), listOf(lyrics.wordEnd(first, 0), lyrics.wordEnd(first, 1)))
        assertEquals(3400L, lyrics.wordEnd(second, 0))
    }

    @Test fun brokenFilesDoNotThrow() {
        for (text in listOf("", "[", "[]", "[99999:99.999]x", "[00:61.00]x", "<00:01.00>", "[00:01.00]<", "[00:01.00]<00:01.00><00:02.00>", "\u0000\r\r\n[offset:x]"))
            Lrc.write(Lrc.parse(text))
    }

    @Test fun guessesOldEncodings() {
        val arabic = "وكنت أعد أقمار الورق\nوالليل طويل"
        fun bytes(text: String, charset: String) = text.toByteArray(Charset.forName(charset))
        for (charset in listOf("UTF-8", "UTF-16", "windows-1256")) assertEquals(arabic, TextFile.decode(bytes(arabic, charset), "en"))
        assertEquals("Où est ma forêt", TextFile.decode(bytes("Où est ma forêt", "windows-1252"), "ar"))
        assertEquals("Белая ночь опустилась как облако", TextFile.decode(bytes("Белая ночь опустилась как облако", "windows-1251"), "en"))
        assertEquals("月の光が", TextFile.decode(bytes("月の光が", "Shift_JIS"), "ja"))
    }
}
