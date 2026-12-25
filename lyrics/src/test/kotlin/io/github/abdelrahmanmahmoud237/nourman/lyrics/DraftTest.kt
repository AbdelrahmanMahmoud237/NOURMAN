// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftTest {
    private val synced = Draft.of(Lrc.parse("[00:01.00]One\n[00:02.00]<00:02.00>Two <00:02.50>words\n[00:03.00]Three"))
    private fun starts(draft: Draft) = draft.lines.map { it.startMs }

    @Test fun changedTextKeepsTimes() {
        assertEquals(synced, synced.withText(synced.text))
        val reworded = synced.withText("One\nTwo other words\nThree")
        assertEquals(listOf(1000L, 2000L, 3000L), starts(reworded))
        assertTrue("times of words that changed are gone", reworded.lines[1].words.isEmpty())
        assertEquals(listOf(1000L, null, 2000L, 3000L), starts(synced.withText("One\nNew\nTwo words\nThree")))
        assertEquals(2, synced.withText("One\nNew\nTwo words\nThree").lines[2].words.size)
        assertEquals(listOf(1000L, 3000L), starts(synced.withText("One\nThree")))
        assertEquals(listOf(null, 2000L, null, null), starts(synced.withText("Zero\nTwo words\nx\ny")))
        assertEquals(listOf<Long?>(null), starts(synced.withText("")).takeLast(1))
    }

    @Test fun tappingGivesLinesTheirTimes() {
        var draft = Draft.of(Lrc.parse("One\n\nTwo\nThree"))
        for (ms in listOf(100L, 200L, 300L, 400L)) draft = draft.stampLine(ms)
        assertEquals("empty lines are skipped, and tapping past the end does nothing", listOf(100L, null, 200L, 300L), starts(draft))
        assertEquals(4, draft.line)
        // Doing one line again moves its words along.
        val again = synced.at(1).stampLine(2100)
        assertEquals(listOf(2100L, 2600L), again.lines[1].words.map { it.startMs })
    }

    @Test fun tappingGivesWordsTheirTimes() {
        var draft = Draft.of(Lrc.parse("I was\nhere"))
        for (ms in listOf(100L, 250L, 400L)) draft = draft.stampWord(ms)
        assertEquals(listOf(Line("I was", 100, listOf(Word(100, 0, 1), Word(250, 2, 5))), Line("here", 400, listOf(Word(400, 0, 4)))), draft.lines)
        assertEquals("a line can be done over", listOf(Word(500, 0, 1)), draft.at(0).stampWord(500).lines[0].words)
        assertEquals("time never runs backwards inside a line", 100L, draft.at(0, 1).stampWord(50).lines[0].words[1].startMs)
    }

    @Test fun splitsScriptsWithoutSpaces() {
        fun parts(text: String) = Draft.split(text).map { text.substring(it) }
        assertEquals(listOf("I", "was", "here,", "now"), parts(" I was  here, now"))
        assertEquals(listOf("قمر", "من", "ورق"), parts("قمر من ورق"))
        assertEquals(listOf("月", "の", "光、", "love", "を"), parts("月の光、loveを"))
        assertTrue(parts("  ").isEmpty())
    }

    @Test fun movesTimes() {
        assertEquals(listOf(0L, 500L, 1500L), starts(synced.shift(-1500)))
        assertEquals(listOf(1000L, 2100L, 3000L), starts(synced.nudge(1, 100)))
        assertEquals(listOf(1000L, null, 3000L), starts(synced.clearTime(1)))
        assertEquals(Sync.NONE, synced.clearTimes().lyrics.sync)
    }

    @Test fun undoAndRedo() {
        var history = History("a").change("ab", "typing").change("abc", "typing").change("abd")
        assertEquals("abc", history.undo().now)
        assertEquals("typing counts as one step", "a", history.undo().undo().now)
        assertFalse(history.undo().undo().canUndo)
        assertEquals("abd", history.undo().undo().redo().redo().now)
        history = history.undo().change("new")
        assertFalse("a new change ends what could be done again", history.canRedo)
        assertEquals("typing after undo is a new step", "abc", history.undo().change("abcd", "typing").undo().now)
        assertEquals(history, history.change("new"))
    }

    @Test fun stylesAreLayered() {
        val general = LyricsStyle().with(mapOf("size" to "40", "align" to "CENTER"))
        val song = general.copy(size = 50, sung = 0xFF00FF00.toInt())
        val changes = LyricsStyle.decode(LyricsStyle.encode(song.changesFrom(general)))
        assertEquals(mapOf("size" to "50", "sung" to "FF00FF00"), changes)
        assertEquals(song, general.with(changes))
        assertEquals("the rest follows the general look", Align.END, general.copy(align = Align.END).with(changes).align)
        assertEquals(LyricsStyle(size = 72), LyricsStyle().with(mapOf("size" to "999", "weight" to "x", "align" to "?", "font" to "../x", "none" to "1")))
        assertEquals(emptyMap<String, String>(), LyricsStyle.decode(null))
    }

    @Test fun newLinesAreTheNextToGetATime() {
        val new = Draft.of(Lyrics(emptyList())).withText("One\nTwo")
        assertEquals(0, new.line)
        val done = new.stampLine(1000).stampLine(2000)
        assertEquals(2, done.line)
        assertEquals(2, done.withText("One\nTwo\nThree").line)
        assertEquals("nothing is left to do", 2, done.withText("One\nTwo!").line)
    }
}
