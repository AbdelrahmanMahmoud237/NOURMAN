// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import io.github.abdelrahmanmahmoud237.nourman.lyrics.TextFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
    @Test fun keysIgnoreCaseAccentsAndArabicVariants() {
        assertEquals("beyonce", TextKey.of("  Beyoncé "))
        assertEquals("strasse", TextKey.of("Straße"))
        assertEquals("the wall", TextKey.of("\"The   Wall"))
        assertEquals(TextKey.of("احمد"), TextKey.of("أَحْمَد"))
        assertEquals(TextKey.of("مدرسه"), TextKey.of("مـدرسة"))
        assertEquals("???", TextKey.of("???"))
        assertEquals("", TextKey.of(""))
    }

    @Test fun readsACueSheet() {
        val cue = CueSheet.parse(
            """
            REM GENRE "Trip Hop"
            REM DATE 1998
            PERFORMER "Band"
            TITLE "Album"
            FILE "disc.flac" WAVE
              TRACK 01 AUDIO
                TITLE "One"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Two"
                PERFORMER "Guest"
                INDEX 00 03:58:00
                INDEX 01 04:00:37
            """.trimIndent(),
        )!!
        assertEquals(listOf("Album", "Band", "Trip Hop", "1998"), listOf(cue.album, cue.performer, cue.genre, cue.date))
        assertEquals(
            listOf(
                CueSheet.Track(1, "One", null, 0, 240_493),
                CueSheet.Track(2, "Two", "Guest", 240_493, null),
            ),
            cue.files.single().tracks,
        )
    }

    @Test fun cueSongBelongsToTheFileThatHoldsItsStart() {
        val cue = CueSheet.parse(
            """
            FILE "1.wav" WAVE
              TRACK 01 AUDIO
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                INDEX 00 03:00:00
            FILE "2.wav" WAVE
                INDEX 01 00:00:00
            """.trimIndent(),
        )!!
        assertEquals(listOf("1.wav" to listOf(1), "2.wav" to listOf(2)), cue.files.map { f -> f.name to f.tracks.map { it.number } })
        assertNull(cue.files[0].tracks[0].endMs)
    }

    @Test fun badCueSheetsAreIgnored() {
        assertNull(CueSheet.parse(""))
        assertNull(CueSheet.parse("TRACK 01 AUDIO\nINDEX 01 99"))
        assertNull(CueSheet.parse("FILE \"a.bin\" BINARY\nTRACK 01 MODE1/2352\nINDEX 01 00:00:00"))
    }

    @Test fun decodesOldAndNewCueFiles() {
        assertEquals("é نور", TextFile.decode("é نور".toByteArray()))
        assertEquals("TITLE é", TextFile.decode("TITLE ".toByteArray() + 0xE9.toByte()))
        assertEquals("نور", TextFile.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "نور".toByteArray(Charsets.UTF_16LE)))
    }

    @Test fun mergesTagSources() {
        val tags = FileTags.of(
            arrayOf("~codec", "", "~length", "0", "TITLE", "Song", "ARTIST", "A", "ARTIST", "B", "TRACKNUMBER", "3/12", "DATE", "2004-05-01"),
            arrayOf("~codec", "pcm_s16le", "~length", "1500", "title", "Other", "genre", "Rock; Pop", "album_artist", "Band"),
        )
        assertEquals("Song", tags.title)
        assertEquals(listOf("A", "B"), tags.artists)
        assertEquals(listOf("Rock", "Pop"), tags.genres)
        assertEquals("Band", tags.albumArtist)
        assertEquals(listOf<Any?>(3, 2004, "pcm", 1500L), listOf(tags.track, tags.year, tags.codec, tags.durationMs))
        assertTrue(tags.lossless)
    }
}
