// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.Context
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Field
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Rule
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.Test as Check
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.near.FakeMemory
import io.github.abdelrahmanmahmoud237.nourman.near.FakeShelf
import io.github.abdelrahmanmahmoud237.nourman.near.Near
import io.github.abdelrahmanmahmoud237.nourman.near.Street
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before

/** The whole app with music in it, for tests that walk through it. Its player is the real one. Only the radio to other phones is made up. */
abstract class WholeApp {
    @get:org.junit.Rule val rule = createAndroidComposeRule<ComponentActivity>()
    internal val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    internal val app = context.applicationContext as TestApp
    internal val library = Library(context)
    internal val host = Host(context, library)
    private val settings = app.playerSettings
    private val scope = CoroutineScope(Dispatchers.Main)
    internal val street = Street()
    internal val shelf = FakeShelf()
    internal lateinit var near: Near
    internal lateinit var model: LibraryViewModel
    internal lateinit var connection: PlayerConnection
    private lateinit var words: LyricsViewModel
    private var form by mutableStateOf(Form.USUAL)
    internal var keyboard by mutableStateOf(false)
    internal var arrival by mutableStateOf<Arrival?>(null)
    internal var moonrise by mutableStateOf<Moonrise?>(null)

    /** For tests that need other files than the rest. */
    internal open fun prepare(db: SQLiteConnection) = Unit

    @Before fun fill() {
        runBlocking { library.playlists.first().forEach { library.deletePlaylist(it.id) } }
        val sound = silence(context)
        fillShelves(context) { db ->
            db.execSQL("UPDATE files SET uri = '$sound'")
            db.execSQL("UPDATE tracks SET durationMs = 60000, year = 1970 + id, favorite = id % 4 = 0, plays = id")
            db.execSQL("UPDATE tracks SET title = 'A song whose name is much too long for one line on any phone' WHERE id = 7")
            db.execSQL("DELETE FROM song_search")
            db.execSQL("INSERT INTO song_search (rowid, title, artist, album) SELECT t.id, t.title, 'Artist', a.name FROM tracks t JOIN albums a ON a.id = t.albumId")
            db.execSQL("UPDATE files SET missing = 1 WHERE id = 5")
            db.execSQL("UPDATE files SET problem = 'DRM' WHERE id = 4")
            prepare(db)
        }
        runBlocking {
            val folder = library.createPlaylist("Out and about", PlaylistKind.FOLDER, null)
            library.addToPlaylist(library.createPlaylist("Long drives", PlaylistKind.SONGS, folder), (6L..30).toList())
            library.addToPlaylist(library.createPlaylist("Rain", PlaylistKind.SONGS, null), (7L..18).toList())
            library.createPlaylist("Lively and not heard for long", PlaylistKind.SMART, null, Rules(rules = listOf(Rule(Field.ENERGY, Check.AT_LEAST, "40"))))
            library.saveLyrics(7, Lrc.parse((0..20).joinToString("\n") { "[00:%02d.00]Line $it of the song, ${if (it % 3 == 0) "longer than the others so that it needs two lines" else "short"}".format(it * 2) }))
            library.addDefaultVibes()
        }
        // A run that was cut off may have left its look behind.
        host.appearance.update { Custom() }
        rule.runOnUiThread {
            model = LibraryViewModel(host, SavedStateHandle())
            words = LyricsViewModel(host)
            near = Near(street.FakeRadio("Here"), NearMusic(context, library), shelf, FakeMemory(), scope, Dispatchers.IO, SystemClock::elapsedRealtimeNanos)
            app.near = near
            connection = PlayerConnection(context, scope)
        }
        // The real keyboard of a small test device would push the page away. How a keyboard covers a page is made up, too: see Formed.
        rule.runOnUiThread { rule.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING) }
        val covers = drawnCovers(context)
        val backup = Backup(context, library, settings, host.appearance)
        rule.setContent { Formed(form, keyboard) { NourmanUi(model, words, connection, covers, settings, host.appearance, backup, arrival, moonrise, near) } }
    }

    @After fun end() {
        host.appearance.update { Custom() }
        rule.runOnUiThread { near.hangUp(); near.hangUp(); app.near = null; app.library = null }
        street.close()
        rule.runOnUiThread { connection.send(PlayerAction.Clear); model.viewModelScope.cancel(); words.viewModelScope.cancel(); connection.release(); scope.cancel() }
        runBlocking { library.listening.clear(); library.playlists.first().forEach { library.deletePlaylist(it.id) }; library.vibes.first().forEach { library.deleteVibe(it.id) } }
    }

    internal fun until(what: String, check: () -> Boolean) = try { rule.waitUntil(10_000, check) } catch (e: Throwable) { throw AssertionError("Never happened: $what", e) }
    internal fun send(action: LibraryAction) = rule.runOnUiThread { model.send(action) }
    internal fun send(action: PlayerAction) = rule.runOnUiThread { connection.send(action) }
    internal fun text(id: Int, vararg values: Any): String = context.getString(id, *values)
    internal fun count(id: Int, count: Int, vararg values: Any): String = context.resources.getQuantityString(id, count, *values)
    internal fun nodes(text: String): SemanticsNodeInteractionCollection = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true))
    internal fun sees(text: String) = nodes(text).fetchSemanticsNodes().isNotEmpty()
    /** What was opened last is also the last in the tree. It may lie further down on its page. */
    internal fun tap(text: String) {
        if (!sees(text) && !scrollTo(text, onlyDown = true)) scrollTo(text, onlyDown = false)
        // It can be there, but below the edge of the screen.
        runCatching { nodes(text).onLast().performScrollTo() }
        nodes(text).onLast().performClick()
        rule.waitForIdle()
    }
    /** The list that was opened last is the last in the tree. With [onlyDown], those that turn pages stay where they are. */
    private fun scrollTo(text: String, onlyDown: Boolean): Boolean {
        val lists = rule.onAllNodes(if (onlyDown) hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) else hasScrollToNodeAction())
        return lists.fetchSemanticsNodes().indices.reversed().any { runCatching { lists[it].performScrollToNode(hasText(text, substring = true)) }.isSuccess }
    }
    /** Waits for [sign]. On a small screen, or with large text, it may lie further down on its page. */
    private fun find(sign: String, what: String) {
        rule.waitForIdle()
        if (runCatching { rule.waitUntil(2_000) { sees(sign) } }.isFailure) until(what) { sees(sign) || scrollTo(sign, onlyDown = true) }
    }

    /** Looks at the page in every form, once [sign] can be seen. */
    internal fun look(name: String, sign: String) {
        for (now in Form.entries) {
            form = now
            find(sign, "$sign on $name in $now")
            rule.audit("$name in $now", rule.densityOf(now))
            rule.picture("page-$name-${now.ordinal}-${now.name.lowercase()}")
        }
        form = Form.USUAL
        rule.waitForIdle()
    }

    /** The same for one form only. */
    internal fun see(name: String, sign: String) {
        find(sign, "$sign on $name")
        rule.audit(name, rule.densityOf(Form.USUAL))
        rule.picture("page-$name")
    }

    /** Plays the second of many songs and stops in the middle of it. */
    internal fun play() {
        send(PlayerAction.PlaySongs(runBlocking { library.songsById((6L..40).toList()).filterNotNull() }, 1))
        until("the song plays") { connection.state.value.isPlaying }
        rule.runOnUiThread { connection.send(PlayerAction.SeekTo(24_000)); connection.send(PlayerAction.PlayPause) }
        until("the song pauses") { !connection.state.value.isPlaying }
    }
}
