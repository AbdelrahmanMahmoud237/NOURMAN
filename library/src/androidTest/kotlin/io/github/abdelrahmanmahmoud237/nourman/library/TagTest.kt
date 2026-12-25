// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Every format must be listed with the right length, and with its tags if it has any. */
@RunWith(Parameterized::class)
class TagTest(private val name: String, private val seconds: Double, private val tagged: Boolean) {
    @Test fun readsLengthAndTags() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = LibraryDatabase.inMemory(context)
        try {
            val folder = TestFolder(File(context.cacheDir, "tags")).apply { add(name) }
            Scanner(db, folder).scan()
            assertEquals("problem", null, db.scan().files().single().problem)
            val track = db.scan().tracks(db.scan().files().single().id).single()
            assertEquals("length", seconds, track.durationMs / 1000.0, 0.15)
            assertTrue("codec is missing", track.codec.isNotEmpty())
            assertTrue("sample rate is missing", track.sampleRate > 0)
            if (!tagged) return@runBlocking
            assertEquals("Tëst نور", track.title)
            assertEquals("فرقة القمر", track.artist)
            // Core Audio files have no standard field for the rest.
            if (name.endsWith(".caf")) return@runBlocking
            val song = db.browse().songList(Query.songs(Scope.All, emptyList(), Filter()).toRoom()).single()
            assertEquals("Fixtures 試験", song.album)
            assertEquals(2024, track.year)
            assertEquals(3, track.track)
        } finally {
            db.close()
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun formats(): List<Array<Any>> = JSONArray(asset("manifest.json").decodeToString()).let { all ->
            List(all.length()) { i ->
                all.getJSONObject(i).run { arrayOf(getString("file"), getDouble("seconds"), getBoolean("tagged")) }
            }
        }
    }
}
