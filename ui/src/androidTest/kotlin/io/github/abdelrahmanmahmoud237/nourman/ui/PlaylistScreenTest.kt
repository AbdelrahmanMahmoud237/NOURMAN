// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import io.github.abdelrahmanmahmoud237.nourman.library.Playlist
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Rule
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.Test as Check
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import java.io.File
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

/** Playlists from the finger down to the database and back. */
@RunWith(AndroidJUnit4::class)
class PlaylistScreenTest {
    @get:org.junit.Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library(context)
    private lateinit var model: LibraryViewModel
    private lateinit var connection: PlayerConnection
    private val scope = CoroutineScope(Dispatchers.Main)

    private inner class Host(base: Context) : Application(), LibraryHost, AppearanceHost {
        init { attachBaseContext(base) }
        override val library = this@PlaylistScreenTest.library
        override val appearance by lazy { Appearance(context, library) }
    }

    /** Songs A to E, written into its database, because real files would need a permission. */
    @Before fun fill() {
        runBlocking { library.playlists.first().forEach { library.deletePlaylist(it.id) } }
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
            }
        }
        rule.runOnUiThread {
            model = LibraryViewModel(Host(context), SavedStateHandle())
            connection = PlayerConnection(context, scope)
        }
        rule.setContent {
            CompositionLocalProvider(LocalCovers provides Covers(context) { null }) {
                NourTheme {
                    val state by connection.state.collectAsState()
                    LibraryScreen(model, connection, state, {}, {}, {})
                    Drawer(model, rememberSheetState())
                }
            }
        }
        until("the songs are there") { rule.onAllNodesWithText("Song A").fetchSemanticsNodes().isNotEmpty() }
    }

    @After fun end() {
        if (::model.isInitialized) rule.runOnUiThread { model.viewModelScope.cancel(); connection.release(); scope.cancel() }
        runBlocking { library.playlists.first().forEach { library.deletePlaylist(it.id) } }
    }

    private fun until(what: String, check: () -> Boolean) = try { rule.waitUntil(10_000, check) } catch (e: Throwable) { throw AssertionError("Never happened: $what", e) }
    private fun text(id: Int) = context.getString(id)
    private fun playlist(name: String): Playlist? = runBlocking { library.playlists.first().find { it.name == name } }
    private fun songs(name: String) = runBlocking { library.playlistSongs(playlist(name)!!.id).joinToString("") { it.title.takeLast(1) } }
    private fun tap(name: String) { rule.onAllNodesWithText(name)[0].performClick(); rule.waitForIdle() }
    /** What was opened last is also the last in the tree. */
    private fun scrollTo(name: String) = rule.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText(name))
    private fun send(action: LibraryAction) { rule.runOnUiThread { model.send(action) }; rule.waitForIdle() }

    private fun make(name: String, songs: String): Long = runBlocking {
        val id = library.createPlaylist(name, PlaylistKind.SONGS, null)
        val all = library.songList(io.github.abdelrahmanmahmoud237.nourman.library.Scope.All, emptyList())
        library.addToPlaylist(id, songs.map { letter -> all.first { it.title.endsWith(letter) }.id })
        id
    }

    @Test fun selectedSongsGoIntoANewPlaylist() {
        rule.onNodeWithText("Song B").performTouchInput { longClick() }
        tap("Song C")
        rule.onNodeWithContentDescription(text(R.string.add_to_playlist)).performClick()
        until("the playlists are shown") { rule.onAllNodesWithText(text(R.string.new_playlist)).fetchSemanticsNodes().isNotEmpty() }
        tap(text(R.string.new_playlist))
        rule.onNode(hasSetTextAction()).performTextInput("Evening")
        tap(text(R.string.save))
        until("it was made") { playlist("Evening")?.songs == 2 }
        assertEquals("BC", songs("Evening"))
        until("told") { model.state.value.notice == ListNotice.Added(2, "Evening") }
        assertTrue(model.state.value.selected.isEmpty() && model.state.value.panel == null)
    }

    @Test fun everyListAndPanelIsAccessible() {
        rule.audit("songs")
        rule.onNodeWithText("Song B").performTouchInput { longClick() }
        rule.audit("selected songs")
        send(LibraryAction.ClearSelection)
        for (panel in listOf(Panel.SORT, Panel.NEW, Panel.ADD_TO, Panel.VIBES)) {
            send(LibraryAction.Show(panel))
            rule.audit("panel $panel")
        }
        send(LibraryAction.ClosePanel)
        for (screen in Screen.entries) {
            send(LibraryAction.OpenScreen(screen))
            rule.audit("screen $screen")
            send(LibraryAction.Back)
        }
        send(LibraryAction.StartDraft(Draft(PlaylistKind.SMART, name = "x", rules = Rules(rules = listOf(Rule(Field.TITLE, Check.CONTAINS, "a"), Rule(Field.PLAYS, Check.AT_LEAST, "1"))))))
        rule.audit("rules")
        send(LibraryAction.ClosePanel)
        for (tab in Tab.entries) {
            send(LibraryAction.OpenTab(tab))
            rule.audit("tab $tab")
        }
    }

    @Test fun songsMoveWithFingerAndButtons() {
        make("Mine", "ABCDE")
        send(LibraryAction.OpenTab(Tab.PLAYLISTS))
        until("listed") { rule.onAllNodesWithText("Mine").fetchSemanticsNodes().isNotEmpty() }
        tap("Mine")
        fun handle(name: String) = rule.onNodeWithContentDescription(context.getString(R.string.move_entry, name))
        until("opened") { rule.onAllNodesWithContentDescription(context.getString(R.string.move_entry, "Song A")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        val row = handle("Song B").fetchSemanticsNode().positionInRoot.y - handle("Song A").fetchSemanticsNode().positionInRoot.y
        handle("Song A").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, row * 0.21f), 16) }
            up()
        }
        until("the first song is third") { songs("Mine") == "BCADE" }
        rule.waitForIdle()
        handle("Song C").performClick()
        tap(text(R.string.move_up))
        until("up") { songs("Mine") == "CBADE" }
        tap(text(R.string.move_down))
        until("down again") { songs("Mine") == "BCADE" }
        tap(text(R.string.remove))
        until("removed") { songs("Mine") == "BADE" }
        until("undo is offered") { rule.onAllNodesWithText(text(R.string.undo)).fetchSemanticsNodes().isNotEmpty() }
        tap(text(R.string.undo))
        until("back in its place") { songs("Mine") == "BCADE" }
        // In another order there is nothing to drag.
        send(LibraryAction.SortSongs(io.github.abdelrahmanmahmoud237.nourman.library.SongSort.TITLE))
        until("no handles") { rule.onAllNodesWithText("Song A").fetchSemanticsNodes().isNotEmpty() && runCatching { handle("Song A").fetchSemanticsNode() }.isFailure }
        assertEquals("BCADE", songs("Mine"))
    }

    @Test fun foldersOpenAndCloseStepByStep() {
        send(LibraryAction.OpenTab(Tab.PLAYLISTS))
        send(LibraryAction.StartDraft(Draft(PlaylistKind.FOLDER, name = "Outer")))
        send(LibraryAction.SaveDraft)
        until("made") { rule.onAllNodesWithText("Outer").fetchSemanticsNodes().isNotEmpty() }
        tap("Outer")
        until("opened") { rule.onAllNodesWithContentDescription(text(R.string.new_here)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription(text(R.string.new_here)).performClick()
        tap(text(R.string.new_folder))
        rule.onNode(hasSetTextAction()).performTextInput("Inner")
        tap(text(R.string.save))
        until("inside") { playlist("Inner")?.parentId == playlist("Outer")!!.id }
        until("shown") { rule.onAllNodesWithText("Inner").fetchSemanticsNodes().isNotEmpty() }
        tap("Inner")
        assertEquals(listOf("Outer", "Inner"), model.state.value.trail.map { (it as Place.OfPlaylist).playlist.name })
        // Deleted from elsewhere while it is open.
        runBlocking { library.deletePlaylist(playlist("Inner")!!.id) }
        until("one step back by itself") { model.state.value.trail.map { (it as Place.OfPlaylist).playlist.name } == listOf("Outer") }
        send(LibraryAction.Back)
        assertTrue(model.state.value.trail.isEmpty() && model.state.value.tab == Tab.PLAYLISTS)
        assertEquals("nothing left but leaving", null, model.state.value.back())
    }

    @Test fun smartPlaylistsAreMadeFromRules() {
        send(LibraryAction.OpenTab(Tab.PLAYLISTS))
        send(LibraryAction.StartDraft(Draft(PlaylistKind.SMART, rules = Rules(rules = listOf(Rule(Field.TITLE, Check.CONTAINS))))))
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("Loud")
        // The test of the rule becomes "at least" along with a number field.
        scrollTo(text(R.string.test_contains))
        tap(text(R.string.sort_title))
        scrollTo(text(R.string.sort_plays))
        tap(text(R.string.sort_plays))
        assertEquals(Rule(Field.PLAYS, Check.AT_LEAST), model.state.value.draft!!.rules.rules.single())
        scrollTo(text(R.string.number))
        rule.onNode(hasSetTextAction() and androidx.compose.ui.test.hasContentDescription(text(R.string.number))).performTextInput("3")
        scrollTo(text(R.string.save))
        until("counted") { rule.onAllNodesWithText("2 songs fit").fetchSemanticsNodes().isNotEmpty() }
        tap(text(R.string.save))
        until("made") { playlist("Loud")?.kind == PlaylistKind.SMART }
        assertEquals("DE", songs("Loud").toList().sorted().joinToString(""))
    }

    @Test fun playlistFilesGoOutAndIn() {
        val id = make("Trip", "CAB")
        send(LibraryAction.OpenTab(Tab.PLAYLISTS))
        val file = File(context.cacheDir, "Copy.m3u8").also { it.delete() }
        send(LibraryAction.ExportPlaylist(id, Uri.fromFile(file)))
        until("written") { model.state.value.notice == ListNotice.Exported(true) }
        file.appendText("/somewhere/lost.mp3\n")
        send(LibraryAction.ImportPlaylist(Uri.fromFile(file)))
        until("read") { model.state.value.notice is ListNotice.Imported }
        assertEquals("CAB", songs("Copy"))
        rule.onNodeWithText(text(R.string.show)).performClick()
        rule.onNodeWithText("lost.mp3").assertIsDisplayed()
        send(LibraryAction.ImportPlaylist(Uri.fromFile(File(context.cacheDir, "gone.m3u"))))
        until("cannot be read") { model.state.value.notice == ListNotice.Imported(null) }
    }
}
