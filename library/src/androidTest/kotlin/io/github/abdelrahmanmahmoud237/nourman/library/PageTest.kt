// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LibraryDatabase.inMemory(context)
    private val folder = TestFolder(File(context.cacheDir, "pages"))
    private val scanner = Scanner(db, folder)
    private val pages = PageStore(db)
    private val image = "0123456789abcdef0123456789abcdef"
    private val other = "f".repeat(32)

    @After fun close() = db.close()

    private suspend fun songs(from: LibraryDatabase = db) = from.browse().songList(Query.songs(Scope.All, listOf(Order(SongSort.FILE_NAME)), Filter()).toRoom())
    private suspend fun groups(kind: GroupKind) = db.browse().groupList(Query.groups(kind, listOf(Order(GroupSort.NAME)), Filter()).toRoom())
    private suspend fun album(song: Long) = db.browse().details(song).first()!!.albumId!!

    @Test fun picturesShowWhereTheyBelong() = runBlocking {
        folder.add("flac.flac", "one/a.flac")
        folder.add("mp3.mp3", "two/b.mp3")
        scanner.scan()
        val a = songs()[0]
        pages.setImage(Page(PageKind.ALBUM, album(a.id)), image)
        assertEquals("songs show the picture of their album", image, songs()[0].art)
        assertEquals(image, groups(GroupKind.ALBUM).single { it.key == album(a.id).toString() }.art)
        pages.setImage(Page(PageKind.SONG, a.id), other)
        assertEquals("their own comes first", other, songs()[0].art)
        assertEquals("and stays off the album", image, groups(GroupKind.ALBUM).single { it.key == album(a.id).toString() }.art)

        pages.setImage(Page(PageKind.FOLDER, "two"), image)
        assertEquals(listOf(null, image), groups(GroupKind.FOLDER).map { it.art })
        val artist = groups(GroupKind.ARTIST).first { it.name != null }
        pages.setImage(Page(PageKind.ARTIST, artist.key), other)
        assertEquals(other, groups(GroupKind.ARTIST).first { it.key == artist.key }.art)
        assertEquals("both files name the same album", image, songs()[1].art)

        pages.setLook(Page(PageKind.SONG, a.id), mapOf("accent" to "00FF00"))
        pages.setImage(Page(PageKind.SONG, a.id), null)
        assertEquals(PageStyle(mapOf("accent" to "00FF00")), pages.all.first()[Page(PageKind.SONG, a.id)])
        pages.setLook(Page(PageKind.SONG, a.id), emptyMap())
        assertNull("nothing is left behind", pages.all.first()[Page(PageKind.SONG, a.id)])
    }

    @Test fun styleFollowsMovedFolders() = runBlocking {
        folder.add("flac.flac", "old/a.flac")
        folder.add("mp3.mp3", "old/b.mp3")
        scanner.scan()
        val style = mapOf("fog" to "0")
        pages.setLook(Page(PageKind.FOLDER, "old"), style)
        pages.setImage(Page(PageKind.SONG, songs()[0].id), image)
        folder.move("old/a.flac", "new/a.flac")
        scanner.scan()
        assertEquals("one file left is still the folder", style, pages.all.first()[Page(PageKind.FOLDER, "old")]?.look)
        assertEquals(image, songs()[0].art)
        folder.move("old/b.mp3", "new/b.mp3")
        scanner.scan()
        assertEquals(style, pages.all.first()[Page(PageKind.FOLDER, "new")]?.look)
        assertNull(pages.all.first()[Page(PageKind.FOLDER, "old")])
    }

    @Test fun anotherPhoneFindsThePagesAgain() = runBlocking {
        folder.add("flac.flac", "m/a.flac")
        folder.add("mp3.mp3", "m/b.mp3")
        scanner.scan()
        val (a, b) = songs()
        val lists = PlaylistStore(db)
        val inside = lists.create("Night", PlaylistKind.SONGS, lists.create("Moods", PlaylistKind.FOLDER, null))
        pages.setImage(Page(PageKind.SONG, a.id), image)
        pages.setLook(Page(PageKind.ALBUM, album(a.id)), mapOf("accent" to "112233"))
        pages.setLook(Page(PageKind.FOLDER, "m"), mapOf("fog" to "1"))
        pages.setLook(Page(PageKind.PLAYLIST, inside), mapOf("noise" to "2"))
        db.lyrics().insert(LookRow(b.id, "size=30"))
        val saved = pages.export()
        assertEquals(5, saved.size)

        val db2 = LibraryDatabase.inMemory(context)
        try {
            val pages2 = PageStore(db2)
            val lists2 = PlaylistStore(db2)
            lists2.create("Night", PlaylistKind.SONGS, null)
            pages2.import(saved)
            assertEquals("everything waits", emptyMap<Page, PageStyle>(), pages2.all.first())
            assertEquals("and is not lost in the next backup", saved.toSet(), pages2.export().toSet())
            val there = lists2.create("Night", PlaylistKind.SONGS, lists2.create("Moods", PlaylistKind.FOLDER, null))
            // This phone keeps one song in another place.
            folder.move("m/a.flac", "x/other.flac")
            Scanner(db2, folder).scan()
            val now = pages2.all.first()
            val moved = songs(db2).single { it.uri.endsWith("other.flac") }
            assertEquals(image, moved.art)
            assertEquals(mapOf("accent" to "112233"), now[Page(PageKind.ALBUM, db2.browse().details(moved.id).first()!!.albumId!!)]?.look)
            assertEquals(mapOf("fog" to "1"), now[Page(PageKind.FOLDER, "m")]?.look)
            assertEquals(mapOf("noise" to "2"), now[Page(PageKind.PLAYLIST, there)]?.look)
            assertEquals("size=30", db2.lyrics().look(songs(db2).single { it.uri.endsWith("b.mp3") }.id).first())
            assertEquals(saved.size, pages2.export().size)
            lists2.delete(there)
            pages2.playlistsDeleted()
            assertNull(pages2.all.first()[Page(PageKind.PLAYLIST, there)])
        } finally { db2.close() }
    }

    @Test fun picturesAreKeptOnceAndCleanedUp() = runBlocking {
        val root = File(context.cacheDir, "pictures-test").apply { deleteRecursively() }
        val pictures = Pictures(root)
        val name = pictures.add(byteArrayOf(1, 2, 3))
        assertEquals(name, pictures.add(byteArrayOf(1, 2, 3)))
        assertArrayEquals(byteArrayOf(1, 2, 3), pictures.file(name)!!.readBytes())
        assertNull(pictures.file("../$name"))
        val unused = pictures.add(byteArrayOf(4))
        pictures.clean(emptySet())
        assertNotNull("an undo may need it", pictures.file(unused))
        root.listFiles()!!.forEach { it.setLastModified(1_700_000_000_000) }
        pictures.clean(setOf(name))
        assertNotNull(pictures.file(name))
        assertNull(pictures.file(unused))
    }
}
