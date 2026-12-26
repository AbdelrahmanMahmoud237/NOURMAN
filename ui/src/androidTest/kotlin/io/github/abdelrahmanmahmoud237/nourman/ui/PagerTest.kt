// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The pager over the queue and the player must agree on the song without talking each other into another one. */
@RunWith(AndroidJUnit4::class)
class PagerTest {
    @get:Rule val rule = createComposeRule()
    private var alive = 0
    private var clicks = 0
    private lateinit var focus: FocusManager
    private var state by mutableStateOf(at(0))
    private lateinit var pager: PagerState
    private val sent = mutableListOf<PlayerAction>()

    private fun at(index: Int, key: Long = index + 1L) =
        PlayerState(count = 1000, currentIndex = index, current = QueueItem(key, null, null, null, null, null))

    private var visible by mutableStateOf(true)

    private fun show() = rule.setContent {
        focus = LocalFocusManager.current
        pager = rememberQueuePager(state) { sent += it; if (it is PlayerAction.SkipTo) state = at(it.index) }
        Box(Modifier.shownWhile { visible }) {
            HorizontalPager(pager, Modifier.fillMaxSize().testTag("pager"), beyondViewportPageCount = 1, key = { it }) {
                DisposableEffect(Unit) { alive++; onDispose { alive-- } }
                BasicText("page $it", Modifier.clickable { clicks++ })
            }
        }
    }

    @Test fun aSwipeSkipsOnce() {
        show()
        rule.onNodeWithTag("pager").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(listOf<PlayerAction>(PlayerAction.SkipTo(1)), sent)
        assertEquals(1, pager.currentPage)
    }

    /** Not even the first frame of a new song may show the place where the old one was. */
    @Test fun aNewSongHasItsOwnPositionAtOnce() {
        var place = 180_000L
        val seen = mutableListOf<Pair<Int, Long>>()
        rule.setContent {
            val progress = rememberProgress(state) { place }
            seen += state.currentIndex to progress.positionMs
        }
        rule.runOnIdle { place = 0; state = at(1) }
        rule.waitForIdle()
        assertEquals("$seen", 180_000L, seen.last { it.first == 0 }.second)
        assertEquals("$seen", 0L, seen.first { it.first == 1 }.second)
    }

    @Test fun followsThePlayerWithoutAnswering() {
        show()
        for (index in listOf(1, 2, 500, 499)) {
            rule.runOnUiThread { state = at(index) }
            rule.waitForIdle()
            assertEquals(index, pager.currentPage)
        }
        // The same song at another place, after the queue was edited.
        rule.runOnUiThread { state = at(300, key = 500) }
        rule.waitForIdle()
        assertEquals(300, pager.currentPage)
        assertEquals("the pager must not send anything by itself", emptyList<PlayerAction>(), sent)
    }

    /** Pages hold large covers. They once piled up in the covered player, one for every song that played. */
    @Test fun aCoveredPagerLetsGoOfItsPages() {
        show()
        rule.runOnUiThread { visible = false }
        for (index in 1..40) {
            rule.runOnUiThread { state = at(index) }
            rule.waitForIdle()
        }
        assertTrue("$alive pages alive", alive <= 8)
        rule.runOnUiThread { visible = true }
        rule.waitForIdle()
        assertEquals(40, pager.currentPage)
        rule.onNodeWithText("page 40").assertIsDisplayed()
        assertEquals(emptyList<PlayerAction>(), sent)
    }

    @Test fun aCoveredLayerIsOutOfReach() {
        show()
        rule.onNodeWithText("page 0").assertIsDisplayed()
        val middle = rule.onNodeWithText("page 0").fetchSemanticsNode().boundsInRoot.center
        rule.runOnUiThread { visible = false }
        rule.waitForIdle()
        rule.onNodeWithText("page 0").assertIsNotDisplayed()
        rule.onRoot().performTouchInput { click(middle) }
        rule.runOnUiThread { focus.moveFocus(FocusDirection.Next) }
        rule.onRoot().performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals("nothing may react while covered", 0, clicks)
    }

    @Test fun thePlayerClosesWhenItsQueueRunsEmptyButNotBeforeItCame() {
        var emptied = 0
        state = PlayerState(queueVersion = 1)
        rule.mainClock.autoAdvance = false
        rule.setContent { WhenEmptied(state, wait = false) { emptied++ } }
        rule.mainClock.advanceTimeBy(1000)
        assertEquals("the first queue is on its way", 0, emptied)
        state = at(0).copy(queueVersion = 2)
        rule.mainClock.advanceTimeBy(5000)
        assertEquals(0, emptied)
        state = PlayerState(queueVersion = 3)
        rule.mainClock.advanceTimeBy(100)
        assertEquals("cleared", 1, emptied)
    }

    @Test fun thePlayerClosesWhenNoQueueEverComes() {
        var emptied = 0
        state = PlayerState(queueVersion = 1)
        rule.mainClock.autoAdvance = false
        rule.setContent { WhenEmptied(state, wait = false) { emptied++ } }
        rule.mainClock.advanceTimeBy(4000)
        assertEquals(1, emptied)
    }
}
