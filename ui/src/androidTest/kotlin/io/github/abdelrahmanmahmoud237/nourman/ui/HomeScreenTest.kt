// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import java.text.NumberFormat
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

/** The first page with sixty songs that get livelier from one to the next, and what it leads to. */
@RunWith(AndroidJUnit4::class)
class HomeScreenTest {
    @get:org.junit.Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library(context)
    private lateinit var model: LibraryViewModel
    private lateinit var connection: PlayerConnection
    private val scope = CoroutineScope(Dispatchers.Main)
    private val today = LocalDate.now()
    private var form by mutableStateOf(Form.USUAL)

    @Before fun fill() {
        runBlocking { library.playlists.first() } // makes the database
        fillSongs(context) { db ->
            for (table in listOf("playlists", "recents", "track_artists", "track_genres", "analysis")) db.execSQL("DELETE FROM $table")
            for (i in 1..10) {
                db.execSQL("INSERT OR REPLACE INTO artists (id, name, `key`) VALUES ($i, 'Artist $i', 'artist $i')")
                db.execSQL("INSERT OR REPLACE INTO albums (id, name, nameKey, `key`) VALUES ($i, '${if (i == 9) "An album with a name that is much longer than its cover is wide" else "Album $i"}', 'album $i', 'album $i|')")
            }
            db.execSQL("INSERT OR REPLACE INTO genres (id, name, `key`) VALUES (1, 'Ambient', 'ambient'), (2, 'Progressive Electronic', 'progressive')")
            for (i in 6..65) {
                db.execSQL(
                    "INSERT INTO files (id, location, uri, name, folder, size, modified, hash, missing, art, coverModified) VALUES " +
                        "($i, 'primary:Music/$i.mp3', 'file:///none/$i.mp3', '$i.mp3', 'Music', 1, 1, '', 0, ${if (i % 5 == 0) 0 else 2}, 0)",
                )
                db.execSQL(
                    "INSERT INTO tracks (id, fileId, segment, startMs, title, titleKey, artistKey, albumId, durationMs, codec, lossless, sampleRate, channels, bits, bitrate, available, added, plays, favorite) " +
                        "VALUES ($i, $i, 0, 0, 'Song $i', 'song $i', '', ${1 + i % 10}, 200000, 'mp3', 0, 44100, 2, 0, 128, 1, $i, 0, 0)",
                )
                db.execSQL("INSERT INTO track_artists (trackId, artistId) VALUES ($i, ${1 + i % 10})")
                db.execSQL("INSERT INTO track_genres (trackId, genreId) VALUES ($i, ${1 + i % 2})")
                db.execSQL("INSERT INTO analysis (trackId, hash, version, tempo, energy, brightness) VALUES ($i, '', 1, ${80 + i}, $i, 50)")
            }
            for (back in 0L..400L) for (song in 6..12) {
                val start = today.minusDays(back).atTime(song, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
                db.execSQL("INSERT INTO listens (startedAt, trackId, zone, heardMs, counted) VALUES ($start, ${song + back / 200}, 0, ${60_000 * (1 + back % 7)}, 1)")
            }
        }
        runBlocking {
            for (key in listOf("3", "9", "5")) library.notePlayed(Scope.In(GroupKind.ALBUM, key))
            library.notePlayed(Scope.In(GroupKind.ARTIST, "4"))
            library.notePlayed(Scope.Favorites)
            library.recents(6).first { it.size == 5 }
        }
    }

    @After fun end() {
        if (::model.isInitialized) rule.runOnUiThread { model.viewModelScope.cancel(); connection.release(); scope.cancel() }
        runBlocking { library.listening.clear() }
    }

    private fun show() {
        rule.runOnUiThread {
            model = LibraryViewModel(Host(context, library), SavedStateHandle())
            connection = PlayerConnection(context, scope)
        }
        rule.setContent {
            CompositionLocalProvider(LocalCovers provides remember { drawnCovers(context) }) {
                Formed(form) { key(form) { NourTheme {
                    val state by connection.state.collectAsState()
                    LibraryScreen(model, connection, state, {}, {}, {})
                } } }
            }
        }
    }

    private fun until(what: String, check: () -> Boolean) = try { rule.waitUntil(10_000, check) } catch (e: Throwable) { throw AssertionError("Never happened: $what", e) }
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)
    private fun there(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun moon() = rule.onNodeWithContentDescription(text(R.string.moon_of_mix))
    private fun energy() = model.home.knownTonight!!.songs.map { it.energy!! }.average()
    private fun list() = rule.onAllNodes(hasScrollToNodeAction()).onFirst()
    private fun untilWhole() = until("the page is there") { model.home.run { knownTonight != null && knownHeard != null && knownMixes != null && knownAlbums != null && knownVibes != null && knownRecents != null } }

    @Test fun everyPartFitsEveryScreen() {
        show()
        untilWhole()
        for (now in Form.entries) {
            form = now
            until("the moon in $now") { rule.onAllNodesWithContentDescription(text(R.string.moon_of_mix)).fetchSemanticsNodes().isNotEmpty() }
            rule.audit("the moon in $now", rule.densityOf(now))
            rule.picture("home-${now.name.lowercase()}-0")
            for ((i, part) in listOf(R.string.play_tonight, R.string.jump_back_in, R.string.mixes, R.string.this_week, R.string.tab_recent).withIndex()) {
                list().performScrollToNode(hasText(text(part)) or hasContentDescription(text(part)) or hasAnyDescendant(hasText(text(part)) or hasContentDescription(text(part))))
                rule.audit("${text(part)} in $now", rule.densityOf(now))
                rule.picture("home-${now.name.lowercase()}-${i + 1}")
            }
        }
    }

    @Test fun theMoonCanBeTurned() {
        show()
        untilWhole()
        until("the moon") { rule.onAllNodesWithContentDescription(text(R.string.moon_of_mix)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(model.home.knownTonight!!.byMoon)
        rule.onNodeWithText(text(R.string.turn_quiet)).performClick()
        until("quiet songs") { energy() < 20 }
        moon().assert(hasStateDescription(text(R.string.moon_lit, NumberFormat.getPercentInstance().format(0))))
        rule.onNodeWithText(text(R.string.turn_lively)).performClick()
        until("lively songs") { energy() > 50 }
        // The edge of the light comes from the right and stays under the finger.
        rule.onNodeWithText(text(R.string.turn_quiet)).performClick()
        rule.waitForIdle()
        moon().performTouchInput { down(centerRight - Offset(20f, 0f)); repeat(20) { moveBy(Offset(-width * 0.5f / 20, 0f)) }; advanceEventTime(500); up() }
        rule.waitForIdle()
        assertEquals(0.5f, model.home.turned.value!!, 0.08f)
        // For those who cannot see it, it is a control with a value.
        moon().performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        rule.waitForIdle()
        assertEquals(1f, model.home.turned.value!!, 0.001f)
        rule.onNode(hasText(text(R.string.turn_back)) and isSelectable()).performClick()
        until("the real moon") { model.home.turned.value == null }
    }

    @Test fun theMixOpensAndBecomesAPlaylist() {
        show()
        untilWhole()
        val songs = model.home.knownTonight!!.songs
        rule.onNodeWithContentDescription(context.resources.getQuantityString(R.plurals.open_tonight, songs.size, songs.size)).performClick()
        until("the mix") { there(text(R.string.mix_tonight_help)) }
        until("its first song") { there(songs[0].title) }
        rule.audit("a mix", rule.densityOf(form))
        rule.onNodeWithContentDescription(text(R.string.save_mix)).performClick()
        until("the playlist") { runBlocking { library.playlists.first().size == 1 } }
        val made = runBlocking { library.playlists.first().single() }
        assertEquals(songs.map { it.id }, runBlocking { library.songList(Scope.Playlist(made.id), emptyList()).map { it.id } })
    }

    @Test fun songsThatSoundAlikeAreFound() {
        show()
        rule.runOnUiThread { model.send(LibraryAction.OpenSimilar(30)) }
        until("songs like song 30") { there(text(R.string.mix_similar, "Song 30")) }
        val mix = model.state.value.mix!!
        assertEquals(30L, mix.songs.first())
        assertTrue("close to it: ${mix.songs}", mix.songs.drop(1).take(10).all { it in 15..45 })
        // Song 1 was not analyzed and has no genre and no artist.
        rule.runOnUiThread { model.send(LibraryAction.Back); model.send(LibraryAction.OpenSimilar(1)) }
        until("it says so") { there(text(R.string.nothing_similar)) }
    }

    @Test fun aNewLibraryIsShownWithoutPromises() {
        // Not analyzed, never listened, played nothing.
        BundledSQLiteDriver().open(context.getDatabasePath("library.db").path).use { db -> for (table in listOf("analysis", "recents", "listens")) db.execSQL("DELETE FROM $table") }
        show()
        untilWhole()
        until("songs by chance") { there(text(R.string.mix_by_lot)) }
        rule.audit("a new library", rule.densityOf(form))
        rule.picture("home-new-0")
        assertTrue(rule.onAllNodesWithContentDescription(text(R.string.moon_of_mix)).fetchSemanticsNodes().isEmpty())
        list().performScrollToNode(hasAnyDescendant(hasText(text(R.string.mix_unheard))))
        rule.picture("home-new-1")
        for (part in listOf(R.string.jump_back_in, R.string.this_week)) assertTrue(text(part), rule.onAllNodesWithText(text(part)).fetchSemanticsNodes().isEmpty())
    }
}
