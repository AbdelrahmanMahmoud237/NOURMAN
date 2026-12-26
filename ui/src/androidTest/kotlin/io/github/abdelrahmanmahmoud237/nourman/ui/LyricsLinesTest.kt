// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics
import io.github.abdelrahmanmahmoud237.nourman.lyrics.LyricsStyle
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LyricsLinesTest {
    @get:Rule val rule = createComposeRule()
    private val position = mutableLongStateOf(0)
    private val list = LazyListState()
    private val seeks = mutableListOf<Long>()
    private var look by mutableStateOf<LyricsLook?>(null)

    private fun show(lyrics: Lyrics, style: LyricsStyle = LyricsStyle(size = 24), height: Dp = Dp.Unspecified) {
        rule.setContent {
            val context = LocalContext.current
            LaunchedEffect(Unit) { look = LyricsLook.load(style, LyricsFonts(context)) }
            NourTheme {
                Box(Modifier.fillMaxSize().background(Color.Black).testTag("screen")) {
                    look?.let { LyricsLines(lyrics, it, position, list, { ms -> seeks += ms; position.longValue = ms }, if (height == Dp.Unspecified) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(height)) }
                }
            }
        }
        rule.waitUntil(5000) { look != null }
        rule.waitForIdle()
    }

    private val song = Lrc.parse((0 until 60).joinToString("\n") { "[%02d:%02d.00]line number %d".format(it * 4 / 60, it * 4 % 60, it) })

    /** How far the middle of a line is from where the current line belongs, in parts of the screen. */
    private fun distance(index: Int): Float {
        val info = list.layoutInfo
        val row = info.visibleItemsInfo.first { it.index == index }
        return (row.offset + row.size / 2f - info.viewportStartOffset) / info.viewportSize.height - 0.42f
    }

    @Test fun theCurrentLineComesToItsPlace() {
        show(song)
        assertTrue("before the first line: ${distance(0)}", abs(distance(0)) < 0.01f)
        for (index in listOf(1, 2, 40, 59, 3)) {
            position.longValue = index * 4000L + 10
            rule.waitForIdle()
            assertTrue("line $index is off by ${distance(index)}", abs(distance(index)) < 0.01f)
            rule.onNodeWithText("line number $index").assertIsSelected()
        }
    }

    @Test fun aLongLineCanBeReadFromItsBeginning() {
        val long = "these are far more words than such a window has room for ".repeat(4).trim()
        show(Lrc.parse("[00:01.00]first line\n[00:02.00]$long\n[00:09.00]last line"), height = 160.dp)
        position.longValue = 2010
        rule.waitForIdle()
        val row = rule.onNodeWithText(long).assertIsSelected().fetchSemanticsNode()
        val top = row.positionInRoot.y / row.layoutInfo.density.density
        assertTrue("the line begins at $top dp", row.size.height / row.layoutInfo.density.density > 160 && top in 15f..30f)
    }

    @Test fun aFingerStopsTheLinesForAWhile() {
        show(song)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("screen").performTouchInput { swipeUp(centerY, top) }
        rule.mainClock.advanceTimeBy(2000) // until the list has stopped gliding
        val first = list.firstVisibleItemIndex
        assertTrue(first > 0)
        position.longValue = 4010
        rule.mainClock.advanceTimeBy(1000)
        assertEquals("the lines stay where the finger left them", first, list.firstVisibleItemIndex)
        rule.mainClock.advanceTimeBy(4000)
        rule.waitForIdle()
        assertTrue("then they follow again: ${distance(1)}", abs(distance(1)) < 0.01f)
    }

    @Test fun tappingALinePlaysFromThere() {
        show(song)
        rule.onNodeWithText("line number 2").performClick()
        assertEquals(listOf(8000L), seeks)
        rule.waitForIdle()
        assertTrue(abs(distance(2)) < 0.01f)
    }

    /** Words fill with color in the direction they are read. */
    private fun coral(): IntRange? {
        val pixels: PixelMap = rule.onNodeWithTag("screen").captureToImage().toPixelMap()
        val columns = (0 until pixels.width).filter { x ->
            (0 until pixels.height).any { y -> pixels[x, y].let { it.red > 0.8f && it.green < 0.55f && it.blue < 0.5f } }
        }
        return if (columns.isEmpty()) null else columns.first()..columns.last()
    }

    private fun fills(text: String, fromRight: Boolean) {
        show(Lrc.parse(text))
        val width = rule.onNodeWithTag("screen").fetchSemanticsNode().size.width
        assertEquals(null, coral())
        position.longValue = 2000
        rule.waitForIdle()
        val half = coral()!!
        position.longValue = 2999
        rule.waitForIdle()
        val all = coral()!!
        assertTrue("$half $all", all.last - all.first > (half.last - half.first) * 1.4)
        if (fromRight) assertTrue("$half of $width", half.last > width * 0.8 && abs(half.last - all.last) < 4)
        else assertTrue("$half of $width", half.first < width * 0.2 && abs(half.first - all.first) < 4)
    }

    @Test fun latinWordsFillFromTheLeft() = fills("[00:01.00]<00:01.00>paper <00:02.00>moons<00:03.00>", fromRight = false)
    @Test fun arabicWordsFillFromTheRight() = fills("[00:01.00]<00:01.00>أقمار <00:02.00>الورق<00:03.00>", fromRight = true)

    @Test fun plainLyricsAreAllReadable() {
        show(Lrc.parse("First\n\nSecond"))
        rule.onNodeWithText("Second").assertExists()
        rule.onNodeWithText("First").performClick()
        assertEquals("there is no time to jump to", emptyList<Long>(), seeks)
    }
}
