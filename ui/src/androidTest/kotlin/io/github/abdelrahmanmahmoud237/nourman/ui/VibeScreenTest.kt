// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Field
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import io.github.abdelrahmanmahmoud237.nourman.library.Order
import io.github.abdelrahmanmahmoud237.nourman.library.Rule
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort
import io.github.abdelrahmanmahmoud237.nourman.library.Test as Check
import io.github.abdelrahmanmahmoud237.nourman.library.Vibe
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Vibes from the finger down to the database and back. */
@RunWith(AndroidJUnit4::class)
class VibeScreenTest {
    @get:org.junit.Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library(context)
    private lateinit var model: LibraryViewModel
    private lateinit var connection: PlayerConnection
    private val scope = CoroutineScope(Dispatchers.Main)

    private inner class Host(base: Context) : Application(), LibraryHost, AppearanceHost {
        init { attachBaseContext(base) }
        override val library = this@VibeScreenTest.library
        override val appearance by lazy { Appearance(context, library) }
    }

    /** Songs A to E with an energy of 10, 30, 50, 70 and 90. E was not heard yet. */
    @Before fun fill() {
        runBlocking { library.vibes.first().forEach { library.deleteVibe(it.id) } }
        BundledSQLiteDriver().open(context.getDatabasePath("library.db").path).use { db ->
            db.execSQL("PRAGMA busy_timeout = 5000")
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("DELETE FROM files")
            "ABCDE".forEachIndexed { i, name ->
                db.execSQL(
                    "INSERT INTO files (id, location, uri, name, folder, size, modified, hash, missing, art, coverModified) VALUES " +
                        "(${i + 1}, 'primary:Music/$name.mp3', 'file:///none/$name.mp3', '$name.mp3', 'Music', 1, 1, '', 0, 0, 0)",
                )
                db.execSQL(
                    "INSERT INTO tracks (fileId, segment, startMs, title, titleKey, artistKey, durationMs, codec, lossless, sampleRate, channels, " +
                        "bits, bitrate, available, added, plays, favorite) VALUES (${i + 1}, 0, 0, 'Song $name', 'song ${name.lowercaseChar()}', '', " +
                        "60000, 'mp3', 0, 44100, 2, 0, 128, 1, 1, $i, 0)",
                )
                if (name != 'E') db.execSQL(
                    "INSERT INTO analysis (trackId, hash, version, tempo, energy, loudness, brightness, dynamics) " +
                        "SELECT id, '', 1, ${if (name == 'A') "NULL" else "${80 + 20 * i}"}, ${10 + 20 * i}, -14, 50, 8 FROM tracks WHERE title = 'Song $name'",
                )
            }
        }
        rule.runOnUiThread {
            model = LibraryViewModel(Host(context), SavedStateHandle())
            connection = PlayerConnection(context, scope)
            model.send(LibraryAction.OpenTab(Tab.SONGS))
        }
        rule.setContent {
            CompositionLocalProvider(LocalCovers provides Covers(context) { null }) {
                Keyless { NourTheme {
                    val state by connection.state.collectAsState()
                    LibraryScreen(model, connection, state, {}, {}, {})
                    Drawer(model, rememberSheetState(), onTop = true)
                } }
            }
        }
        until("the songs are there") { rule.onAllNodesWithText("Song A").fetchSemanticsNodes().isNotEmpty() }
    }

    @After fun end() {
        if (::model.isInitialized) rule.runOnUiThread { model.viewModelScope.cancel(); connection.release(); scope.cancel() }
        runBlocking { library.vibes.first().forEach { library.deleteVibe(it.id) } }
    }

