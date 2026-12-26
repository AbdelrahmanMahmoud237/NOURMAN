// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Songs from another phone, in the real music folder of the device. */
@RunWith(AndroidJUnit4::class)
class MusicShelfTest {
    private val shelf = MusicShelf(app)
    private val resolver = app.contentResolver
    private val store = MediaStore.Files.getContentUri("external")

    @Before fun prepare() {
        if (Build.VERSION.SDK_INT < 29) { allow("WRITE_EXTERNAL_STORAGE"); allow("READ_EXTERNAL_STORAGE") }
        clear()
    }
    @After fun clear() { shell("rm -rf /sdcard/Music/NOURMAN/$ALBUM"); resolver.delete(store, "$PATH LIKE ?", arrayOf("%/$ALBUM/%")) }

    @Suppress("DEPRECATION") // Only to look at the result.
    private fun found(): Map<String, Uri> = resolver.query(store, arrayOf(MediaStore.MediaColumns._ID, PATH), "$PATH LIKE ?", arrayOf("%/Music/NOURMAN/$ALBUM/%"), null)!!.use {
        buildMap { while (it.moveToNext()) put(it.getString(1).substringAfterLast('/'), Uri.withAppendedPath(store, it.getString(0))) }
    }

    private fun put(name: String, bytes: ByteArray, keep: Boolean = true) {
        val place = shelf.place(Parcel(name, bytes.size.toLong(), "", name, null, ALBUM))
        assertTrue("no place for $name", place != null)
        place!!.output.write(bytes)
        if (keep) assertTrue("$name was not kept", place.keep()) else place.drop()
    }

    @Test fun keepsEveryFormatUnderItsName() {
        assertNull(shelf.permission)
        assertTrue(shelf.room() > 0)
        val names = listOf("a.mp3", "b.flac", "c.opus", "d.m4a", "e.ape", "f.mpc", "g.dsf", "h.wv", "i.tta", "j.mod", "k.m4b", "l.mka", "m.wma", "n.ogg", "o.wav", "p.aiff", "q.MP3", "أغنية.mp3")
        val bytes = Random(1).nextBytes(20_000)
        for (name in names) put(name, bytes)
        waitFor("all files, not only ${found().keys}") { found().size == names.size }
        assertEquals(names.toSet(), found().keys)
        for ((name, uri) in found()) assertArrayEquals(name, bytes, resolver.openInputStream(uri)!!.use { it.readBytes() })
    }

    @Test fun leavesNothingOfWhatWasNotFinished() {
        put("half.mp3", ByteArray(1000), keep = false)
        assertEquals("", shell("ls -A /sdcard/Music/NOURMAN/$ALBUM").trim())
        assertTrue(found().isEmpty())
    }

    @Test fun neverReplacesAFile() {
        put("same.mp3", byteArrayOf(1))
        put("same.mp3", byteArrayOf(2, 2))
        waitFor("both files") { found().size == 2 }
        assertEquals(setOf(1, 2), found().values.map { uri -> resolver.openInputStream(uri)!!.use { it.readBytes() }.size }.toSet())
    }

    private companion object {
        const val ALBUM = "Shelf test"
        @Suppress("DEPRECATION") const val PATH = MediaStore.MediaColumns.DATA
    }
}
