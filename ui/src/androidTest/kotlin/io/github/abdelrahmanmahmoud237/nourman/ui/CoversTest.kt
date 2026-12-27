// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoversTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val picture = ByteArrayOutputStream().also { out ->
        Bitmap.createBitmap(1400, 1400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.JPEG, 80, out)
    }.toByteArray()

    /** Full covers take about 4 MB each. A closed player once held three of them, and more waited to be cleaned up. */
    @Test fun aClosedPlayerKeepsItsCoverAndThatOfAnOpenAlbum() = runBlocking {
        val covers = Covers(context) { picture }
        fun kept() = listOf("a", "b", "c", "d").filter { covers.cached(it, Covers.Size.FULL) != null }
        covers.keep("a", true)
        for (name in listOf("a", "b", "c", "d")) assertNotNull(covers.load(name, Covers.Size.FULL))
        assertEquals("the one that plays stays", listOf("a", "c", "d"), kept())
        covers.keep("a", false)
        assertEquals(listOf("a", "d"), kept())
        for (album in listOf("b", "c")) {
            covers.load(album, Covers.Size.FULL)
            assertEquals(listOf("a", album), kept())
        }
        covers.keep("c", false)
        covers.load("d", Covers.Size.FULL)
        assertEquals("the next song took its place", listOf("c", "d"), kept())
    }

    @Test fun smallCoversDoNotPileUp() = runBlocking {
        val covers = Covers(context) { picture }
        val names = List(80) { "pile $it" }
        val sizes = listOf(Covers.Size.SMALL, Covers.Size.TINY)
        for (name in names) for (size in sizes) covers.load(name, size)
        val kept = names.flatMap { name -> sizes.mapNotNull { covers.cached(name, it) } }.sumOf { it.width * it.height * 4 }
        assertTrue("$kept bytes", kept in 1..16 * 1024 * 1024)
        names.forEach { File(context.cacheDir, "covers/$it").delete() }
    }

    @Test fun coversComeInTheSizeTheyAreShownIn() = runBlocking {
        val covers = Covers(context) { if (it == "none") null else picture }
        val width = context.resources.displayMetrics.widthPixels.coerceIn(480, 1200)
        val full = covers.load("size test", Covers.Size.FULL)!!
        assertEquals(width, full.width)
        val tiny = covers.load("size test", Covers.Size.TINY)!!
        assertEquals("made from the picture in the file", 180, tiny.width)
        assertEquals("made from the copy on disk", 180, Covers(context) { null }.load("size test", Covers.Size.TINY)!!.width)
        assertEquals("larger ones are better than smaller ones", full, covers.instead("size test", Covers.Size.SMALL))
        val small = covers.load("size test", Covers.Size.SMALL)!!
        assertEquals(360, small.width)
        assertEquals(small, covers.instead("size test", Covers.Size.SMALL))
        assertEquals("but a smaller one is better than none", 180, Covers(context) { null }.run { load("size test", Covers.Size.TINY); instead("size test", Covers.Size.FULL) }!!.width)
        val sent = covers.bitmap("size test")!!
        assertEquals(sent.width, sent.width.coerceIn(320, 720))
        assertTrue(Color.red(sent.getPixel(5, 5)) > 250)
        assertNull(covers.load("none", Covers.Size.FULL))
        assertTrue(File(context.cacheDir, "covers/size test").delete())
    }

    /** Songs on a memory card get another address when the card is back. Their covers once stayed away until the next start. */
    @Test fun coversThatCouldNotBeReadAreTriedAgain() = runBlocking {
        var isAway = true
        val asked = ArrayList<String>()
        val covers = Covers(context) { asked += it; if (it == "without") null else if (isAway) throw IOException("the card is away") else picture }
        val shown = async { covers.await("on the card", Covers.Size.FULL) }
        val empty = async { covers.await("without", Covers.Size.FULL) }
        withTimeout(5000) { while (asked.size < 2) delay(10) }
        covers.retry()
        withTimeout(5000) { while (asked.size < 3) delay(10) }
        isAway = false
        delay(200)
        assertFalse("nobody has said that the card is back", shown.isCompleted)
        covers.retry()
        assertEquals(context.resources.displayMetrics.widthPixels.coerceIn(480, 1200), withTimeout(5000) { shown.await() }.width)
        assertEquals("a file without a picture is not read again", listOf("on the card", "on the card", "on the card", "without"), asked.sorted())
        empty.cancel()
    }
}
