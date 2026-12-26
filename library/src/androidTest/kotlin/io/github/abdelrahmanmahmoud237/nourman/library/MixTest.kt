// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.util.Log
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.withWriteTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Lists that the app puts together, from libraries in which song number i has the energy i modulo 100. */
@RunWith(AndroidJUnit4::class)
class MixTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LibraryDatabase.inMemory(context)
    private val file = File.createTempFile("mixes", ".preferences_pb", context.cacheDir).apply { delete() }
    private val listening = Listening(db, PreferenceDataStoreFactory.create { file })
    private val mixes = Mixes(db, listening)
    private val today = LocalDate.of(2026, 12, 25).toEpochDay()

    @After fun close() { db.close(); file.delete() }

    private suspend fun fill(songs: Int, analyzed: Boolean = true, artists: Int = 40) = db.withWriteTransaction {
        val scan = db.scan()
        for (i in 1L..artists) scan.insert(ArtistRow(i, "Artist $i", "artist $i"))
        for (i in 1L..4L) scan.insert(GenreRow(i, "Genre $i", "genre $i"))
        for (i in 1L..(songs / 10).coerceAtLeast(1)) scan.insert(AlbumRow(i, "Album $i", "album $i", "album $i"))
        for (i in 1L..songs) {
            scan.insert(FileRow(i, "test:$i.mp3", "file:///$i.mp3", "$i.mp3", "/a", 5, 9, "h$i", cue = null, problem = null))
            usePrepared(
                "INSERT INTO tracks (id, fileId, segment, startMs, title, titleKey, artistKey, albumId, albumArtistId, year, durationMs, codec, lossless, sampleRate, channels, bits, bitrate, available, added, plays, favorite) " +
                    "VALUES ($i, $i, 0, 0, 'Song $i', 'song $i', '', ${1 + (i - 1) / 10}, ${1 + i % artists}, ${1960 + i % 60}, 200000, 'mp3', 0, 44100, 2, 0, 192, 1, $i, 0, 0)",
            ) { it.step() }
            usePrepared("INSERT INTO track_artists (trackId, artistId) VALUES ($i, ${1 + i % artists})") { it.step() }
            usePrepared("INSERT INTO track_genres (trackId, genreId) VALUES ($i, ${1 + i % 4})") { it.step() }
            if (analyzed) usePrepared("INSERT INTO analysis (trackId, hash, version, tempo, energy, loudness, brightness, dynamics) VALUES ($i, 'h$i', 1, ${80 + i % 60}, ${i % 100}, -14, 50, 8)") { it.step() }
        }
    }
    private suspend fun run(sql: String) = db.withWriteTransaction { usePrepared(sql) { it.step() } }

    @Test fun theMoonDecidesHowLivelyTheNightIs() = runBlocking {
        fill(600)
        val dark = mixes.tonight(0f, today)
        val bright = mixes.tonight(1f, today)
        val half = mixes.tonight(0.5f, today)
        for (night in listOf(dark, bright, half)) {
            assertTrue(night.byMoon)
            assertEquals(Mixes.SIZE, night.songs.distinct().size)
            assertTrue("no more than three songs by one artist", night.songs.groupBy { it.id % 40 }.values.all { it.size <= Mixes.BY_ONE })
            // Quiet at both ends, liveliest in the middle.
            val energy = night.songs.map { it.energy!! }
            assertEquals(energy.max(), energy.subList(14, 16).max())
            assertEquals(energy.min(), energy.first())
        }
        fun average(night: Tonight) = night.songs.map { it.energy!! }.average()
        assertTrue("${average(dark)}", average(dark) < 20)
        assertTrue("${average(half)}", average(half) in 40.0..60.0)
        assertTrue("${average(bright)}", average(bright) > 80)

        assertEquals("the same all day", dark, mixes.tonight(0f, today))
        assertTrue("others tomorrow", mixes.tonight(0f, today + 1).songs.map { it.id }.intersect(dark.songs.map { it.id }.toSet()).size < 20)
    }

    @Test fun aSmallLibraryHasQuietAndLivelyNightsToo() = runBlocking {
        fill(36)
        val dark = mixes.tonight(0f, today).songs.map { it.id }
        val bright = mixes.tonight(1f, today).songs.map { it.id }
        assertEquals(listOf(12, 12), listOf(dark.size, bright.size))
        assertEquals(emptySet<Long>(), dark.intersect(bright.toSet()))
        // Among a handful of songs none is quiet or lively.
        run("DELETE FROM analysis WHERE trackId > 14")
        assertFalse(mixes.tonight(0f, today).byMoon)
        assertEquals(30, mixes.tonight(0f, today).songs.size)
        // As long as most songs are unknown, the moon is not asked.
        assertFalse(mixes.tonight(null, today).byMoon)
    }

    @Test fun withoutAnalysisChanceDecides() = runBlocking {
        fill(60, analyzed = false)
        val night = mixes.tonight(0.7f, today)
        assertFalse(night.byMoon)
        assertEquals(Mixes.SIZE, night.songs.size)
        assertEquals(night, mixes.tonight(0.1f, today))
        // Missing files and whole evenings are left out.
        run("UPDATE tracks SET available = 0 WHERE id > 20")
        run("UPDATE tracks SET durationMs = 7200000 WHERE id > 10")
        assertEquals((1L..10L).toSet(), mixes.tonight(0.7f, today).songs.mapTo(HashSet()) { it.id })
        run("DELETE FROM tracks")
        assertEquals(Tonight(emptyList(), false), mixes.tonight(0.7f, today))
    }

    /** A collection of audio books, or of sounds, must not look like an empty one. */
    @Test fun withoutSongsOfUsualLengthTheOthersCount() = runBlocking {
        fill(200)
        run("UPDATE tracks SET durationMs = CASE WHEN id % 2 THEN 3000 ELSE 3600000 END")
        run("UPDATE tracks SET available = 0 WHERE id > 150")
        for (light in listOf(null, 0.7f)) {
            val night = mixes.tonight(light, today)
            assertEquals(light != null, night.byMoon)
            assertEquals(Mixes.SIZE, night.songs.distinct().size)
            assertTrue("$night", night.songs.all { it.id <= 150 })
        }
        // With a handful of songs the others stay out.
        run("UPDATE tracks SET durationMs = 200000 WHERE id < 6")
        assertEquals((1L..5L).toSet(), mixes.tonight(0.7f, today).songs.mapTo(HashSet()) { it.id })
    }

    @Test fun listsComeFromTheHistory() = runBlocking {
        fill(200)
        assertEquals("nothing was heard yet", listOf(MixKind.UNHEARD), mixes.of(today).map { it.kind })
        suspend fun hear(song: Long, daysAgo: Long, times: Int) = repeat(times) {
            val start = (today - daysAgo) * 86_400_000 + it * 600_000L
            listening.note(song, start, 200_000, true, 0)
            db.browse().countPlay(song, start)
        }
        for (song in 1L..8L) hear(song, 3, 4) // on repeat
        hear(9, 3, 1) // only once
        for (song in 21L..30L) hear(song, 90, 5) // forgotten
        for (song in 41L..46L) hear(song, 360, 2) // a year ago, and not often enough to be missed
        run("UPDATE tracks SET favorite = 1 WHERE id BETWEEN 21 AND 26 OR id = 1")

        val all = mixes.of(today).associateBy { it.kind }
        fun songs(kind: MixKind) = all.getValue(kind).songs.toSet()
        assertEquals((1L..8L).toSet(), songs(MixKind.ON_REPEAT))
        assertEquals((21L..30L).toSet(), songs(MixKind.REDISCOVER))
        assertEquals((41L..46L).toSet(), songs(MixKind.YEAR_AGO))
        assertEquals("not the one that was heard this week", (21L..26L).toSet(), songs(MixKind.FAVORITES))
        assertTrue(songs(MixKind.UNHEARD).none { it <= 9 || it in 21..30 || it in 41..46 })
        val genre = mixes.of(today).first { it.kind == MixKind.GENRE }
        assertEquals("one of the four genres", 1, genre.songs.map { it % 4 }.distinct().size)
        assertEquals("Genre ${1 + genre.songs[0] % 4}", genre.name)
    }

    @Test fun aMixIsAListLikeOthers() = runBlocking {
        fill(30)
        val browse = db.browse()
        val scope = Scope.Mix(listOf(7, 3, 21, 5))
        val order = listOf(Order(SongSort.POSITION))
        run("UPDATE tracks SET available = 0 WHERE id = 3")
        assertEquals("in its own order, without what is missing", listOf(7L, 21L, 5L), browse.songList(Query.songs(scope, order, Filter()).toRoom()).map { it.id })
        assertEquals(listOf(21L), browse.songList(Query.songs(scope, order, Filter("song 21")).toRoom()).map { it.id })
        assertEquals(3, browse.number(Query.heard(scope).toRoom()).first().let { heard -> browse.ids(Query.songIds(scope, order, Filter()).toRoom()).size - heard })
        assertTrue(browse.songList(Query.songs(Scope.Mix(emptyList()), order, Filter()).toRoom()).isEmpty())
        assertNull(scope.save())
        listening.played(scope)
        assertTrue(listening.recents.first().isEmpty())
    }

    @Test fun similarSongsBeginWithTheSongItself() = runBlocking {
        fill(400)
        suspend fun song(id: Long) = db.browse().songList(Query.songs(listOf(id)).toRoom()).single()
        val mix = mixes.similar(song(50), 1)!!
        assertEquals("Song 50", mix.name)
        assertEquals(50L, mix.songs[0])
        assertEquals(41, mix.songs.toSet().size)
        val energy = mix.songs.drop(1).take(15).map { it % 100 }
        assertTrue("$energy", energy.average() in 35.0..65.0)
        // Nothing is known: no estimate, no genre and no artist that another song has.
        run("DELETE FROM analysis")
        run("DELETE FROM track_genres")
        assertEquals("the same artist is left", 50L, mixes.similar(song(50), 1)!!.songs[0])
        run("DELETE FROM track_artists")
        assertNull(mixes.similar(song(50), 1))
    }

    @Test fun goesOnWithSongsThatWereNotHeard() = runBlocking {
        fill(60)
        suspend fun after(heard: List<Long>) = mixes.following(heard, 1).map { it.id }
        val first = after(listOf(3L, 4, 50))
        assertEquals(10, first.toSet().size)
        assertTrue("$first", first.none { it in listOf(3L, 4, 50) })
        // Eight are left. The two that were heard the longest ago fill up.
        val heard = (9L..60).toList()
        val rest = after(heard)
        assertEquals((1L..8).toSet(), rest.take(8).toSet())
        assertEquals(listOf(9L, 10), rest.drop(8))
        assertEquals("all heard, the last one twice", listOf(2L, 3), after((1L..60) + 1L).take(2))
        assertTrue(after(emptyList()).isEmpty() && after(listOf(999)).isEmpty())
    }

    @Test fun newAlbumsComeFirst() = runBlocking {
        fill(100)
        run("UPDATE tracks SET added = 5000 WHERE id = 1")
        run("UPDATE tracks SET available = 0 WHERE albumId = 10")
        assertEquals(listOf(1L, 9L, 8L), db.browse().newAlbums(3).first())
    }

    @Test fun staysQuickWithALargeLibrary() = runBlocking {
        fill(10_000, artists = 900)
        db.withWriteTransaction {
            usePrepared("INSERT INTO listens (startedAt, trackId, zone, heardMs, counted) VALUES (?, ?, 0, 200000, 1)") { row ->
                for (i in 0L until 20_000) { row.bindLong(1, (today - 600) * 86_400_000 + i * 2_590_000); row.bindLong(2, 1 + i * 7919 % 10_000); row.step(); row.reset() }
            }
            usePrepared("UPDATE tracks SET plays = 2 + id % 3, lastPlayed = ${(today - 100) * 86_400_000}, favorite = id % 9 = 0") { it.step() }
        }
        suspend fun measure(name: String, block: suspend () -> Unit): Long {
            block()
            val before = System.nanoTime()
            block()
            return ((System.nanoTime() - before) / 1_000_000).also { Log.i("nourman-perf", "$name: $it ms") }
        }
        val song = db.browse().songList(Query.songs(listOf(77)).toRoom()).single()
        val ms = measure("tonight") { mixes.tonight(0.6f, today) } + measure("mixes") { mixes.of(today) } + measure("similar") { mixes.similar(song, 1) } + measure("new albums") { db.browse().newAlbums(12).first() }
        assertTrue("$ms ms", ms < 4000)
    }
}
