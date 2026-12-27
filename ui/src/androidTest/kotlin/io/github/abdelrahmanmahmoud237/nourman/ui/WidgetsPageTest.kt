// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Where widgets are chosen, and where they lead. */
@RunWith(AndroidJUnit4::class)
class WidgetsPageTest {
    @get:Rule val rule = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library(context)
    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var model: LibraryViewModel
    private lateinit var connection: PlayerConnection
    private var form by mutableStateOf(Form.USUAL)

    @Before fun fill() {
        runBlocking { library.playlists.first() } // makes the database
        fillSongs(context) { db ->
            for (table in listOf("playlists", "recents")) db.execSQL("DELETE FROM $table")
            db.execSQL("INSERT OR REPLACE INTO albums (id, name, nameKey, `key`) VALUES (1, 'Halo', 'halo', 'halo|')")
            db.execSQL("UPDATE tracks SET albumId = 1")
        }
        rule.runOnUiThread {
            model = LibraryViewModel(Host(context, library), SavedStateHandle())
            connection = PlayerConnection(context, scope)
        }
    }

    @After fun end() = rule.runOnUiThread { model.viewModelScope.cancel(); connection.release(); scope.cancel() }

    private fun until(what: String, check: () -> Boolean) = try { rule.waitUntil(10_000, check) } catch (e: Throwable) { throw AssertionError("Never happened: $what", e) }
    private fun send(action: LibraryAction) = rule.runOnUiThread { model.send(action) }

    @Test fun thePageFitsEveryScreen() {
        rule.setContent {
            CompositionLocalProvider(LocalCovers provides remember { drawnCovers(context) }) {
                Formed(form) { key(form) { NourTheme {
                    val state by connection.state.collectAsState()
                    LibraryScreen(model, connection, state, {}, {}, {})
                } } }
            }
        }
        send(LibraryAction.OpenScreen(Screen.WIDGETS))
        for (now in Form.entries) {
            form = now
            until("the page in $now") { rule.onAllNodesWithText(context.getString(R.string.widget_player)).fetchSemanticsNodes().isNotEmpty() }
            for (kind in WidgetKind.entries) {
                rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(context.getString(kind.label)))
                rule.audit("$kind in $now", rule.densityOf(now))
                Thread.sleep(300) // for the widget itself, which comes from another thread
                rule.waitForIdle()
                rule.picture("widgets-${now.name.lowercase()}-${kind.ordinal}")
            }
        }
    }

    @Test fun widgetsLeadToWhatTheyShow() {
        runBlocking {
            val playlist = library.createPlaylist("Evening", PlaylistKind.SONGS, null)
            library.notePlayed(Scope.In(GroupKind.ALBUM, "1"))
            library.notePlayed(Scope.Playlist(playlist))
            library.notePlayed(Scope.Favorites)
        }
        val recents = runBlocking { library.recents(5).first { it.size == 3 } }
        // Something else is open: a search in a list below "More".
        send(LibraryAction.OpenScreen(Screen.MORE))
        send(LibraryAction.OpenTab(Tab.GENRES))
        send(LibraryAction.Search("x"))
        fun leadsTo(id: String, where: (Place) -> Boolean) {
            send(LibraryAction.OpenList(id))
            until("$id is open, not ${model.state.value.trail}") { model.state.value.trail.lastOrNull()?.let(where) == true }
            assertEquals("", model.state.value.search)
        }
        for (recent in recents) leadsTo(recent.id) { place ->
            when (place) {
                is Place.OfGroup -> recent.group?.key == place.group.key
                is Place.OfPlaylist -> recent.playlist?.id == place.playlist.id
                is Place.OfTab -> recent.tab == place.tab
                else -> false
            }
        }
        leadsTo("tab:LISTENING") { it is Place.OfTab && it.tab == Tab.LISTENING }
        leadsTo("screen:SEARCH") { it is Place.OfScreen && it.screen == Screen.SEARCH }
        send(LibraryAction.OpenList("tab:HOME"))
        until("home") { model.state.value.run { trail.isEmpty() && tab == Tab.HOME } }
        // A list that was deleted since then does nothing.
        send(LibraryAction.OpenList("playlist:99999"))
        rule.waitForIdle()
        assertEquals(Tab.HOME, model.state.value.tab)
    }
}
