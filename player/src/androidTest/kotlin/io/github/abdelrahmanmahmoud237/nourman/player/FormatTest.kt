// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Every supported format must decode to the tone that was put into it, at the right length. */
@RunWith(Parameterized::class)
class FormatTest(private val name: String, private val seconds: Double, private val tone: Double) {
    @Test fun decodesToTheExpectedTone() {
        val recording = record(Fixtures.file(name))
        assertNull(recording.error)
        assertEquals("length of $name", seconds, recording.seconds, 0.15)
        val share = recording.toneShare(tone)
        assertTrue("$name: only ${(share * 100).toInt()}% of the energy is at $tone Hz", share > 0.9)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun formats(): List<Array<Any>> = JSONArray(Fixtures.text("manifest.json")).let { all ->
            List(all.length()) { i ->
                all.getJSONObject(i).run { arrayOf(getString("file"), getDouble("seconds"), getDouble("tone")) }
            }
        }
    }
}
