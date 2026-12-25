// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundTest {
    @Test fun everythingSurvivesSaving() {
        val sound = Sound(
            Equalizer(true, List(10) { it - 4.5f }, listOf(Band(Shape.LOW_SHELF, 90f, 3.5f, 0.7f), Band(Shape.PEAK, 3000f, -6f, 4f)), -2f, false),
            7, false, Leveling.ALBUM, 3, -9, 125, -4, ShuffleStyle.FORGOTTEN, false, true,
        )
        assertEquals(sound, Sound.decode(sound.encode()))
        val presets = listOf(Preset("own:Car ;,: 1", "Car ;,: 1", sound.equalizer.gains, sound.equalizer.bands), Preset("own:نور", "نور", Equalizer.FLAT))
        assertEquals(presets, Sound.decodePresets(Sound.encode(presets)))
    }

    @Test fun damagedSettingsFallBack() {
        assertEquals(Sound(), Sound.decode(emptyMap()))
        val odd = Sound.decode(mapOf("eq.gains" to "1,2", "crossfade" to "99", "speed" to "x", "eq.bands" to "PEAK:NaN:1:1;WHAT:1:1:1;PEAK:50:99:1", "leveling" to "?"))
        assertEquals(Sound(Equalizer(bands = listOf(Band(Shape.PEAK, 50f, 12f, 1f))), 12), odd)
        assertTrue(Sound.decodePresets("").isEmpty())
        assertEquals("a b", Sound.cleanName(" a\t\nb "))
    }

    @Test fun theCurveGoesWhereTheBandsAre() {
        assertEquals(6.0, Band(Shape.PEAK, 1000f, 6f, 1.41f).response(1000f), 0.01)
        assertEquals(0.0, Band(Shape.PEAK, 1000f, 6f, 1.41f).response(20f), 0.05)
        assertEquals(-9.0, Band(Shape.LOW_SHELF, 200f, -9f, 0.7f).response(20f), 0.1)
        assertEquals(4.0, Band(Shape.HIGH_SHELF, 5000f, 4f, 0.7f).response(20000f), 0.1)
        assertEquals(1000f, Equalizer.tone(Equalizer.place(1000f)), 0.5f)
    }

    @Test fun raisedBandsLowerTheWhole() {
        val raised = Equalizer(true, List(10) { if (it == 5) 9f else 0f })
        assertEquals(-9.0, raised.level, 0.1)
        assertEquals(0.0, raised.copy(headroom = false).level, 0.0)
        assertEquals(-3.0, Equalizer(true, List(10) { -6f }, preamp = -3f).level, 0.0)
    }

    @Test fun filtersKeepTheirNamesWhileValuesChange() {
        val a = Equalizer(true).filters()
        val b = Equalizer(true, List(10) { 3f }).filters()
        assertEquals(a.map { it.name }, b.map { it.name })
        assertTrue(Equalizer(false).filters().graph().isEmpty())
        assertFalse(b.graph().contains("null"))
    }

    @Test fun shuffleFactsSurvivePacking() {
        for (facts in listOf(ShuffleFacts(true, 7, 20_000 * 86_400_000L), ShuffleFacts(false, 0, null), ShuffleFacts(false, 65_535, 86_400_000L, Feel(511, 100)), ShuffleFacts(true, 0, null, Feel(0, 0))))
            assertEquals(facts, ShuffleFacts.unpack(facts.pack()))
        val now = 20_100 * 86_400_000L
        fun weight(facts: ShuffleFacts, style: ShuffleStyle) = facts.weight(style, now)
        val loved = ShuffleFacts(true, 20, now)
        val forgotten = ShuffleFacts(false, 0, null)
        assertTrue(weight(loved, ShuffleStyle.FAVORITES) > weight(forgotten, ShuffleStyle.FAVORITES))
        assertTrue(weight(loved, ShuffleStyle.FORGOTTEN) < weight(forgotten, ShuffleStyle.FORGOTTEN))
        assertEquals(weight(loved, ShuffleStyle.EVEN), weight(forgotten, ShuffleStyle.EVEN), 0.0)
    }
}
