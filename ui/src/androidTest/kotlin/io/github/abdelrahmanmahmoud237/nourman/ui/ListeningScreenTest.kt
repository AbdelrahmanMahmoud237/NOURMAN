// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The page about the listening history, with a year and a half of it. */
@RunWith(AndroidJUnit4::class)
class ListeningScreenTest {
    @get:org.junit.Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library(context)
    private lateinit var model: LibraryViewModel
    private lateinit var connection: PlayerConnection
    private val scope = CoroutineScope(Dispatchers.Main)
    private val words = Words(context, context.resources.configuration.locales[0])
    private val today = LocalDate.now()

    /** Song A was heard for 90 minutes today and for one minute on each of the 500 days before, and song B on every third of them. */
    @Before fun fill() {
        runBlocking { library.playlists.first() } // makes the database
        fillSongs(context) { db ->
            db.execSQL("INSERT OR REPLACE INTO artists (id, name, `key`) VALUES (1, 'Ada', 'ada'), (2, 'Bo', 'bo')")
            db.execSQL("INSERT OR REPLACE INTO albums (id, name, nameKey, `key`) VALUES (1, 'Low Orbit', 'low orbit', 'low orbit|ada')")
            db.execSQL("INSERT OR REPLACE INTO genres (id, name, `key`) VALUES (1, 'Ambient', 'ambient')")
            db.execSQL("INSERT INTO track_artists (trackId, artistId) VALUES (1, 1), (2, 2)")
            db.execSQL("INSERT INTO track_genres (trackId, genreId) VALUES (1, 1), (2, 1)")
            db.execSQL("UPDATE tracks SET albumId = 1 WHERE id = 1")
            db.execSQL("INSERT INTO analysis (trackId, hash, version, tempo, energy) VALUES (1, '', 1, 96, 71), (2, '', 1, NULL, 20)")
            for (back in 0L..500L) {
                val start = today.minusDays(back).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
                db.execSQL("INSERT INTO listens (startedAt, trackId, zone, heardMs, counted) VALUES ($start, 1, 0, ${if (back == 0L) 90 * 60_000 else 60_000}, 1)")
                if (back % 3 == 1L) db.execSQL("INSERT INTO listens (startedAt, trackId, zone, heardMs, counted) VALUES (${start + 5}, 2, 0, 1, 0)")
            }
        }
        rule.runOnUiThread {
            model = LibraryViewModel(Host(context, library), SavedStateHandle())
            connection = PlayerConnection(context, scope)
            model.send(LibraryAction.OpenTab(Tab.LISTENING))
        }
        rule.setContent {
            CompositionLocalProvider(LocalCovers provides Covers(context) { null }) {
                NourTheme {
                    val state by connection.state.collectAsState()
                    LibraryScreen(model, connection, state, {}, {}, {})
                }
            }
        }
        until("the week is there") { there(text(R.string.figure_plays)) }
    }

    @After fun end() {
        if (::model.isInitialized) rule.runOnUiThread { model.viewModelScope.cancel(); connection.release(); scope.cancel() }
        runBlocking { library.listening.clear(); library.listening.setOn(true) }
    }

    private fun until(what: String, check: () -> Boolean) = try { rule.waitUntil(10_000, check) } catch (e: Throwable) { throw AssertionError("Never happened: $what", e) }
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)
    private fun there(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun list() = rule.onAllNodes(hasScrollToNodeAction()).onFirst()
    private fun tap(id: Int) { rule.onNodeWithText(text(id)).performClick(); rule.waitForIdle() }

    @Test fun everyPartIsAccessible() {
        for (stretch in Stretch.entries) {
            list().performScrollToIndex(0)
            tap(stretch.label)
            until("$stretch is there") { stretch == Stretch.ALWAYS || rule.onAllNodesWithContentDescription(text(R.string.period_before)).fetchSemanticsNodes().isNotEmpty() }
            rule.audit("$stretch")
            for (part in listOf(R.string.when_listened, R.string.top_songs, R.string.top_artists, R.string.top_albums, R.string.top_genres, R.string.mood, R.string.in_a_row, R.string.delete_history)) {
                list().performScrollToNode(hasText(text(part)))
                rule.audit("$stretch, ${text(part)}")
            }
        }
        rule.runOnUiThread { model.send(LibraryAction.OpenScreen(Screen.HISTORY)) }
        until("the history is there") { there(text(R.string.yesterday)) }
        rule.audit("history")
    }

    @Test fun aDayTellsItsOwnTime() {
        val day = text(R.string.value_of, words.day(today), words.duration(90 * 60_000, true))
        val period = Period.of(Stretch.WEEK, today, weekStart(words.locale))
        val week = 89 + period.first.until(today).days + 1L // in minutes
        assertTrue("the whole week", there(words.duration(week * 60_000, true)))
        rule.onNodeWithContentDescription(day).performClick()
        until("the day") { there(words.duration(90 * 60_000, true)) }
        rule.onNodeWithContentDescription(day).performClick()
        until("the week again") { there(words.duration(week * 60_000, true)) }
        // One week back, with the finger and with the button.
        val before = words.duration(7 * 60_000, true)
        rule.onNodeWithContentDescription(day).performTouchInput { swipeRight(centerX, centerX + 4 * width) }
        until("the week before") { there(before) }
        rule.onNodeWithContentDescription(text(R.string.period_after)).performClick()
        until("back at this week") { there(words.duration(week * 60_000, true)) }
        rule.onNodeWithContentDescription(text(R.string.period_before)).performClick()
        until("the week before again") { there(before) }
    }

    @Test fun historyCanBeSwitchedOffAndDeleted() {
        list().performScrollToNode(hasText(text(R.string.delete_history)))
        rule.onNodeWithText(text(R.string.on)).performClick()
        until("it is off") { runBlocking { !library.listening.on.first() } }
        val plays = runBlocking { library.songList(Scope.All, emptyList()).associate { it.id to it.plays } }
        tap(R.string.delete_history)
        assertTrue("asks first", there(text(R.string.delete_history_ask)))
        assertEquals(today.minusDays(500).toEpochDay(), runBlocking { library.listening.firstDay.first() })
        tap(R.string.cancel)
        tap(R.string.delete_history)
        tap(R.string.delete_history)
        until("it is gone") { there(text(R.string.nothing_heard_yet)) }
        rule.audit("empty")
        assertEquals("the numbers of plays stay", plays, runBlocking { library.songList(Scope.All, emptyList()).associate { it.id to it.plays } })
    }
}
