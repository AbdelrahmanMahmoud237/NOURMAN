// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.near.Card
import io.github.abdelrahmanmahmoud237.nourman.near.NearState
import io.github.abdelrahmanmahmoud237.nourman.near.Notice
import io.github.abdelrahmanmahmoud237.nourman.near.Parcel
import io.github.abdelrahmanmahmoud237.nourman.near.Phone
import io.github.abdelrahmanmahmoud237.nourman.near.Question
import io.github.abdelrahmanmahmoud237.nourman.near.R as NearR
import io.github.abdelrahmanmahmoud237.nourman.near.RadioState
import io.github.abdelrahmanmahmoud237.nourman.near.Together
import io.github.abdelrahmanmahmoud237.nourman.near.Transfer
import io.github.abdelrahmanmahmoud237.nourman.near.Tray
import io.github.abdelrahmanmahmoud237.nourman.player.Output
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import io.github.abdelrahmanmahmoud237.nourman.player.Place
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** All states of the pages about other phones, also those that are hard to come by. Each has to fit every kind of screen. */
@RunWith(AndroidJUnit4::class)
class NearPagesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val covers = drawnCovers(context)
    private var form by mutableStateOf(Form.USUAL)
    private var state by mutableStateOf(NearState())
    private var canSearch by mutableStateOf(true)

    private val on = RadioState(RadioState.Power.ON)
    /** Longer ones are cut before they get here. */
    private val longName = "The old phone from the kitc…"
    private val phones = listOf(Phone("1", "Galaxy A54", signal = -52), Phone("2", longName, signal = -70), Phone("3", null, signal = -84), Phone("4", "Mum’s phone", known = true))
    private val linked = NearState(on, peer = longName)
    private val parcels = List(12) { Parcel("$it.mp3", 6_000_000, "h$it", if (it == 4) "A song whose name is much too long for one line on any phone" else "Song $it", "Artist", null) }
    private val song = Card("h", 1, 0, "A song whose name is much too long for one line on any phone", "Artist", null, 1000)
    private val music = PlayerState(count = 24, currentIndex = 0, current = QueueItem(1, 1, "Song", "Artist", "a", 200_000), isPlaying = true, showPlay = false)
    private val buds = Output("buds", Place.BLUETOOTH, "Earbuds", on = true, trimMs = 60, inStep = true)

    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)
    private fun count(id: Int, count: Int, vararg values: Any) = context.resources.getQuantityString(id, count, *values)

    private fun show(content: @Composable () -> Unit) = rule.setContent {
        Formed(form) { CompositionLocalProvider(LocalCovers provides covers) { NourTheme { content() } } }
    }

    /** Waits for a text. On small screens it may lie further down. */
    private fun show(sign: String, where: String) = rule.waitUntil("$sign on $where", 10_000) {
        val text = hasText(sign, substring = true)
        val lists = rule.onAllNodes(hasScrollToNodeAction())
        rule.onAllNodes(text).fetchSemanticsNodes().isNotEmpty() || lists.fetchSemanticsNodes().indices.any { runCatching { lists[it].performScrollToNode(text) }.isSuccess }
    }

    /** Each state with a text that must be on its page. */
    private fun look(states: Map<String, Pair<NearState, String>>) {
        for ((name, value) in states) {
            state = value.first
            for (now in Form.entries) {
                form = now
                show(value.second, "$name in $now")
                rule.audit("$name in $now", rule.densityOf(now))
                rule.picture("near_state-$name-${now.ordinal}-${now.name.lowercase()}")
            }
        }
    }

    private fun page() = show {
        val sheet = rememberSheetState()
        LaunchedEffect(Unit) { sheet.open() }
        NearPage(state, Me("Redmi Note 14", canSearch, emptyList()), listOf(buds), music, sheet, NearWays({ emptyList() }, {}, {}, {}, {}), { _, _ -> }) {}
    }

    @Test fun beforeAConnection() {
        page()
        look(mapOf(
            "none" to (NearState(RadioState(RadioState.Power.NONE)) to text(R.string.near_none)),
            "denied" to (NearState(RadioState(RadioState.Power.DENIED)) to text(R.string.near_denied)),
            "off" to (NearState(RadioState(RadioState.Power.OFF)) to text(R.string.near_off)),
            "searching" to (NearState(on.copy(searching = true, phones = phones)) to text(R.string.near_searching)),
            "visible" to (NearState(on.copy(visible = true)) to text(R.string.near_visible, "Redmi Note 14")),
            "calling" to (NearState(on.copy(phones = phones), calling = phones[1]) to text(R.string.near_calling, longName)),
        ))
        // Before Android 12 the app does not look for phones itself.
        canSearch = false
        look(mapOf("old" to (NearState(on.copy(phones = phones.takeLast(1))) to text(R.string.near_settings))))
    }

    @Test fun whileConnected() {
        page()
        val sending = Transfer(1, true, Transfer.Stage.RUNNING, parcels, finished = 4, bytes = 27_000_000, bytesPerSecond = 210_000, art = "a")
        look(mapOf(
            "linked" to (linked to text(R.string.near_play)),
            "tray" to (linked.copy(tray = Tray(1200, 7_200_000_000, listOf("a", "b", "c"), listOf(1))) to count(R.plurals.near_tray, 1200, 1200)),
            "sending" to (linked.copy(sending = sending) to text(NearR.string.near_sending, 5, 12)),
            "stopped" to (linked.copy(sending = sending.copy(stage = Transfer.Stage.STOPPED)) to text(R.string.near_rest)),
            "failed" to (linked.copy(receiving = Transfer(2, false, Transfer.Stage.DONE, parcels, here = 2, finished = 11, failed = 1)) to count(R.plurals.near_failed, 1, 1)),
            "missing" to (linked.copy(together = Together(false, Phase.MISSING, missing = listOf(song, song.copy(title = "Another")))) to count(R.plurals.near_get, 2)),
            "away" to (linked.copy(together = Together(false, Phase.AWAY)) to text(R.string.near_away_here)),
            "in_step" to (linked.copy(together = Together(true, Phase.IN_STEP, 3.2)) to text(R.string.near_in_step)),
        ))
    }

    @Test fun questions() {
        show {
            val sheet = rememberSheetState()
            Box(Modifier.fillMaxSize().nightSky(0.dp, 0f)) { Questions(state, null, sheet, true) {} }
        }
        fun songs(room: Long) = Question.Songs(1, parcels.withIndex().associate { it.index to it.value }, 3, room)
        look(mapOf(
            "asks_join" to (linked.copy(question = Question.Join(song, 1)) to text(R.string.near_no)),
            "asks_songs" to (linked.copy(question = songs(12_000_000_000)) to count(R.plurals.near_take, 12)),
            "asks_too_much" to (linked.copy(question = songs(12_000_000)) to text(R.string.near_no_room)),
            "asks_wants" to (linked.copy(question = Question.Wants(listOf(song, song))) to count(R.plurals.near_give, 2)),
        ))
    }

    @Test fun strips() {
        val states = listOf(
            linked.copy(together = Together(true)), linked.copy(together = Together(true, Phase.IN_STEP, 3.2)), linked.copy(together = Together(false, Phase.PAUSED)),
            linked.copy(together = Together(false, Phase.MISSING, missing = listOf(song))), linked.copy(together = Together(false, Phase.AWAY)), NearState(on, lost = longName),
        )
        show {
            Column(Modifier.fillMaxSize().nightSky(0.dp, 0f).verticalScroll(rememberScrollState())) {
                for (state in states) TogetherStrip(remember { mutableStateOf(state) }, {}) {}
                NearNotice(Notice(Notice.What.NO_ANSWER, longName)) {}
            }
        }
        look(mapOf("strips" to (linked to text(R.string.near_misses_here))))
    }
}
