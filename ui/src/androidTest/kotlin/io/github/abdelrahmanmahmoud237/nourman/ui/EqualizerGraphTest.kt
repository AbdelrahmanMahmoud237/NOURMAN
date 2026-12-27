// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.abdelrahmanmahmoud237.nourman.player.Equalizer
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EqualizerGraphTest {
    @get:Rule val rule = createComposeRule()
    private var equalizer by mutableStateOf(Equalizer(true))
    private var chosen by mutableIntStateOf(5)

    private fun show(direction: LayoutDirection) = rule.setContent {
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            NourTheme {
                Box(Modifier.testTag("graph")) {
                    EqualizerGraph(equalizer, chosen, { chosen = it }) { i, gain -> equalizer = equalizer.copy(gains = equalizer.gains.toMutableList().also { it[i] = gain }) }
                }
            }
        }
    }

    @Test fun handlesFollowTheFinger() {
        show(LayoutDirection.Rtl)
        val decibel = with(rule.density) { 220.dp.toPx() } / 30
        // Low tones are on the left, in right-to-left languages too.
        rule.onNodeWithTag("graph").performTouchInput {
            down(Offset(width * 0.15f, 220.dp.toPx() * 0.8f))
            moveBy(Offset(0f, -viewConfiguration.touchSlop))
            repeat(10) { moveBy(Offset(0f, -decibel * 0.4f), 16) }
            up()
        }
        rule.waitForIdle()
        assertEquals(1, chosen)
        assertEquals("far from the handle, and still no jump", 4f, equalizer.gains[1], 0.5f)
        assertEquals(9, equalizer.gains.count { it == 0f })
        rule.onNodeWithTag("graph").performTouchInput {
            down(Offset(width * 0.95f, 220.dp.toPx() * 0.5f))
            repeat(20) { moveBy(Offset(0f, 20.dp.toPx()), 16) }
            up()
        }
        assertEquals("not past the end", -12f, equalizer.gains[9], 0f)
    }

    @Test fun screenReadersCanSetEachBand() {
        show(LayoutDirection.Ltr)
        rule.onNodeWithContentDescription("250 Hz").performSemanticsAction(SemanticsActions.SetProgress) { it(-3.4f) }
        assertEquals(-3.5f, equalizer.gains[3], 0f)
    }
}
