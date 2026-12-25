// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    @Test fun savesOnlyWhatDiffersAndReadsItBack() {
        assertEquals(emptyMap<String, String>(), Look().changesFrom(Look()))
        val look = Look(
            surface = 0xFF102030.toInt(), accent = 0xFF00FF00.toInt(), backdrop = Backdrop.IMAGE, image = "0123abcd", dim = 40, noise = 0, fog = 100,
            gradient = Gradient(45, listOf(Stop(0, white), Stop(30, black), Stop(100, white))), font = "file:My font=1.ttf",
            density = Density.COMPACT, corner = 0, icons = IconStyle.ROUND,
        )
        assertEquals(look, Look().with(Look.decode(Look.encode(look.changesFrom(Look())))))
    }

    @Test fun pagesInheritWhatTheyDoNotChange() {
        val general = mapOf("accent" to "00FF00", "noise" to "10")
        val folder = mapOf("accent" to "0000FF", "fog" to "0")
        val song = mapOf("backdrop" to "GRADIENT")
        val look = listOf(general, folder, song).fold(Look(), Look::with)
        assertEquals(0xFF0000FF.toInt(), look.accent)
        assertEquals(listOf(10, 0), listOf(look.noise, look.fog))
        assertEquals(Backdrop.GRADIENT, look.backdrop)
        // A page can also go back to no picture, where the folder has one.
        assertNull(Look(image = "0123abcd").with(mapOf("image" to "")).image)
        assertEquals("0123abcd", Look(image = "0123abcd").with(mapOf("fog" to "1")).image)
    }

    @Test fun nonsenseFromFilesIsIgnored() {
        val bad = mapOf(
            "surface" to "red", "accent" to "12345", "text" to "FFFFFFFFF", "backdrop" to "GLASS", "gradient" to "x 0:FFFFFF", "image" to "../../etc",
            "dim" to "900", "corner" to "40", "font" to "/system/x", "density" to "", "unknown" to "1",
        )
        assertEquals(Look(dim = 100, corner = 4), Look().with(bad))
        assertEquals("one stop is no gradient", Look().gradient, Look().with(mapOf("gradient" to "10 5:FFFFFF")).gradient)
        assertEquals(6, Look().with(mapOf("gradient" to "10 " + (0..20).joinToString(" ") { "$it:FFFFFF" })).gradient.stops.size)
    }

    @Test fun gradientsMixBetweenStops() {
        val gradient = Gradient(0, listOf(Stop(20, black), Stop(60, white), Stop(60, black)))
        assertEquals(black, gradient.colorAt(0f))
        assertEquals(0xFF808080.toInt(), gradient.colorAt(40f))
        assertEquals(white, gradient.colorAt(60f))
        assertEquals(black, gradient.colorAt(80f))
    }

    @Test fun measuresContrastLikeTheGuidelines() {
        assertEquals(21f, Contrast.ratio(black, white), 0.01f)
        assertEquals(4.48f, Contrast.ratio(0xFF777777.toInt(), white), 0.01f)
        assertEquals(emptyList<Contrast.Problem>(), Contrast.check(Look()))
    }

    @Test fun findsAndRepairsTextThatCannotBeRead() {
        val bad = Look(surface = 0xFF777777.toInt(), text = 0xFF888888.toInt())
        assertTrue(Contrast.Part.TEXT in Contrast.check(bad).map { it.part })
        for (look in listOf(
            Look(text = 0xFF202020.toInt()), Look(accent = 0xFF101040.toInt()), Look(surface = white, raised = white),
            Look(backdrop = Backdrop.GRADIENT, gradient = Gradient(0, listOf(Stop(0, black), Stop(100, white)))),
        )) {
            assertNotEquals(emptyList<Contrast.Problem>(), Contrast.check(look))
            assertEquals("$look", emptyList<Contrast.Problem>(), Contrast.check(Contrast.fix(look)))
        }
        assertEquals("nothing to do", Look(), Contrast.fix(Look()))
    }

    @Test fun aPageKeepsTheGeneralTextAndDarkensItsBackground() {
        val page = Look(backdrop = Backdrop.IMAGE, image = "0123abcd", dim = 10)
        val picture = listOf(white, black, 0xFFFF0000.toInt())
        assertNotEquals(emptyList<Contrast.Problem>(), Contrast.check(page, picture))
        val fixed = Contrast.fix(page, picture, ofPage = true)
        assertEquals(emptyList<Contrast.Problem>(), Contrast.check(fixed, picture))
        assertEquals(page.text to page.muted, fixed.text to fixed.muted)
        assertTrue("${fixed.dim}", fixed.dim in 50..95)
        val light = Contrast.fix(Look(surface = white), ofPage = true)
        assertEquals(emptyList<Contrast.Problem>(), Contrast.check(light))
        assertEquals(Look().text, light.text)
    }

    @Test fun calmLooksLeaveOutOnlyWhatNobodyNeeds() {
        val plain = Look().calm()
        assertEquals(Look().copy(noise = 0, fog = 0), plain)
        val picture = Look().copy(backdrop = Backdrop.IMAGE, image = "a")
        assertEquals(Backdrop.PLAIN, picture.calm().backdrop)
        // Dark text on a light picture: on the dark surface below nobody could read it.
        assertEquals(Backdrop.IMAGE, picture.copy(text = 0xFF101010.toInt()).calm().backdrop)
        assertEquals(Backdrop.GRADIENT, Look().copy(backdrop = Backdrop.GRADIENT).calm().backdrop)
    }
}
