// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GesturesTest {
    @get:Rule val rule = createComposeRule()

    private fun left(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.x

    private fun swipeRow(direction: LayoutDirection): MutableList<String> {
        val done = mutableListOf<String>()
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                NourTheme {
                    val end = RowAction("end", Icons.Add) { done += "end" }
                    val start = RowAction("start", Icons.Remove) { done += "start" }
                    SwipeRow(end, start, Modifier.testTag("row")) {
                        Box(Modifier.size(400.dp, 60.dp).testTag("content").rowActions(end, start))
                    }
                }
            }
        }
        return done
    }

    @Test fun rowFollowsTheFingerAndActsPastTheMark() {
        val done = swipeRow(LayoutDirection.Ltr)
        val mark = with(rule.density) { 88.dp.toPx() }
        val row = rule.onNodeWithTag("row")
        row.performTouchInput { down(center); moveBy(Offset(viewConfiguration.touchSlop + 1, 0f)) }
        val before = left("content")
        row.performTouchInput { moveBy(Offset(mark / 2, 0f)) }
        assertEquals("the row must be under the finger", mark / 2, left("content") - before, 2f)
        row.performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("a short swipe does nothing", emptyList<String>(), done)
        assertEquals(0f, left("content"), 0.5f)

        row.performTouchInput { down(center); moveBy(Offset(viewConfiguration.touchSlop + mark + 20, 0f)); up() }
        rule.waitForIdle()
        row.performTouchInput { down(center); moveBy(Offset(-viewConfiguration.touchSlop - mark - 20, 0f)); up() }
        rule.waitForIdle()
        assertEquals(listOf("end", "start"), done)
    }

    @Test fun rowIsMirroredForRightToLeft() {
        val done = swipeRow(LayoutDirection.Rtl)
        val mark = with(rule.density) { 88.dp.toPx() }
        rule.onNodeWithTag("row").performTouchInput { down(center); moveBy(Offset(-viewConfiguration.touchSlop - mark - 20, 0f)); up() }
        rule.waitForIdle()
        assertEquals("the end of the line is on the left", listOf("end"), done)
    }

    @Test fun screenReadersGetTheSameActions() {
        val done = swipeRow(LayoutDirection.Ltr)
        val actions = rule.onNodeWithTag("content").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("end", "start"), actions.map { it.label })
        rule.runOnUiThread { actions.forEach { it.action() } }
        assertEquals(listOf("end", "start"), done)
    }

    @Test fun sheetFollowsTheFingerAndCanBeCaught() {
        lateinit var sheet: SheetState
        rule.setContent {
            NourTheme {
                sheet = rememberSheetState()
                Box(Modifier.fillMaxSize().onSizeChanged { sheet.travel = 1000f }.dragsSheet(sheet).testTag("sheet"))
            }
        }
        val node = rule.onNodeWithTag("sheet")
        node.performTouchInput { down(center); moveBy(Offset(0f, -viewConfiguration.touchSlop - 1)) }
        rule.waitForIdle()
        val start = sheet.fraction
        node.performTouchInput { moveBy(Offset(0f, -400f)) }
        rule.waitForIdle()
        assertEquals(0.4f, sheet.fraction - start, 0.01f)
        node.performTouchInput { moveBy(Offset(0f, -700f)) }
        rule.waitForIdle()
        assertEquals(1f, sheet.fraction, 0f)
        assertFalse("the finger is still down, so nothing may leave the screen", sheet.restsOpen)
        node.performTouchInput { moveBy(Offset(0f, 600f)) }
        rule.waitForIdle()
        assertEquals(0.4f, sheet.fraction, 0.01f)
        rule.mainClock.autoAdvance = false
        node.performTouchInput { advanceEventTime(500); up() }
        rule.mainClock.advanceTimeBy(100)
        assertTrue(sheet.isOpen)
        val moving = sheet.fraction
        assertTrue("it was still on its way: $moving", moving > 0.41f && moving < 1f)
        // A finger on the moving sheet stops it at once and takes it back down.
        node.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(100)
        val caught = sheet.fraction
        rule.mainClock.advanceTimeBy(200)
        assertEquals("it went on moving under the finger", caught, sheet.fraction, 0.001f)
        node.performTouchInput { repeat(8) { moveBy(Offset(0f, 100f), 10) }; up() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertFalse(sheet.isOpen)
        assertEquals(0f, sheet.fraction, 0f)
    }

    /** A screen reader or the wheel of a mouse moves a list as well, but nobody lets go of the sheet afterwards. */
    @OptIn(ExperimentalTestApi::class)
    @Test fun onlyAFingerPullsTheSheetByItsList() {
        lateinit var sheet: SheetState
        lateinit var table: OverscrollEffect
        rule.setContent {
            NourTheme {
                sheet = rememberSheetState()
                table = rememberOverscrollEffect()!!
                LazyColumn(Modifier.fillMaxSize().onSizeChanged { sheet.travel = 1000f }.followsLists(sheet.listConnection).testTag("list"), overscrollEffect = table) {
                    items(60) { Box(Modifier.fillMaxWidth().height(60.dp)) }
                }
            }
        }
        rule.runOnIdle { sheet.open() }
        rule.waitForIdle()
        val list = rule.onNodeWithTag("list")
        for (by in listOf(100f, -600f)) { list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, by) }; rule.waitForIdle() }
        assertEquals("a screen reader pulled the sheet down", 1f, sheet.fraction, 0f)
        for (by in listOf(1f, -8f)) { list.performMouseInput { moveTo(center); scroll(by) }; rule.waitForIdle() }
        assertEquals("a mouse pulled the sheet down", 1f, sheet.fraction, 0f)
        assertFalse("the list is still tilted", table.isInProgress)
        list.performTouchInput { down(center); moveBy(Offset(0f, viewConfiguration.touchSlop + 1)); moveBy(Offset(0f, 300f), 300) }
        rule.waitForIdle()
        assertEquals("a finger did not pull the sheet down", 0.7f, sheet.fraction, 0.02f)
        list.performTouchInput { advanceEventTime(300); up() }
        rule.waitForIdle()
        assertFalse(sheet.isOpen)
    }

    /** A movement begins two frames late, when everything new was drawn. Until then somebody may have changed their mind. */
    @Test fun theLastWordCountsForASheet() {
        lateinit var sheet: SheetState
        rule.setContent { NourTheme { sheet = rememberSheetState(); Box(Modifier.fillMaxSize().onSizeChanged { sheet.travel = 1000f }.dragsSheet(sheet)) } }
        fun shortly(first: () -> Unit, then: () -> Unit) {
            rule.mainClock.autoAdvance = false
            rule.runOnUiThread(first)
            rule.mainClock.advanceTimeByFrame()
            rule.runOnUiThread(then)
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
        }
        shortly({ sheet.open() }, { sheet.close() })
        assertTrue("open at ${sheet.fraction}", sheet.restsClosed)
        shortly({ sheet.open() }, { })
        assertTrue(sheet.restsOpen)
        shortly({ sheet.close() }, { sheet.open() })
        assertTrue("closed at ${sheet.fraction}", sheet.restsOpen)
    }

    @Test fun pinchingChangesTheColumns() {
        var columns by mutableIntStateOf(3)
        rule.setContent {
            NourTheme { Box(Modifier.fillMaxSize().testTag("grid").pinchesColumns(columns, 2..5) { columns = it }) }
        }
        val grid = rule.onNodeWithTag("grid")
        // Distances from the middle, as parts of the width: the test device may have a small screen.
        fun pinch(from: Float, to: Float) {
            grid.performTouchInput {
                down(0, center - Offset(width * from, 0f)); down(1, center + Offset(width * from, 0f))
                for (i in 1..10) {
                    val x = width * (from + (to - from) * i / 10)
                    updatePointerTo(0, center - Offset(x, 0f)); updatePointerTo(1, center + Offset(x, 0f)); move()
                }
                up(0); up(1)
            }
            rule.waitForIdle()
        }
        pinch(0.2f, 0.29f)
        assertEquals("spreading makes covers larger", 2, columns)
        pinch(0.4f, 0.2f)
        assertEquals("cells of half the size", 4, columns)
        pinch(0.4f, 0.12f)
        assertEquals("never past the end", 5, columns)
    }
}
