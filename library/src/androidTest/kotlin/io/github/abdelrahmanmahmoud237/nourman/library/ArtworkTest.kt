// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.ContentUris
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArtworkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LibraryDatabase.inMemory(context)
    private val folder = TestFolder(File(context.cacheDir, "art"))
    private val scanner = Scanner(db, folder)

    @After fun close() = db.close()

    private fun picture(color: Int): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()

    private fun apic(type: Int, data: ByteArray): ByteArray {
        val body = byteArrayOf(0) + "image/jpeg".toByteArray() + byteArrayOf(0, type.toByte(), 0) + data
        return "APIC".toByteArray() + ByteBuffer.allocate(4).putInt(body.size).array() + byteArrayOf(0, 0) + body
    }

    /** An MP3 file with nothing but these pictures in its tag. */
    private fun mp3(vararg pictures: Pair<Int, ByteArray>): ByteArray {
        val audio = asset("mp3.mp3").let { all ->
            if (all.copyOf(3).decodeToString() != "ID3") all
            else all.copyOfRange(10 + (6..9).fold(0) { n, i -> n shl 7 or all[i].toInt() }, all.size)
        }
        val frames = pictures.fold(ByteArray(0)) { all, (type, data) -> all + apic(type, data) }
        val size = frames.size
        val header = "ID3".toByteArray() + byteArrayOf(3, 0, 0) + ByteArray(4) { (size shr (21 - it * 7) and 127).toByte() }
        return header + frames + audio
    }

    /** Adds a picture block after the first block of a FLAC file. */
    private fun flac(data: ByteArray): ByteArray {
        val all = asset("flac.flac")
        val body = ByteBuffer.allocate(32 + 10 + data.size).putInt(3).putInt(10).put("image/jpeg".toByteArray()).putInt(0)
            .putInt(64).putInt(64).putInt(24).putInt(0).putInt(data.size).put(data).array()
        val head = byteArrayOf(6, (body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte())
        return all.copyOf(42) + head + body + all.copyOfRange(42, all.size)
    }

    private suspend fun songs() = db.browse().songList(Query.songs(Scope.All, listOf(Order(SongSort.FILE_NAME)), Filter()).toRoom())
    private suspend fun load(art: String?) = Artwork.load(context, db.browse().artSource(art!!.substringBefore('-').toLong())!!)

    @Test fun readsTheFrontCoverInsideFiles() = runBlocking {
        val back = picture(0xFF0000FF.toInt())
        val front = picture(0xFFFF0000.toInt())
        folder.write("a.mp3", mp3(4 to back, 3 to front))
        folder.write("b.mp3", mp3(4 to back))
        folder.write("c.flac", flac(front))
        folder.write("d.mp3", mp3())
        scanner.scan()
        val songs = songs()
        assertEquals("all files must be readable", 4, songs.size)
        assertArrayEquals("the front cover wins", front, load(songs[0].art))
        assertArrayEquals("another picture is better than none", back, load(songs[1].art))
        assertArrayEquals(front, load(songs[2].art))
        if (android.os.Build.VERSION.SDK_INT < 33) assertNull(songs[3].art)
        else assertNull("nothing is invented", load(songs[3].art))
    }

    @Test fun usesAPictureNextToTheMusic() = runBlocking {
        val cover = picture(0xFF00FF00.toInt())
        folder.write("one/song.mp3", mp3())
        folder.write("one/Folder.JPG", picture(0xFF000000.toInt()))
        folder.write("one/Cover.jpg", cover)
        folder.write("one/holiday.jpg", picture(0xFFFFFFFF.toInt()))
        folder.write("two/song.mp3", mp3())
        scanner.scan()
        val (one, two) = songs().partition { it.uri.contains("/one/") }
        assertArrayEquals("cover comes before folder", cover, load(one.single().art))
        if (android.os.Build.VERSION.SDK_INT < 33) assertNull("other folders do not share it", two.single().art)
        val opened = folder.opened

        // A new picture shows up without reading the music again, and under a new name, so that no old copy is shown.
        val other = picture(0xFFFF00FF.toInt())
        folder.write("one/Cover.jpg", other, modified = 1_700_000_500)
        scanner.scan()
        assertEquals("music was opened again", opened, folder.opened)
        val after = songs().first { it.uri.contains("/one/") }
        assertEquals(one.single().id, after.id)
        assertNotEquals(one.single().art, after.art)

        // Both files name no album, so they share an entry. It must show the picture of the song that has one.
        val group = (db.browse().groups(Query.groups(GroupKind.ALBUM, listOf(Order(GroupSort.NAME)), Filter()).toRoom())
            .load(PagingSource.LoadParams.Refresh(null, 10, false)) as PagingSource.LoadResult.Page).data.single()
        assertArrayEquals(other, load(group.art))
    }

    /** Android can give an old address to another file. Its picture would be kept as the cover of this song. */
    @Test fun aPictureOfAnotherFileIsNotTaken() = runBlocking {
        // The sounds of the system can be read without a permission.
        val sounds = MediaStore.Audio.Media.INTERNAL_CONTENT_URI
        val id = context.contentResolver.query(sounds, arrayOf(MediaStore.Audio.Media._ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
        assumeTrue("this device has no sounds", id != null)
        val sound = ContentUris.withAppendedId(sounds, id!!).toString()
        for (source in listOf(
            ArtSource(sound, "primary:Music/song.mp3", "song.mp3", true, null),
            ArtSource("file:///song.mp3", "primary:Music/song.mp3", "song.mp3", false, sound),
            ArtSource("$sounds/999999999", "primary:Music/song.mp3", "song.mp3", true, null),
        )) assertThrows("$source", FileNotFoundException::class.java) { Artwork.load(context, source) }
    }

    @Test fun favoritesSurviveChangesAndMoves() = runBlocking {
        folder.write("a.mp3", mp3())
        folder.add("flac.flac")
        scanner.scan()
        val id = songs().first { it.codec == "mp3" }.id
        db.browse().setFavorite(listOf(id), true)
        suspend fun favorites() = db.browse().ids(Query.songIds(Scope.Favorites, emptyList(), Filter()).toRoom())
        assertEquals(listOf(id), favorites())
        folder.write("a.mp3", mp3(3 to picture(0)), modified = 1_700_000_100)
        scanner.scan()
        assertEquals("changed file", listOf(id), favorites())
        folder.move("a.mp3", "b/c.mp3")
        scanner.scan()
        assertEquals("moved file", listOf(id), favorites())
        assertEquals(true, db.browse().details(id).first()?.favorite)
        db.browse().setFavorite(listOf(id), false)
        assertEquals(emptyList<Long>(), favorites())
    }
}
