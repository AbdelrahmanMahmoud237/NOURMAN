// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.player.Output
import io.github.abdelrahmanmahmoud237.nourman.player.Place
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OutputsPageTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val covers = drawnCovers(context)
    private var form by mutableStateOf(Form.USUAL)
    private val phone = Output("phone", Place.PHONE, null, on = true, inStep = true)
    private val usb = Output("usb", Place.USB, "A DAC", on = false)
    private val buds = Output("buds", Place.BLUETOOTH, "Earbuds", on = false, volume = 80)
    private var all by mutableStateOf(listOf(phone, usb, buds))
    private val sent = mutableListOf<OutputAction>()

    private val music = PlayerState(count = 3, currentIndex = 0, current = QueueItem(1, 1, "Song", "Artist", "a", 200_000), isPlaying = true, showPlay = false)
    private fun text(id: Int) = context.getString(id)

    @Before fun open() = rule.setContent {
        Formed(form) {
            CompositionLocalProvider(LocalCovers provides covers) {
                NourTheme {
                    val sheet = rememberSheetState()
                    LaunchedEffect(Unit) { sheet.open() }
                    OutputsPage(all, music, sheet, {}) { action -> sent += action; all = all.map { it.after(action) } }
                }
            }
        }
    }

    /** What the player would do. */
    private fun Output.after(action: OutputAction) = when (action) {
        is OutputAction.Switch -> if (action.key == key) copy(on = action.on, inStep = action.on) else this
        is OutputAction.SetVolume -> if (action.key == key) copy(volume = action.percent) else this
        is OutputAction.SetTrim -> if (action.key == key) copy(trimMs = action.ms) else this
    }

    /** The line of an output, wherever it lies in the list. */
    private fun row(name: String): SemanticsNodeInteraction {
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(name))
        return rule.onNode(hasText(name) and isToggleable())
    }

    @Test fun fitsEveryScreen() {
        for ((name, outputs) in mapOf(
            "one" to listOf(phone),
            "two" to listOf(phone, usb, buds.copy(on = true, inStep = true, trimMs = 110)),
            "many" to listOf(phone, usb, buds.copy(on = true), Output("tv", Place.SCREEN, "A screen with a name that is much too long for one line", on = false, refused = true), Output("wire", Place.HEADPHONES, null, on = true, inStep = true, trimMs = -200)),
        )) {
            all = outputs
            for (now in Form.entries) {
                form = now
                rule.audit("$name in $now", rule.densityOf(now))
                rule.picture("outputs-$name-${now.ordinal}-${now.name.lowercase()}")
            }
        }
    }

    @Test fun theLastOneStaysOn() {
        assertEquals("the only one cannot be switched off", 0, rule.onAllNodes(hasText(text(R.string.output_phone)) and isToggleable()).fetchSemanticsNodes().size)
        row("Earbuds").assertIsOff().performClick()
        assertEquals(listOf<OutputAction>(OutputAction.Switch("buds", true)), sent)
        row("Earbuds").assertIsOn()
        // Now there is another one, and either of them can go.
        row(text(R.string.output_phone)).assertIsOn().performClick()
        assertEquals(OutputAction.Switch("phone", false), sent.last())
        assertEquals(0, rule.onAllNodes(hasText("Earbuds") and isToggleable()).fetchSemanticsNodes().size)
    }

    @Test fun eachHasItsOwnVolumeAndTiming() {
        assertEquals("nothing to compare it with", 0, rule.onAllNodes(hasContentDescription(text(R.string.timing))).fetchSemanticsNodes().size)
        all = listOf(phone, buds.copy(on = true, inStep = true))
        rule.waitForIdle()
        val canSet = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)
        rule.onAllNodes(hasContentDescription(text(R.string.volume)) and canSet)[0].performSemanticsAction(SemanticsActions.SetProgress) { it(45f) }
        rule.onAllNodes(hasContentDescription(text(R.string.timing)) and canSet)[0].performSemanticsAction(SemanticsActions.SetProgress) { it(-60f) }
        assertEquals(listOf(OutputAction.SetVolume("phone", 45), OutputAction.SetTrim("phone", -60)), sent)
    }

    /** A finger is only as exact as the pixels of the screen, which is at most one step. */
    private fun assertTrim(ms: Int) = assertTrue("$ms: $sent", abs((sent.last() as OutputAction.SetTrim).ms - ms) <= 5)

    /** The picture above the list does the same as the list. */
    @Test fun moonsAnswerAFinger() {
        val density = rule.densityOf(Form.USUAL).density
        val stage = Stage(Size(Stage.WIDTH * density, Stage.HEIGHT * density))
        val orbits = Stage.orbits(3)
        // The picture lies below the bar of Android and the name of the page.
        fun spot(orbit: Int, ms: Int) = stage.at(orbits[orbit], Swing.angle(ms)) + Offset(0f, (24 + 56) * density)
        val page = rule.onNodeWithTag("form", true)

        page.performTouchInput { down(spot(2, 0)); up() }
        rule.waitForIdle()
        assertEquals("a new moon becomes a full one", listOf<OutputAction>(OutputAction.Switch("buds", true)), sent)
        sent.clear()

        page.performTouchInput { down(spot(2, 0)) }
        for (ms in 10..250 step 10) page.performTouchInput { moveTo(spot(2, ms)) }
        page.performTouchInput { up() }
        rule.waitForIdle()
        assertTrue("nothing else happens: $sent", sent.all { it is OutputAction.SetTrim && it.key == "buds" })
        assertTrim(250)
        assertTrue("the sound follows meanwhile: $sent", sent.size > 1)
        sent.clear()

        // From where it stands now, back over the top.
        page.performTouchInput { down(spot(2, 250)) }
        for (ms in 240 downTo -100 step 10) page.performTouchInput { moveTo(spot(2, ms)) }
        page.performTouchInput { up() }
        rule.waitForIdle()
        assertTrim(-100)
        sent.clear()

        page.performTouchInput { down(spot(2, -100)); up() }
        rule.waitForIdle()
        assertEquals(listOf<OutputAction>(OutputAction.Switch("buds", false)), sent)
        sent.clear()

        // The last one that plays stays on, whatever is tapped.
        page.performTouchInput { down(spot(0, 0)); up() }
        rule.waitForIdle()
        assertEquals(emptyList<OutputAction>(), sent)
    }
}
