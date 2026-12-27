// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.LocalVeil
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** From Android 12 on the first page is made behind a picture, and nobody sees how it comes in there. */
@RunWith(AndroidJUnit4::class)
class EntranceTest {
    @get:Rule val rule = createComposeRule()
    private val veil = mutableStateOf(true)
    private val moon = mutableStateOf(false)
    private val isReady = mutableStateOf(true)
    private lateinit var title: Entrance
    private lateinit var text: Entrance

    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            NourTheme {
                CompositionLocalProvider(LocalVeil provides veil) {
                    title = rememberEntrance(isReady.value)
                    text = rememberEntrance(isReady.value) { moon.value }
                }
            }
        }
    }

    private fun pass(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
        rule.runOnIdle { }
    }

    @Test fun whatNobodySawIsPlayedAgainOnce() {
        show()
        pass(2000)
        assertTrue("Without a picture nobody would tell that it went, so everything has to come", title.over && text.over)
        rule.runOnUiThread { veil.value = false; moon.value = true }
        pass(64)
        assertFalse(title.over)
        assertTrue("${title.progress(0)}", title.progress(0) < 0.6f)
        pass(2000)
        assertTrue(title.over)
        assertEquals("The moon still stands there", 0f, text.progress(0))
        rule.runOnUiThread { moon.value = false }
        pass(2000)
        assertTrue(text.over)
        for (isHidden in listOf(true, false)) {
            rule.runOnUiThread { veil.value = isHidden }
            pass(64)
            assertTrue(title.over && text.over)
        }
    }

    @Test fun aPageThatIsReadyLaterComesInOnce() {
        isReady.value = false
        show()
        rule.runOnUiThread { veil.value = false; moon.value = true }
        pass(500)
        assertEquals(0f, title.progress(0))
        rule.runOnUiThread { isReady.value = true }
        pass(2000)
        assertTrue(title.over)
        assertEquals(0f, text.progress(0))
        rule.runOnUiThread { moon.value = false }
        pass(2000)
        assertTrue(text.over)
    }
}
