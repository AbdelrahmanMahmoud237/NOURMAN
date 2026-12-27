// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Names that another phone chose. */
class ShelfTest {
    @Test fun leavesGoodNamesAlone() {
        for (name in listOf("Song.mp3", "01 - Jóga (Live).flac", "أغنية.opus", "夜.m4a", "A.B.C.ogg", "It's & more, 100% #1.wav")) assertEquals(name, Shelf.fileName(name))
    }

    @Test fun neverLeadsOutOfTheFolder() {
        for (name in listOf("../../secret.mp3", "/data/x.mp3", "..", ".", "a\\b.mp3", "C:\\x.mp3", "....//x.mp3", "x\u0000.mp3", ".hidden.mp3")) {
            val safe = Shelf.fileName(name)
            assertFalse(safe, safe.any { it in "/\\:\u0000" })
            assertFalse(safe, safe.startsWith("."))
            assertTrue(safe, safe.substringBefore('.').isNotEmpty())
        }
        assertEquals("Song.mp3", Shelf.fileName(".mp3"))
        assertEquals("Song", Shelf.fileName(""))
    }

    @Test fun fitsIntoTheFileSystem() {
        for (name in listOf("x".repeat(500), "ع".repeat(300), "🌑".repeat(200))) {
            val safe = Shelf.fileName("$name.flac")
            assertTrue(safe.toByteArray().size <= 200)
            assertTrue(safe.endsWith(".flac"))
            assertFalse("half a character", safe.substringBeforeLast('.').last().isHighSurrogate())
        }
        assertEquals("a strange ending is cut", "a.verylong", Shelf.fileName("a.verylongending"))
    }

    @Test fun namesOfPhonesLeaveRoomForTheQuestion() {
        for (name in listOf("Redmi Note 14", "Mum’s phone", "Mi 11 Lite 5G", "📱 mine")) assertEquals(name, briefName(name))
        assertEquals("one line", "A B", briefName(" A\n\tB "))
        assertEquals("", briefName("\u0000 \u202E"))
        assertEquals("nothing is turned around", "abc", briefName("a\u202Eb\u2067c"))
        for (name in listOf("x".repeat(500), "🌑".repeat(200), "ه".repeat(300))) {
            val brief = briefName(name)
            assertTrue(brief, brief.length <= 30 && '…' in brief)
            assertFalse("half a character", brief.substringBefore('…').last().isHighSurrogate())
        }
        assertEquals("kept to itself", "\u2068هاتف أحمد\u2069", briefName("هاتف أحمد"))
        assertEquals("also when it comes back from the memory", briefName("هاتف أحمد"), briefName(briefName("هاتف أحمد")))
    }

    @Test fun albumsBecomeFolders() {
        assertEquals("AC_DC_ Live", Shelf.clean("AC/DC: Live", ""))
        assertEquals("", Shelf.clean("...", ""))
    }
}
