// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerSettingsTest {
    @Test fun settingsAndPresetsAreKept() = runBlocking(Dispatchers.Main) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = PlayerSettings(context)
        settings.sound.filterNotNull().first()
        val equalizer = Equalizer(true, List(10) { it / 2f })
        for (seconds in 1..9) settings.update { it.copy(equalizer = equalizer, crossfade = seconds) }
        settings.savePreset("  My\n preset ")
        settings.savePreset(" ")
        delay(900)
        val again = PlayerSettings(context)
        assertEquals(Sound(equalizer, 9), again.sound.filterNotNull().first())
        assertEquals(listOf("My preset"), again.presets.value.map { it.name })
        assertEquals(equalizer.gains, again.presets.value.single().gains)
        again.deletePreset(again.presets.value.single())
        again.update { Sound() }
        delay(900)
        assertEquals(emptyList<Preset>(), PlayerSettings(context).also { it.sound.filterNotNull().first() }.presets.value)
    }
}
