// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.util.Log
import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowseTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LibraryDatabase.inMemory(context)
    private val dao = db.scan()

    @After fun close() = db.close()

    private suspend fun add(
        title: String, artists: List<Long> = emptyList(), album: Long? = null, genre: Long? = null, year: Int? = null, track: Int? = null,
        lossless: Boolean = false, folder: String = "Music", n: Long = 0,
    ): Long {
        val file = dao.insert(FileRow(0, "t:$folder/$title#$n", "file:///$title", "$title.mp3", folder, 1, 1, "", null, null))
        val id = dao.insert(
            TrackRow(
                fileId = file, segment = 0, startMs = 0, endMs = null, title = title, titleKey = TextKey.of(title), artist = null,
                artistKey = artists.firstOrNull()?.toString().orEmpty(), albumId = album, albumArtistId = artists.firstOrNull(),
                track = track, disc = null, year = year, durationMs = 1000, codec = "mp3", lossless = lossless, sampleRate = 44100,
                channels = 2, bits = 0, bitrate = 128, available = true, added = n,
            ),
        )
        dao.insertArtists(artists.map { TrackArtist(id, it) })
        dao.insertGenres(listOfNotNull(genre).map { TrackGenre(id, it) })
        return id
    }

    private suspend fun artist(name: String) = dao.insert(ArtistRow(name = name, key = TextKey.of(name)))
    private suspend fun album(name: String) = dao.insert(AlbumRow(name = name, nameKey = TextKey.of(name), key = TextKey.of(name)))
    private suspend fun titles(scope: Scope, vararg orders: Order<SongSort>, filter: Filter = Filter()) =
        db.browse().songList(Query.songs(scope, orders.toList(), filter).toRoom()).map { it.title }
    private suspend fun groups(kind: GroupKind, vararg orders: Order<GroupSort>, filter: Filter = Filter()): List<Group> =
        (db.browse().groups(Query.groups(kind, orders.toList(), filter).toRoom())
            .load(PagingSource.LoadParams.Refresh(null, 100, false)) as PagingSource.LoadResult.Page).data

    @Test fun listsGroupsAndTheirSongs() = runBlocking {
        val nour = artist("نور")
        val zed = artist("Zed")
        val moon = album("Moon")
        val rock = dao.insert(GenreRow(name = "Rock", key = "rock"))
        add("One", listOf(nour, zed), moon, rock, 2001, 2)
        add("Two", listOf(nour), moon, rock, 2001, 1, lossless = true)
        add("Loose", folder = "Music/Other")

        val name = Order(GroupSort.NAME)
        assertEquals(listOf("Zed" to 1, "نور" to 2, null to 1), groups(GroupKind.ARTIST, name).map { it.name to it.songs })
        assertEquals(listOf("Moon" to "نور", null to null), groups(GroupKind.ALBUM, name).map { it.name to it.detail })
        assertEquals(listOf("Rock" to 2, null to 1), groups(GroupKind.GENRE, name).map { it.name to it.songs })
        assertEquals(listOf("Music" to 2, "Music/Other" to 1), groups(GroupKind.FOLDER, name).map { it.name to it.songs })
        assertEquals(listOf("2001" to 2, null to 1), groups(GroupKind.YEAR, name).map { it.name to it.songs })
        for (kind in GroupKind.entries) for (group in groups(kind, name))
            assertEquals("$kind ${group.name}", group.songs, titles(Scope.In(kind, group.key)).size)
        assertEquals(listOf("Two", "One"), titles(Scope.In(GroupKind.ALBUM, "$moon"), Order(SongSort.TRACK_NUMBER)))
        assertEquals(1, groups(GroupKind.ALBUM, name, filter = Filter(losslessOnly = true)).size)
    }

    @Test fun sortsByManyLevelsWithGapsLast() = runBlocking {
        add("b", year = 2000)
        add("a", year = 2000)
        add("c", year = 1990)
        add("d")
        val year = Order(SongSort.YEAR)
        assertEquals(listOf("c", "a", "b", "d"), titles(Scope.All, year, Order(SongSort.TITLE)))
        assertEquals(listOf("c", "b", "a", "d"), titles(Scope.All, year, Order(SongSort.TITLE, true)))
        assertEquals(listOf("a", "b", "c", "d"), titles(Scope.All, year.copy(descending = true), Order(SongSort.TITLE)))
        for (by in SongSort.entries) assertEquals(4, titles(Scope.All, Order(by)).size)
        for (kind in GroupKind.entries) for (by in GroupSort.entries) assertTrue(groups(kind, Order(by, true)).isNotEmpty())
    }

    @Test fun filtersWithoutSpecialCharacters() = runBlocking {
        add("100% Beyoncé")
        add("أحمد")
        add("Plain_text")
        fun find(text: String) = runBlocking { titles(Scope.All, filter = Filter(text)) }
        assertEquals(listOf("100% Beyoncé"), find("beyonce"))
        assertEquals(listOf("100% Beyoncé"), find("0%"))
        assertEquals(listOf("Plain_text"), find("n_t"))
        assertEquals(listOf("أحمد"), find("احمد"))
        assertEquals(emptyList<String>(), find("'; DROP TABLE tracks"))
    }

    /** Emulator times only catch regressions. */
    @Test fun staysFastWithTenThousandSongs() = runBlocking {
        val artists = List(500) { artist("Artist $it") }
        val albums = List(1000) { album("Album $it") }
        dao.batch { repeat(10_000) { add("Song ${it * 7919 % 10_000}", listOf(artists[it % 500]), albums[it % 1000], n = it.toLong()) } }
        suspend fun page(name: String, query: Query) {
            val times = List(5) {
                val start = System.nanoTime()
                val source = if (query.sql.contains("GROUP BY")) db.browse().groups(query.toRoom()) else db.browse().songs(query.toRoom())
                val page = source.load(PagingSource.LoadParams.Refresh(null, 60, true)) as PagingSource.LoadResult.Page<*, *>
                assertEquals(60, page.data.size)
                (System.nanoTime() - start) / 1e6
            }.sorted()
            Log.i("TIMING", "$name: median ${"%.0f".format(times[2])} ms, worst ${"%.0f".format(times[4])} ms")
            assertTrue("$name took ${times[2]} ms", times[2] < 150)
        }
        page("songs by title", Query.songs(Scope.All, listOf(Order(SongSort.TITLE)), Filter()))
        page("songs by album and track", Query.songs(Scope.All, listOf(Order(SongSort.ALBUM), Order(SongSort.TRACK_NUMBER)), Filter()))
        page("songs filtered", Query.songs(Scope.All, listOf(Order(SongSort.TITLE)), Filter("song 1")))
        page("albums", Query.groups(GroupKind.ALBUM, listOf(Order(GroupSort.NAME)), Filter()))
        page("artists", Query.groups(GroupKind.ARTIST, listOf(Order(GroupSort.SONGS, true)), Filter()))
    }
}
