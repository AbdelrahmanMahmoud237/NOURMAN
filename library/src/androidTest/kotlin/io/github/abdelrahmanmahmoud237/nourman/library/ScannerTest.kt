// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScannerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LibraryDatabase.inMemory(context)
    private val folder = TestFolder(File(context.cacheDir, "music"))
    private val scanner = Scanner(db, folder)

    @After fun close() = db.close()

    private suspend fun songs() = db.browse().songList(Query.songs(Scope.All, listOf(Order(SongSort.FILE_NAME)), Filter()).toRoom())

    @Test fun opensOnlyWhatChanged() = runBlocking {
        folder.add("mp3.mp3")
        folder.add("flac.flac")
        assertEquals(ScanResult(added = 2), scanner.scan())
        val opened = folder.opened
        assertEquals(ScanResult(), scanner.scan())
        assertEquals("unchanged files were opened again", opened, folder.opened)

        val before = songs()
        folder.add("opus.opus", "mp3.mp3", modified = 1_700_000_100)
        assertEquals(ScanResult(changed = 1), scanner.scan())
        assertEquals(before.map { it.id }, songs().map { it.id })
        assertEquals("opus", songs().last().codec)
    }

    @Test fun movedAndReturningFilesKeepTheirIdentity() = runBlocking {
        folder.add("mp3.mp3", "a/song.mp3")
        folder.add("flac.flac", "a/other.flac")
        scanner.scan()
        val id = songs().first { it.codec == "mp3" }.id
        db.browse().countPlay(id, 1)

        folder.move("a/song.mp3", "b/renamed.mp3")
        assertEquals(ScanResult(moved = 1), scanner.scan())
        assertEquals(id, songs().first { it.codec == "mp3" }.id)
        assertEquals("the play count moved along", listOf(id), db.browse().ids(Query.songIds(Scope.MostPlayed, emptyList(), Filter()).toRoom()))

        folder.delete("b/renamed.mp3")
        assertEquals(ScanResult(removed = 1), scanner.scan())
        assertEquals(1, songs().size)
        folder.add("mp3.mp3", "c/back.mp3")
        assertEquals(ScanResult(moved = 1), scanner.scan().copy(removed = 0))
        assertEquals(id, songs().first { it.codec == "mp3" }.id)
    }

    @Test fun doesNotGuessBetweenIdenticalFiles() = runBlocking {
        folder.add("mp3.mp3", "a/one.mp3")
        folder.add("mp3.mp3", "a/two.mp3")
        scanner.scan()
        val (one, two) = songs().map { it.id }
        folder.move("a/one.mp3", "b/one.mp3")
        folder.move("a/two.mp3", "b/unknown.mp3")
        scanner.scan()
        val after = songs()
        assertEquals("the name decides", one, after.first { it.uri.endsWith("one.mp3") }.id)
        // Only one candidate is left for the other, unless it was read first. Both answers are safe, a swap is not.
        assertNotEquals(one, after.first { it.uri.endsWith("unknown.mp3") }.id)
        assertEquals(2, after.size)
        assertTrue(two > 0)
    }

    @Test fun splitsAnAlbumByItsCueSheet() = runBlocking {
        folder.add("cue_album.wav")
        scanner.scan()
        assertEquals(1, songs().size)
        folder.add("cue_album.cue")
        scanner.scan()
        val songs = db.browse().songList(Query.songs(Scope.All, listOf(Order(SongSort.TRACK_NUMBER)), Filter()).toRoom())
        assertEquals(listOf("High", "Low"), songs.map { it.title })
        assertEquals(listOf("فرقة القمر", "Someone Else"), songs.map { it.artist })
        assertEquals(listOf("Two Tones", "Two Tones"), songs.map { it.album })
        assertEquals(listOf(0L to 2000L, 2000L to null), songs.map { it.startMs to it.endMs })
        assertEquals(listOf(2000L, 2000L), songs.map { it.durationMs })
        folder.delete("cue_album.cue")
        scanner.scan()
        assertEquals(1, songs().size)
    }

    @Test fun explainsFilesThatCannotBePlayed() = runBlocking {
        folder.add("drm.m4p")
        folder.add("corrupt.mp3")
        folder.add("empty.flac")
        folder.write("notes.mp3", "This is not music".toByteArray())
        folder.add("wav_16.wav")
        scanner.scan()
        assertEquals(listOf("wav_16"), songs().map { it.title })
        assertEquals(
            mapOf(
                "drm.m4p" to Problem.DRM, "corrupt.mp3" to Problem.UNREADABLE, "empty.flac" to Problem.UNREADABLE,
                "notes.mp3" to Problem.UNREADABLE,
            ),
            db.browse().broken().first().associate { it.name to it.problem },
        )
        // A repaired file joins the library.
        folder.add("mp3.mp3", "corrupt.mp3", modified = 1_700_000_100)
        scanner.scan()
        assertEquals(2, songs().size)
        assertEquals(3, db.browse().broken().first().size)
    }

    @Test fun continuesAfterBeingCancelled() = runBlocking {
        val bytes = asset("wav_16.wav").copyOf(20_000)
        repeat(250) { bytes[10_000] = it.toByte(); folder.write("%03d.wav".format(it), bytes) }
        try {
            scanner.scan { done, _ -> if (done >= 100) throw CancellationException("test") }
            fail("the scan was not cancelled")
        } catch (_: CancellationException) { }
        val kept = songs().size
        assertTrue("$kept songs kept", kept in 100..249)
        assertEquals(250 - kept, scanner.scan().added)
        assertEquals(250, songs().size)
    }
}
