// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** One page passes over the other. What it has covered must not be seen again, not even for a single frame. */
@RunWith(AndroidJUnit4::class)
class PassingTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var deck: DeckState

    /** How much can be seen of the first page, the only green thing. */
    private fun green(): Int {
        val picture = rule.onNodeWithTag("deck").captureToImage().toPixelMap()
        return (0 until picture.height step 7).sumOf { y -> (0 until picture.width step 7).count { x -> picture[x, y].run { green > red + 0.1f } } }
    }

    private fun show(first: Int): Int {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            NourTheme {
                deck = rememberDeckState(first, Unit)
                Ground {
                    Deck(deck, listOf(0, 1, 2), true, {}, Modifier.fillMaxSize().testTag("deck")) { page, _ ->
                        Box(Modifier.fillMaxSize().then(if (page == first) Modifier.background(Color.Green) else Modifier))
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        return green().also { assertTrue("$it", it > 1000) }
    }

    private fun aPageGoes(to: Int) {
        val seen = mutableListOf(show(1))
        rule.runOnUiThread { deck.go(to) }
        do {
            rule.mainClock.advanceTimeByFrame()
            seen += green()
        } while (deck.isMoving && seen.size < 200)
        assertEquals(to, deck.page)
        assertEquals("$seen", 0, seen.last())
        for ((before, now) in seen.zipWithNext()) assertTrue("$seen", now <= before)
    }

    @Test fun aPageStaysCoveredByTheNext() = aPageGoes(2)

    @Test fun aPageGoesAwayFromTheOneBefore() = aPageGoes(0)

    /** On a device the pages have arrived one frame before the deck knows. The clock of the tests leaves this frame out. */
    @Test fun aCoveredPageIsNotDrawn() {
        show(1)
        rule.runOnUiThread { deck.pull(2, 1 / 0.45f) }
        rule.mainClock.advanceTimeByFrame()
        assertEquals(1f, deck.offset)
        assertEquals(1, deck.page)
        assertEquals(0, green())
    }

    /** A row of covers that has come to its end takes the page along. A screen reader scrolls as well, but would leave the page halfway. */
    @Test fun onlyAFingerPullsThePageByItsRow() {
        rule.setContent {
            NourTheme {
                deck = rememberDeckState(0, Unit)
                Ground {
                    Deck(deck, listOf(0, 1), true, {}, Modifier.fillMaxSize()) { page, _ ->
                        if (page == 0) LazyRow(Modifier.fillMaxSize().testTag("row")) { items(8) { Box(Modifier.size(200.dp)) } }
                    }
                }
            }
        }
        val row = rule.onNodeWithTag("row")
        row.performSemanticsAction(SemanticsActions.ScrollBy) { it(9000f, 0f) }
        rule.waitForIdle()
        assertEquals("a screen reader pulled the page", 0f, deck.offset)
        assertEquals(0, deck.page)
        row.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals("a finger did not pull the page", 1, deck.page)
    }
}
