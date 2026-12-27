// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.util.Log
import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Test as Check
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistTest {
    private val db = LibraryDatabase.inMemory(InstrumentationRegistry.getInstrumentation().targetContext)
    private val dao = db.scan()
    private val lists = PlaylistStore(db)
    private val day = 86_400_000L

    @After fun close() = db.close()

    private suspend fun add(
        title: String, artist: String = "", year: Int? = null, minutes: Int = 3, plays: Int = 0, lastPlayedDaysAgo: Int? = null,
        favorite: Boolean = false, addedDaysAgo: Int = 1000, genre: Long? = null, folder: String = "Music", lossless: Boolean = false,
    ): Long {
        val now = System.currentTimeMillis()
        val file = dao.insert(FileRow(0, "primary:$folder/$title.mp3", "file:///$title", "$title.mp3", folder, 1, 1, "", null, null))
        val id = dao.insert(
            TrackRow(
                0, file, 0, 0, null, title, TextKey.of(title), artist.ifEmpty { null }, TextKey.of(artist), null, null, null, null, year,
                minutes * 60_000L, if (lossless) "flac" else "mp3", lossless, 44100, 2, 0, 128, true, now - addedDaysAgo * day, plays,
                lastPlayedDaysAgo?.let { now - it * day }, favorite,
            ),
        )
        if (genre != null) dao.insertGenres(listOf(TrackGenre(id, genre)))
        return id
    }

    private suspend fun entries(playlist: Long) =
        db.browse().songList(Query.songs(Scope.Playlist(playlist), PlaylistStore.order(Scope.Playlist(playlist)), Filter()).toRoom())
    private suspend fun titles(playlist: Long) = entries(playlist).joinToString("") { it.title }
    private suspend fun found(rules: Rules) =
        db.browse().songList(Query.songs(Scope.Smart(1, rules), PlaylistStore.order(Scope.Smart(1, rules)), Filter()).toRoom()).map { it.title }

    @Test fun songsStayInTheOrderTheyArePutIn() = runBlocking {
        val songs = "abcde".map { add("$it") }
        val list = lists.create("Mine", PlaylistKind.SONGS, null)
        lists.add(list, songs)
        lists.add(list, listOf(songs[0])) // the same song twice
        assertEquals("abcdea", titles(list))
        val keys = entries(list).map { it.key }
        assertEquals("rows can be told apart", 6, keys.toSet().size)

        lists.moveEntry(keys[4], keys[0])
        assertEquals("aebcda", titles(list))
        lists.moveEntry(keys[5], null)
        assertEquals("aaebcd", titles(list))
        lists.moveEntry(keys[5], keys[3])
        assertEquals("aebcda", titles(list))
        // Always between the same two, until there is no room left between their numbers.
        repeat(40) { lists.moveEntry(entries(list)[2].entry, entries(list)[0].entry) }
        assertEquals("aebcda", titles(list))

        val removed = lists.remove(listOf(keys[0], keys[2]))
        assertEquals("ebda", titles(list))
        lists.putBack(removed)
        assertEquals("aebcda", titles(list))
    }

    /** Whoever looks while a list is made finds it with all of its songs, or not at all. */
    @Test fun aNewListIsNeverSeenEmpty() = runBlocking {
        val songs = "abc".map { add("$it") }
        repeat(5) { round ->
            val isWatched = CompletableDeferred<Unit>()
            val seen = async(Dispatchers.Default) { lists.all.onEach { isWatched.complete(Unit) }.first { all -> all.size > round } }
            isWatched.await()
            lists.create("Mix $round", PlaylistKind.SONGS, null, songs = List(600) { songs[it % 3] })
            assertEquals(600, seen.await().single { it.name == "Mix $round" }.songs)
        }
    }

    @Test fun missingFilesKeepTheirPlace() = runBlocking {
        val songs = "abc".map { add("$it") }
        val list = lists.create("Mine", PlaylistKind.SONGS, null)
        lists.add(list, songs + 999) // a song that is gone for good
        val file = dao.files()[1]
        dao.update(file.copy(missing = true)); dao.updateAvailable(listOf(file.id))
        assertEquals("ac", titles(list))
        assertEquals(2, lists.all.first().single().songs)
        dao.update(file); dao.updateAvailable(listOf(file.id))
        assertEquals("abc", titles(list))
        dao.deleteTracks(listOf(songs[0]))
        assertEquals("bc", titles(list))
    }

    @Test fun foldersHoldFoldersPlaylistsAndSongs() = runBlocking {
        val (a, b, c) = "abc".map { add("$it") }
        val outer = lists.create("Zoo", PlaylistKind.FOLDER, null)
        val inner = lists.create("Inner", PlaylistKind.FOLDER, outer)
        val list = lists.create("List", PlaylistKind.SONGS, inner)
        lists.create("Smart", PlaylistKind.SMART, inner, Rules(rules = listOf(Rule(Field.TITLE, Check.IS, "B"))))
        lists.create("Alone", PlaylistKind.SONGS, null)
        lists.add(outer, listOf(a))
        lists.add(list, listOf(c))
        assertEquals("folders first", listOf("Inner", "Zoo", "Alone", "List", "Smart"), lists.all.first().map { it.name })
        assertEquals("from the inside out", listOf("c", "b", "a"), lists.songs(outer).map { it.title })

        lists.move(outer, inner)
        lists.move(outer, outer)
        lists.move(inner, list)
        assertEquals("a folder cannot be inside itself, nor in a playlist", null, lists.all.first().single { it.id == outer }.parentId)
        assertEquals(outer, lists.all.first().single { it.id == inner }.parentId)
        lists.move(list, null)
        lists.rename(list, "Free")
        lists.delete(outer)
        assertEquals(listOf("Alone", "Free"), lists.all.first().map { it.name })
        assertEquals("songs stay", 3, db.browse().songCount().first())
        assertTrue(b > 0)
    }

    @Test fun smartPlaylistsFollowTheirRules() = runBlocking {
        val rock = dao.insert(GenreRow(name = "Rock", key = "rock"))
        val jazz = dao.insert(GenreRow(name = "Free Jazz", key = "free jazz"))
        add("Old", "أحمد", 1980, 2, plays = 9, lastPlayedDaysAgo = 400, genre = rock, folder = "Music/A_1")
        add("Loved", "Beyoncé", 2010, 4, plays = 30, lastPlayedDaysAgo = 2, favorite = true, genre = jazz, folder = "Music/AB1", lossless = true)
        add("New", "Zed", null, 40, addedDaysAgo = 1)
        suspend fun one(field: Field, test: Check, value: String = "") = found(Rules(rules = listOf(Rule(field, test, value)), sort = SongSort.TITLE, descending = false))

        assertEquals(listOf("Loved", "New"), one(Field.TITLE, Check.CONTAINS, "E"))
        assertEquals(listOf("Loved"), one(Field.ARTIST, Check.IS, "beyonce"))
        assertEquals(listOf("Old"), one(Field.ARTIST, Check.BEGINS, "احم"))
        assertEquals(listOf("Loved", "New"), one(Field.ARTIST, Check.LACKS, "احمد"))
        assertEquals(listOf("Loved"), one(Field.GENRE, Check.CONTAINS, "jazz"))
        assertEquals("songs without a genre lack it too", listOf("New", "Old"), one(Field.GENRE, Check.LACKS, "jazz"))
        assertEquals(listOf("Old"), one(Field.FOLDER, Check.IS, "Music/A_1"))
        assertEquals(listOf("Loved"), one(Field.FORMAT, Check.IS, "FLAC"))
        assertEquals(listOf("Loved"), one(Field.YEAR, Check.AT_LEAST, "2000"))
        assertEquals(listOf("Old"), one(Field.YEAR, Check.EQUALS, "1980"))
        assertEquals(listOf("Old"), one(Field.MINUTES, Check.AT_MOST, "2,5"))
        assertEquals(listOf("New"), one(Field.PLAYS, Check.AT_MOST, "0"))
        assertEquals(listOf("Loved"), one(Field.LAST_PLAYED, Check.WITHIN, "7"))
        assertEquals("never counts as long ago", listOf("New", "Old"), one(Field.LAST_PLAYED, Check.NOT_WITHIN, "30"))
        assertEquals(listOf("New"), one(Field.ADDED, Check.WITHIN, "7"))
        assertEquals(listOf("Loved"), one(Field.FAVORITE, Check.YES))
        assertEquals(listOf("New", "Old"), one(Field.LOSSLESS, Check.NO))
        assertEquals("unfinished rules do not count", 3, one(Field.YEAR, Check.AT_LEAST, "x").size)
        // Every field with every test, on songs that lack most properties.
        for (field in Field.entries) for (test in field.kind.tests) one(field, test, "5")

        val either = listOf(Rule(Field.YEAR, Check.AT_MOST, "1990"), Rule(Field.ADDED, Check.WITHIN, "3"))
        assertEquals(setOf("Old", "New"), found(Rules(false, either)).toSet())
        assertEquals(emptyList<String>(), found(Rules(true, either)))
        assertEquals(listOf("Loved", "Old"), found(Rules(sort = SongSort.PLAYS, limit = 2)))
        val top = Scope.Smart(1, Rules(sort = SongSort.PLAYS, limit = 1))
        assertEquals("a filter does not let others move up", 0, db.browse().songList(Query.songs(top, PlaylistStore.order(top), Filter("old")).toRoom()).size)
    }

    @Test fun playlistFilesComeAndGo() = runBlocking {
        val songs = listOf(add("One", "Duo"), add("Two", "Duo"), add("Three", "Duo"))
        val list = lists.create("Mine", PlaylistKind.SONGS, null)
        lists.add(list, songs.reversed())
        val copy = lists.read(lists.write(list) + "#EXTINF:10,Nobody - Nothing\n/x/y.mp3\n", "Copy", null)
        assertEquals(3 to listOf("Nobody - Nothing"), copy.found to copy.missing)
        assertEquals(titles(list), titles(copy.id))
        assertEquals("nothing found, nothing made", 0, lists.read("a.mp3", "Empty", null).id.toInt())
        assertEquals(2, lists.all.first().size)
    }

    /** Emulator times only catch regressions. */
    @Test fun staysFastWithTenThousandSongs() = runBlocking {
        val ids = dao.batch { List(10_000) { add("Song ${it * 7919 % 10_000}", "Artist ${it % 500}", 1960 + it % 60, plays = it % 17, addedDaysAgo = it % 900) } }
        val list = lists.create("All", PlaylistKind.SONGS, null)
        suspend fun time(name: String, limit: Int, block: suspend () -> Unit) {
            val ms = List(3) { val start = System.nanoTime(); block(); (System.nanoTime() - start) / 1e6 }.sorted()[1]
            Log.i("nourman-perf", "$name: ${"%.0f".format(ms)} ms")
            assertTrue("$name took $ms ms", ms < limit)
        }
        val start = System.nanoTime()
        lists.add(list, ids)
        Log.i("nourman-perf", "adding 10000 songs to a playlist: ${(System.nanoTime() - start) / 1_000_000} ms")
        suspend fun page(scope: Scope) {
            val source = db.browse().songs(Query.songs(scope, PlaylistStore.order(scope), Filter()).toRoom())
            assertEquals(60, (source.load(PagingSource.LoadParams.Refresh(null, 60, true)) as PagingSource.LoadResult.Page).data.size)
        }
        time("playlist page", 150) { page(Scope.Playlist(list)) }
        val rules = Rules(true, listOf(Rule(Field.TITLE, Check.CONTAINS, "1"), Rule(Field.YEAR, Check.AT_LEAST, "1980"), Rule(Field.GENRE, Check.LACKS, "x")), SongSort.PLAYS, true, 500)
        time("smart playlist page", 200) { page(Scope.Smart(1, rules)) }
        time("all playlists", 150) { lists.all.first() }
        val keys = entries(list).map { it.entry }
        time("moving an entry", 150) { lists.moveEntry(keys[5000], keys[10]) }
    }
}
