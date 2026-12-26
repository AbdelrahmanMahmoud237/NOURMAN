// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneTest {
    private fun red(color: Int) = color shr 16 and 0xFF
    private fun green(color: Int) = color shr 8 and 0xFF
    private fun blue(color: Int) = color and 0xFF

    @Test fun `gray pictures have no color`() {
        assertNull(Tone.of(IntArray(576) { 0xFF000000.toInt() or it % 256 * 0x010101 }))
        assertNull(Tone.of(IntArray(0)))
        // A few colored pixels in a gray picture are no light.
        assertNull(Tone.of(IntArray(576) { if (it < 9) 0xFFFF0000.toInt() else 0xFF808080.toInt() }))
    }

    @Test fun `the strongest color wins over a larger dark one`() {
        val tone = Tone.of(IntArray(576) { if (it < 180) 0xFFE8562A.toInt() else 0xFF0A1420.toInt() })!!
        assertTrue(red(tone) > green(tone) && green(tone) > blue(tone))
    }

    @Test fun `the color is always light enough to be seen on black`() {
        for (color in listOf(0xFF200000, 0xFF004000, 0xFF000060, 0xFFFFFF00, 0xFF00FFFF, 0xFFFF00FF)) {
            val tone = Tone.of(IntArray(576) { color.toInt() }) ?: continue
            assertTrue("%08X".format(tone), maxOf(red(tone), green(tone), blue(tone)) > 220)
            assertTrue("%08X".format(tone), minOf(red(tone), green(tone), blue(tone)) > 60)
        }
    }

    @Test fun `red on both sides of the color wheel's end is one color`() {
        val tone = Tone.of(IntArray(576) { if (it % 2 == 0) 0xFFD02030.toInt() else 0xFFD03020.toInt() })!!
        assertTrue(red(tone) > green(tone) + 60 && red(tone) > blue(tone) + 60)
    }
}
