// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
        covers.keepNeighbors(true)
        for (name in listOf("a", "b", "c", "d")) assertNotNull(covers.load(name, Covers.Size.FULL))
        assertEquals(listOf("b", "c", "d"), kept())
        covers.keepNeighbors(false)
        assertEquals(listOf("c", "d"), kept())
        covers.load("a", Covers.Size.FULL)
        assertEquals(listOf("a", "d"), kept())
    }

    @Test fun smallCoversDoNotPileUp() = runBlocking {
        val covers = Covers(context) { picture }
        val names = List(80) { "pile $it" }
        for (name in names) covers.load(name, Covers.Size.SMALL)
        val kept = names.mapNotNull { covers.cached(it, Covers.Size.SMALL) }.sumOf { it.width * it.height * 4 }
        assertTrue("$kept bytes", kept in 1..24 * 1024 * 1024)
        names.forEach { File(context.cacheDir, "covers/$it").delete() }
    }

    @Test fun coversComeInTheSizeTheyAreShownIn() = runBlocking {
        val covers = Covers(context) { if (it == "none") null else picture }
        val width = context.resources.displayMetrics.widthPixels.coerceIn(480, 1200)
        val full = covers.load("size test", Covers.Size.FULL)!!
        assertEquals(width, full.width)
        assertEquals(360, covers.load("size test", Covers.Size.SMALL)!!.width)
        val sent = covers.bitmap("size test")!!
        assertEquals(sent.width, sent.width.coerceIn(320, 720))
        assertTrue(Color.red(sent.getPixel(5, 5)) > 250)
        assertNull(covers.load("none", Covers.Size.FULL))
        assertTrue(File(context.cacheDir, "covers/size test").delete())
    }
}
