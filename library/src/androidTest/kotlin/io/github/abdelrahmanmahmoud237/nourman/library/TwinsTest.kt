// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.room3.withWriteTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Recognizes the songs of another phone. */
@RunWith(AndroidJUnit4::class)
class TwinsTest {
    private val db = LibraryDatabase.inMemory(InstrumentationRegistry.getInstrumentation().targetContext)
    private val twins = Twins(db)

    @After fun close() = db.close()

    private suspend fun file(id: Long, hash: String = "h$id", size: Long = 5, cue: String? = null) =
        db.scan().insert(FileRow(id, "test:$id", "file:///$id", "$id.mp3", "/a", size, 9, hash, cue, problem = null))

    private suspend fun song(id: Long, title: String, artist: String? = "Artist", album: Long? = 1, ms: Long = 200_000, file: Long = id, segment: Int = 0, startMs: Long = 0, here: Boolean = true) =
        db.scan().insert(
            TrackRow(
                id, file, segment, startMs, null, title, TextKey.of(title), artist, artist?.let(TextKey::of).orEmpty(), album, null, null, null, null, ms,
                "mp3", false, 44100, 2, 0, 192, available = here, added = 1,
            ),
        )

    private suspend fun albums(vararg names: String) = names.forEachIndexed { i, name -> db.scan().insert(AlbumRow(i + 1L, name, TextKey.of(name), "$i")) }
    private fun there(title: String, artist: String? = "Artist", album: String? = "One", ms: Long = 200_000, hash: String = "x", size: Long = 5, startMs: Long = 0) =
        Traits(hash, size, startMs, title, artist, album, ms)

    @Test fun theSameFileIsTheSameSong() = runBlocking {
        albums("One")
        file(1); song(1, "Here it was given another name")
        assertEquals(listOf(1L), twins.find(listOf(there("Song", hash = "h1"))))
        assertEquals("another size is another file", listOf<Long?>(null), twins.find(listOf(there("Song", hash = "h1", size = 6))))
        assertEquals(listOf(true, false, false), twins.has(listOf("h1" to 5L, "h1" to 6L, "h2" to 5L)))
    }

    @Test fun anotherFileNeedsTheSameNamesAndLength() = runBlocking {
        albums("One", "Two")
        file(1); song(1, "Jóga", "Björk", ms = 305_000)
        file(2); song(2, "Jóga", "Björk", album = 2, ms = 303_400)
        assertEquals("the closest in length, whatever the album", listOf(2L), twins.find(listOf(there("joga", "BJORK", ms = 303_000))))
        assertNull("a live version", twins.find(listOf(there("joga", "BJORK", ms = 330_000))).single())
        assertNull("somebody else sings it", twins.find(listOf(there("Joga", "Artist", ms = 303_000))).single())
    }

    @Test fun songsOfNobodyNeedMore() = runBlocking {
        albums("Trip", "Party")
        file(1); song(1, "Track 1", artist = null, album = 1)
        file(2); song(2, "Track 1", artist = null, album = 2)
        file(3); song(3, "Track 2", artist = null, album = null)
        assertEquals(listOf(2L), twins.find(listOf(there("Track 1", null, "party", ms = 200_300))))
        assertEquals(listOf<Long?>(null, null, null), twins.find(listOf(there("Track 1", null, "Work"), there("Track 1", null, null), there("Track 2", null, null))))
        assertNull("a song without any name", twins.find(listOf(there("", null, null))).single())
    }

    @Test fun songsInOneLongFileAreToldApart() = runBlocking {
        albums("One")
        file(1, cue = "test:1.cue")
        song(1, "First", file = 1, segment = 1)
        song(2, "Second", file = 1, segment = 2, startMs = 200_000)
        assertEquals(listOf(2L, 1L), twins.find(listOf(there("?", hash = "h1", startMs = 200_000), there("?", hash = "h1"))))
        val files = twins.files(listOf(2, 7, 1))
        assertEquals(listOf(200_000L, null, 0L), files.map { it?.startMs })
        assertTrue(files.filterNotNull().all { it.shared && it.hash == "h1" && it.album == "One" && it.name == "1.mp3" })
        assertEquals(listOf(2L), twins.find(listOf(files[0]!!.traits)))
    }

    @Test fun whatIsGoneIsNotHere() = runBlocking {
        albums("One")
        file(1); song(1, "Song", here = false)
        assertEquals(listOf<Long?>(null, null), twins.find(listOf(there("Song"), there("Song", hash = "h1"))))
        assertEquals(listOf(false), twins.has(listOf("h1" to 5L)))
        assertEquals(listOf(null), twins.files(listOf(1)))
    }

    @Test fun manySongsAtOnce() = runBlocking {
        albums("One")
        db.withWriteTransaction { for (i in 1L..2500) { file(i); song(i, "Song $i") } }
        val all = (1L..2500).toList()
        val files = twins.files(all)
        assertEquals(all, files.map { it!!.id })
        assertEquals(all, twins.find(files.map { it!!.traits }))
        assertEquals("by their names", all, twins.find(files.map { it!!.traits.copy(hash = "", size = 0) }))
        assertTrue(twins.has(files.map { it!!.hash to it.size }).all { it })
    }
}
