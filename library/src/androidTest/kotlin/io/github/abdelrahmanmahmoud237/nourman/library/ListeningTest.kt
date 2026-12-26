// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.util.Log
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.withWriteTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Two albums by two artists, one song by both of them, and what somebody heard of it in March 2026. */
@RunWith(AndroidJUnit4::class)
class ListeningTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LibraryDatabase.inMemory(context)
    private val file = File.createTempFile("listening", ".preferences_pb", context.cacheDir).apply { delete() }
    private val listening = Listening(db, PreferenceDataStoreFactory.create { file })

    @Before fun fill() = runBlocking {
        fill(db)
    }

    private suspend fun fill(db: LibraryDatabase) {
        val scan = db.scan()
        scan.insert(ArtistRow(1, "Ada", "ada"))
        scan.insert(ArtistRow(2, "Bo", "bo"))
        scan.insert(AlbumRow(1, "Low Orbit", "low orbit", "low orbit|ada"))
        scan.insert(AlbumRow(2, "High Tide", "high tide", "high tide|bo"))
        scan.insert(GenreRow(1, "Ambient", "ambient"))
        for (i in 1L..4L) {
            scan.insert(FileRow(i, "test:$i.mp3", "file:///$i.mp3", "$i.mp3", "/a", 5, 9, "h$i", cue = null, problem = null, art = if (i == 1L) HAS_ART else NO_ART))
            scan.insert(
                TrackRow(
                    id = i, fileId = i, segment = 0, startMs = 0, endMs = null, title = "Song $i", titleKey = "song $i",
                    artist = if (i < 3) "Ada" else "Bo", artistKey = "", albumArtistId = if (i < 3) 1 else 2, albumId = if (i < 3) 1 else 2,
                    track = null, disc = null, year = 2000 + i.toInt(), durationMs = 200_000, codec = "mp3", lossless = false, sampleRate = 44100, channels = 2, bits = 0, bitrate = 192,
                    available = true, added = 1,
                ),
            )
            scan.insertArtists(listOfNotNull(TrackArtist(i, if (i < 3) 1 else 2), TrackArtist(i, 1).takeIf { i == 4L }))
        }
        scan.insertGenres(listOf(TrackGenre(1, 1), TrackGenre(3, 1)))
    }

    @After fun close() { db.close(); file.delete() }

    /** Hears a song when the clock on the wall shows [at], [zone] minutes ahead of UTC. */
    private suspend fun hear(song: Long, at: String, minutes: Int, counted: Boolean = true, zone: Int = 0) {
        val start = LocalDateTime.parse(at).toInstant(ZoneOffset.ofTotalSeconds(zone * 60)).toEpochMilli()
        listening.note(song, start, minutes * 60_000L, counted, zone)
        if (counted) db.browse().countPlay(song, start)
    }

    private fun day(text: String) = LocalDate.parse(text).toEpochDay()
    private val march = Span(LocalDate.of(2026, 3, 1).toEpochDay(), LocalDate.of(2026, 4, 1).toEpochDay())

    @Test fun addsUpWhatWasHeard() = runBlocking {
        hear(1, "2026-02-28T23:59", 5) // in February, although it ended in March
        hear(1, "2026-03-01T00:00", 3)
        hear(1, "2026-03-02T20:10", 3)
        hear(2, "2026-03-02T20:20", 4)
        hear(4, "2026-03-04T07:00", 10)
        hear(3, "2026-03-04T07:30", 1, counted = false)
        hear(3, "2026-04-01T00:00", 3)

        assertEquals(Totals(heardMs = 21 * 60_000, plays = 4, songs = 4, artists = 2, albums = 2, days = 3), listening.totals(march))
        assertEquals(listOf(HeardDay(day("2026-03-01"), 180_000, 1), HeardDay(day("2026-03-02"), 420_000, 2), HeardDay(day("2026-03-04"), 660_000, 1)), listening.days(march))
        // The first of March 2026 was a Sunday.
        assertEquals(setOf(HeardHour(6, 0, 180_000), HeardHour(0, 20, 420_000), HeardHour(2, 7, 660_000)), listening.hours(march).toSet())

        val songs = listening.songs(march, 3)
        assertEquals("by plays, then by time", listOf(1L, 4L, 2L), songs.map { it.song.id })
        assertEquals(listOf(2, 1, 1), songs.map { it.times })
        assertEquals(360_000L, songs[0].heardMs)
        assertEquals("1-9", songs[0].song.art)

        // The song by both counts for both.
        assertEquals(listOf("Ada" to 20, "Bo" to 11), listening.groups(GroupKind.ARTIST, march, 5).map { it.group.name to (it.heardMs / 60_000).toInt() })
        val albums = listening.groups(GroupKind.ALBUM, march, 5)
        assertEquals(listOf("High Tide" to "Bo", "Low Orbit" to "Ada"), albums.map { it.group.name to it.group.detail })
        assertEquals(2, albums[0].group.songs)
        assertEquals(listOf("Ambient" to 2), listening.groups(GroupKind.GENRE, march, 5).map { it.group.name to it.times })
        assertEquals(1, listening.groups(GroupKind.ALBUM, march, 1).size)

        assertEquals(day("2026-02-28"), listening.firstDay.first())
        assertEquals(Totals(0, 0, 0, 0, 0, 0), listening.totals(Span(0, 5)))
        assertTrue(listening.songs(Span(0, 5), 5).isEmpty())
    }

    /** Whoever flies to another continent still heard the song in the evening. */
    @Test fun keepsTheClockOnTheWall() = runBlocking {
        hear(1, "2026-03-10T23:30", 3, zone = 120)
        hear(1, "2026-03-11T00:30", 3, zone = -300)
        hear(1, "2026-03-01T00:30", 3, zone = 840)
        hear(1, "2026-03-31T23:30", 3, zone = -720)
        assertEquals(listOf("2026-03-01", "2026-03-10", "2026-03-11", "2026-03-31"), listening.days(march).map { LocalDate.ofEpochDay(it.day).toString() })
        assertEquals(setOf(0, 23), listening.hours(march).map { it.hour }.toSet())
    }

    /** The player tells about the same listen again and again, and the last word is not always the last to arrive. */
    @Test fun oneListenIsOneRow() = runBlocking {
        listening.note(1, 1000, 60_000, false, 0)
        listening.note(1, 1000, 120_000, true, 0)
        listening.note(1, 1000, 90_000, false, 0)
        assertEquals(listOf(HeardDay(0, 120_000, 1)), listening.days(Span(0, 1)))
        listening.note(99, 1000, 60_000, true, 0) // a song that is gone
        assertEquals(1, listening.totals(Span(0, 1)).songs)
        listening.setOn(false)
        listening.note(1, 500_000, 60_000, true, 0)
        assertEquals(1, listening.totals(Span(0, 1)).plays)
        listening.setOn(true)
        listening.clear()
        assertEquals(0, listening.totals(Span(0, 1)).plays)
        assertNull(listening.firstDay.first())
    }

    @Test fun knowsWhatIsNew() = runBlocking {
        db.browse().countPlay(2, 5) // played before there was a history
        hear(1, "2026-02-10T10:00", 3)
        hear(1, "2026-03-10T10:00", 3)
        hear(2, "2026-03-10T11:00", 3)
        hear(3, "2026-03-11T10:00", 3)
        assertEquals("only song 3, and Bo with it", 1 to 1, listening.discovered(march))
        assertEquals(
            "in the order of the first time", listOf(day("2026-03-10") to false, day("2026-03-10") to false, day("2026-03-11") to true),
            listening.dots(march).map { it.day to it.new },
        )
        val top = listening.songs(march, 1).single()
        assertEquals(top.heardMs, listening.daysOf(top.song.id, march).sumOf { it.heardMs })
        assertEquals(top.times, listening.dots(march).single { it.song == top.song.id }.times)
        assertEquals(1 to 0, listening.discovered(Span(day("2026-02-01"), day("2026-03-01"))))
    }

    @Test fun weighsTheMood() = runBlocking {
        assertNull(listening.mood(march))
        db.vibes().insertHeard(listOf(AnalysisRow(1, "h1", 1, 120, 80, -8, 50, 5), AnalysisRow(3, "h3", 1, null, 20, -20, 30, 5)))
        hear(1, "2026-03-10T10:00", 3)
        hear(3, "2026-03-10T11:00", 1)
        hear(2, "2026-03-10T12:00", 9)
        assertEquals(Mood(energy = 65, tempo = 120, heardMs = 240_000), listening.mood(march))
        assertEquals(50, listening.usualEnergy())
    }

    @Test fun remembersWhereMusicCameFrom() = runBlocking {
        val lists = PlaylistStore(db)
        val smart = lists.create("Loud", PlaylistKind.SMART, null, Rules())
        for (scope in listOf(Scope.In(GroupKind.ALBUM, "1"), Scope.All, Scope.Smart(smart, Rules()), Scope.In(GroupKind.FOLDER, "/a:b"), Scope.In(GroupKind.ALBUM, "1"))) {
            listening.played(scope)
            Thread.sleep(5)
        }
        assertEquals(listOf(Scope.In(GroupKind.ALBUM, "1"), Scope.In(GroupKind.FOLDER, "/a:b"), Scope.Playlist(smart), Scope.All), listening.recents.first())
        assertNull(scopeOf("something new:5"))
    }

    /** The history survives a new phone, also for songs that are copied there later. */
    @Test fun travelsInABackup() = runBlocking {
        hear(1, "2026-03-10T10:00", 3, zone = 120)
        hear(1, "2026-03-11T10:00", 3)
        hear(3, "2026-03-11T11:00", 2, counted = false)
        val text = StringBuilder().also { Listening.write(listening.export(), it) }.toString()
        val read = Listening.read(text.lineSequence())
        assertEquals(listOf("test:1.mp3", "0", "h1"), read[0].place)
        assertArrayEquals(listening.export()[0].numbers, read[0].numbers)

        val other = LibraryDatabase.inMemory(context)
        val otherFile = File.createTempFile("listening", ".preferences_pb", context.cacheDir).apply { delete() }
        try {
            val there = Listening(other, PreferenceDataStoreFactory.create { otherFile })
            there.import(read)
            assertEquals("nothing is here yet", 0, there.totals(march).plays)
            assertEquals("but it is not lost", 2, there.export().size)
            fill(other)
            Listening.arrive(other)
            assertEquals(listening.totals(march), there.totals(march))
            assertEquals(2, other.browse().songList(Query.songs(listOf(1L)).toRoom()).single().plays)
            there.import(read)
            assertEquals("reading it twice changes nothing", listening.totals(march), there.totals(march))
        } finally { other.close(); otherFile.delete() }
    }

    @Test fun refusesDamagedHistories() {
        for (text in listOf("1 2 3 1", "[\"a\",\"0\",\"h\"]\n1 2 3", "[\"a\",\"0\",\"h\"]\n1 2 x 1", "[\"a\"\n1 2 3 1", "[\"a\",\"0\",\"h\"]\n1 2 3 7", "[\"a\",\"0\",\"h\"]\n-5 2 3 1"))
            assertThrows(text, IOException::class.java) { Listening.read(text.lineSequence()) }
        assertTrue(Listening.read("".lineSequence()).isEmpty())
    }

    /** What pages of artists, albums and playlists show above their songs. */
    @Test fun describesPages() = runBlocking {
        val browse = db.browse()
        val ada = Scope.In(GroupKind.ARTIST, "1")
        assertEquals(listOf("1-9"), browse.covers(Query.covers(Scope.All, 4).toRoom()).first())
        assertEquals("the newest album first", listOf("High Tide", "Low Orbit"),
            browse.groupsNow(Query.groups(GroupKind.ALBUM, listOf(Order(GroupSort.YEAR, true)), Filter(), 60, ada).toRoom()).first().map { it.name })
        assertEquals("only the songs of the artist count", listOf(1, 2),
            browse.groupsNow(Query.groups(GroupKind.ALBUM, listOf(Order(GroupSort.YEAR, true)), Filter(), 60, ada).toRoom()).first().map { it.songs })
        assertEquals(AlbumFacts(2002, 1), browse.albumFacts(1).first())
        assertEquals("one of the two is a guest", AlbumFacts(2004, 2), browse.albumFacts(2).first())
        assertEquals(setOf(1L, 2L), browse.artistsOf(4).toSet())
        suspend fun group(kind: GroupKind, key: String) = browse.groupList(Query.groups(kind, emptyList(), Filter(), key = key).toRoom()).map { it.key to it.songs }
        assertEquals(listOf("1" to 3), group(GroupKind.ARTIST, "1"))
        assertEquals(listOf("2" to 2), group(GroupKind.ALBUM, "2"))
        assertEquals(listOf("/a" to 4), group(GroupKind.FOLDER, "/a"))
        assertEquals("songs without a genre", listOf("" to 2), group(GroupKind.GENRE, ""))
        assertTrue(group(GroupKind.ALBUM, "77").isEmpty())
        val night = VibeStore(db).save(null, "Night", Rules())
        VibeStore(db).save(null, "Another", Rules())
        assertEquals(listOf("$night" to 0), group(GroupKind.VIBE, "$night"))
        assertEquals(0, browse.number(Query.heard(ada).toRoom()).first())
        browse.countPlay(1, 5)
        assertEquals(1, browse.number(Query.heard(ada).toRoom()).first())
        assertEquals(listOf(1L), browse.songList(Query.songs(Scope.RecentlyPlayed, listOf(Order(SongSort.LAST_PLAYED, true)), Filter()).toRoom()).map { it.id })
    }

    /** Somebody who hears 55 songs a day has 100,000 listens after five years. The page must open at once even then. */
    @Test fun staysQuickWithALongHistory() = runBlocking {
        val scan = db.scan()
        db.withWriteTransaction {
            for (i in 5L..5000L) {
                scan.insert(FileRow(i, "test:$i.mp3", "file:///$i.mp3", "$i.mp3", "/a", 5, 9, "h$i", cue = null, problem = null, art = NO_ART))
                usePrepared(
                    "INSERT INTO tracks (id, fileId, segment, startMs, title, titleKey, artistKey, albumId, durationMs, codec, lossless, sampleRate, channels, bits, bitrate, available, added, plays, favorite) " +
                        "VALUES ($i, $i, 0, 0, 'Song $i', 'song $i', '', ${1 + i % 2}, 200000, 'mp3', 0, 44100, 2, 0, 192, 1, 1, 0, 0)",
                ) { it.step() }
                usePrepared("INSERT INTO track_artists (trackId, artistId) VALUES ($i, ${1 + i % 2})") { it.step() }
            }
            usePrepared("INSERT INTO listens (startedAt, trackId, zone, heardMs, counted) VALUES (?, ?, 120, 200000, 1)") { row ->
                for (i in 0L until 100_000) { row.bindLong(1, START + i * 1_570_000); row.bindLong(2, 1 + i * 7919 % 5000); row.step(); row.reset() }
            }
        }
        val first = START / 86_400_000
        val year = Span(first + 900, first + 1265)
        val all = Span(first, first + 1830)
        suspend fun measure(name: String, block: suspend () -> Unit): Long {
            block()
            val before = System.nanoTime()
            block()
            return ((System.nanoTime() - before) / 1_000_000).also { Log.i("nourman-perf", "$name: $it ms") }
        }
        for ((name, span) in listOf("a year of five" to year, "five years" to all)) {
            val ms = measure("$name, totals") { listening.totals(span) } + measure("$name, days") { listening.days(span) } +
                measure("$name, hours") { listening.hours(span) } + measure("$name, new") { listening.discovered(span) } + measure("$name, songs") { listening.songs(span, 50) } +
                measure("$name, artists") { listening.groups(GroupKind.ARTIST, span, 12) } + measure("$name, albums") { listening.groups(GroupKind.ALBUM, span, 12) } +
                measure("$name, genres") { listening.groups(GroupKind.GENRE, span, 6) } + measure("$name, mood") { listening.mood(span) } + measure("$name, dots") { listening.dots(span) }
            Log.i("nourman-perf", "$name, together: $ms ms")
            assertTrue("$name took $ms ms", ms < 6000)
        }
    }

    private companion object { const val START = 1_600_000_000_000 }
}