    private fun until(what: String, check: () -> Boolean) = try { rule.waitUntil(10_000, check) } catch (e: Throwable) { throw AssertionError("Never happened: $what", e) }
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)
    private fun shown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun vibe(name: String): Vibe? = runBlocking { library.vibes.first().find { it.name == name } }
    private fun songs(name: String) = runBlocking {
        library.songList(Scope.In(GroupKind.VIBE, vibe(name)!!.id.toString()), listOf(Order(SongSort.TITLE))).joinToString("") { it.title.takeLast(1) }
    }
    private fun tap(name: String) { rule.onAllNodesWithText(name)[0].performClick(); rule.waitForIdle() }
    /** What was opened last is also the last in the tree. */
    private fun scrollTo(name: String) { rule.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText(name)); rule.waitForIdle() }
    private fun send(action: LibraryAction) { rule.runOnUiThread { model.send(action) }; rule.waitForIdle() }
    private val calm = Rules(rules = listOf(Rule(Field.ENERGY, Check.AT_MOST, "30")))

    @Test fun aNewVibeFindsItsSongs() {
        send(LibraryAction.OpenTab(Tab.VIBES))
        until("the count is there") { shown(text(R.string.heard, 4, 5)) }
        scrollTo(text(R.string.new_vibe))
        tap(text(R.string.new_vibe))
        rule.onNode(hasSetTextAction()).performTextInput("Calm")
        // The rule begins with an energy of at least 50.
        scrollTo(text(R.string.test_at_least))
        tap(text(R.string.test_at_least))
        tap(text(R.string.test_at_most))
        rule.onNodeWithContentDescription(text(R.string.less_of, text(R.string.test_at_most))).performClick()
        scrollTo(text(R.string.save))
        until("the songs are counted") { shown(context.resources.getQuantityString(R.plurals.songs_fit, 2, 2)) }
        tap(text(R.string.save))
        until("it was made") { vibe("Calm") != null }
        assertEquals("49", vibe("Calm")!!.rules.rules.single().value)
        assertEquals("AB", songs("Calm"))
        // The list may still be empty, or the vibe below the edge of a small screen.
        until("listed") { model.state.value.panel == null && runCatching { scrollTo("Calm") }.isSuccess }
        tap("Calm")
        until("opened") { shown("Song A") && !shown("Song C") }

        // Another name shows at once, and deleting asks first.
        rule.onNodeWithContentDescription(text(R.string.edit_vibe)).performClick()
        until("the editor is there") { model.state.value.panel == Panel.RULES }
        scrollTo(text(R.string.delete))
        tap(text(R.string.delete))
        until("it asks") { shown(text(R.string.delete_vibe, "Calm")) }
        assertNotNull(vibe("Calm"))
        tap(text(R.string.delete))
        until("gone") { vibe("Calm") == null && model.state.value.opened == null }
    }

    @Test fun theUserDecidesOverTheRules() {
        runBlocking { library.saveVibe(null, "Calm", calm) }
        assertEquals("AB", songs("Calm"))
        rule.onNodeWithText("Song C").performTouchInput { longClick() }
        tap("Song D")
        rule.onNodeWithContentDescription(text(R.string.add_to_playlist)).performClick()
        until("the vibes are offered") { shown(text(R.string.tab_vibes)) }
        tap(text(R.string.tab_vibes))
        until("Calm is offered") { shown(text(R.string.always)) }
        tap(text(R.string.always))
        until("both belong to it") { songs("Calm") == "ABCD" }

        val a = runBlocking { library.songList(Scope.All, listOf(Order(SongSort.TITLE))) }.first()
        send(LibraryAction.ShowVibes(listOf(a.id)))
        until("the estimates are there") { shown(text(R.string.of_100, 10, 100)) && shown(text(R.string.no_beat)) }
        scrollTo(text(R.string.never))
        tap(text(R.string.never))
        until("A is out") { songs("Calm") == "BCD" }
        tap(text(R.string.by_rules))
        until("A is back") { songs("Calm") == "ABCD" }
        send(LibraryAction.Back)
        assertNull(model.state.value.panel)
        assertTrue(model.state.value.adding.isEmpty())
    }
}
