// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropTest {
    @Test fun startsWithTheMiddle() {
        assertEquals(IntRect(200, 0, 800, 600), Crop().area(1000, 600, 1f))
        assertEquals(IntRect(0, 200, 600, 800), Crop().area(600, 1000, 1f))
        assertEquals(IntRect(350, 0, 650, 600), Crop().area(1000, 600, 0.5f))
    }

    @Test fun movesWithTheFinger() {
        // Dragging the picture to the right by half a frame shows what was left of it.
        assertEquals(IntRect(0, 0, 600, 600), Crop().moved(1000, 600, 1f, 0.5f, 0f, 1f).area(1000, 600, 1f))
        assertEquals(IntRect(100, 0, 700, 600), Crop().moved(1000, 600, 1f, 1 / 6f, 0f, 1f).area(1000, 600, 1f))
    }

    @Test fun zoomKeepsTheMiddle() {
        val left = Crop(x = 0f).moved(1000, 600, 1f, 0f, 0f, 2f).area(1000, 600, 1f)
        assertEquals(IntRect(150, 150, 450, 450), left)
        assertEquals("and there is a limit", 5f, Crop().moved(1000, 600, 1f, 0f, 0f, 100f).zoom, 0f)
    }

    @Test fun neverLeavesThePicture() {
        for (zoom in listOf(1f, 1.7f, 5f)) for (at in listOf(0f, 0.3f, 1f)) for ((w, h) in listOf(1 to 1, 3 to 1000, 1601 to 900)) {
            val area = Crop(zoom, at, 1 - at).area(w, h, 0.5f)
            assertTrue("$area in $w x $h", area.left >= 0 && area.top >= 0 && area.right <= w && area.bottom <= h && area.width > 0 && area.height > 0)
        }
    }
}
