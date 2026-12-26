// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Activity
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The review of 2025, a year with five songs, and of 2024, when almost nothing was heard. */
@RunWith(AndroidJUnit4::class)
class OrbitScreenTest {
    @get:org.junit.Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library(context)
    private lateinit var model: LibraryViewModel
    private lateinit var connection: PlayerConnection
    private val scope = CoroutineScope(Dispatchers.Main)
    private val words = Words(context, context.resources.configuration.locales[0])
    private var form by mutableStateOf(Form.USUAL)
    private var year by mutableIntStateOf(2025)
    private var auto by mutableStateOf(false)
    private var look by mutableStateOf(Look())

    @Before fun fill() {
        runBlocking { library.playlists.first() } // makes the database
        fillSongs(context) { db ->
            db.execSQL("DELETE FROM playlists")
            db.execSQL("INSERT OR REPLACE INTO artists (id, name, `key`) VALUES (1, 'Ada', 'ada'), (2, 'Bo and the very long name of a band that fills more than one line', 'bo')")
            db.execSQL("INSERT OR REPLACE INTO genres (id, name, `key`) VALUES (1, 'Ambient', 'ambient'), (2, 'Progressive Electronic', 'progressive')")
            db.execSQL("INSERT INTO track_artists (trackId, artistId) VALUES (1, 1), (2, 2), (3, 2), (4, 1), (5, 1)")
            db.execSQL("INSERT INTO track_genres (trackId, genreId) VALUES (1, 1), (2, 2), (3, 2)")
            db.execSQL("INSERT INTO analysis (trackId, hash, version, tempo, energy) VALUES (1, '', 1, 96, 71), (2, '', 1, NULL, 20)")
            db.execSQL("INSERT INTO listens (startedAt, trackId, zone, heardMs, counted) VALUES (${LocalDate.of(2024, 6, 1).atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()}, 1, 0, 60000, 1)")
            for (day in 0L until 365L) for (song in 1..5) if (day % song == 0L) {
                val start = LocalDate.of(2025, 1, 1).plusDays(day).atTime(6 + 3 * song, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
                db.execSQL("INSERT INTO listens (startedAt, trackId, zone, heardMs, counted) VALUES ($start, $song, 0, 60000, 1)")
            }
        }
        rule.runOnUiThread {
            model = LibraryViewModel(Host(context, library), SavedStateHandle())
            connection = PlayerConnection(context, scope)
        }
    }

    @After fun end() {
        Nour.calm = false
        if (::model.isInitialized) rule.runOnUiThread { model.viewModelScope.cancel(); connection.release(); scope.cancel() }
        runBlocking { library.listening.clear() }
    }

    private fun show() = rule.setContent {
        CompositionLocalProvider(LocalCovers provides Covers(context) { null }) {
            Formed(form) { key(form, year) { NourTheme(look) {
                val sheet = rememberSheetState()
                LaunchedEffect(sheet) { sheet.open() }
                OrbitScreen(model, connection, year, sheet, auto)
            } } }
        }
    }

    private fun until(what: String, check: () -> Boolean) = try { rule.waitUntil(10_000, check) } catch (e: Throwable) { throw AssertionError("Never happened: $what", e) }
    /** The same with a clock that only runs here, because by itself the test would run through the whole review at once. */
    private fun play(what: String, check: () -> Boolean) {
        repeat(3_000) { if (check()) return; rule.mainClock.advanceTimeByFrame(); Thread.sleep(3) }
        throw AssertionError("Never happened: $what")
    }
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)
    private fun said(text: String) = rule.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty()
    private fun part(chapter: Chapter) = text(R.string.chapter_of, chapter.ordinal + 1, Chapter.entries.size, text(chapter.title))
    private fun on() = rule.onNode(hasContentDescription(text(R.string.chapter_after))).performClick()

    @Test fun everyPartFitsEveryScreen() {
        Nour.calm = true
        show()
        for (now in Form.entries) {
            form = now
            for (chapter in Chapter.entries) {
                until("${chapter.name} in $now") { said(part(chapter)) }
                rule.audit("${chapter.name} in $now", rule.densityOf(now))
                rule.picture("orbit-${now.name.lowercase()}-${chapter.ordinal + 10}")
                if (chapter != Chapter.CARD) on()
            }
        }
    }

    @Test fun everyPartCanBeReadInALightLook() {
        Nour.calm = true
        look = Look().with(Custom.PRESETS.first { it.id == "daylight" }.changes)
        show()
        for (chapter in Chapter.entries) {
            until(chapter.name) { said(part(chapter)) }
            rule.audit("${chapter.name}, light", rule.densityOf(form))
            rule.picture("daylight-orbit_${chapter.ordinal + 10}")
            if (chapter != Chapter.CARD) on()
        }
    }

    @Test fun aYearWithoutMusicSaysSo() {
        year = 2024
        show()
        until("it says so") { rule.onAllNodesWithText(text(R.string.orbit_too_little)).fetchSemanticsNodes().isNotEmpty() }
        rule.audit("too little", rule.densityOf(form))
    }

    @Test fun itGoesOnByItselfUntilItIsStopped() {
        auto = true
        rule.mainClock.autoAdvance = false
        show()
        play("the first part") { said(part(Chapter.OPENING)) }
        play("the second part") { said(part(Chapter.TIME)) }
        rule.onNodeWithContentDescription(text(R.string.chapter_pause)).performClick()
        rule.mainClock.advanceTimeBy(30_000)
        assertTrue("it waits", said(part(Chapter.TIME)))
        rule.onNodeWithContentDescription(text(R.string.chapter_continue)).performClick()
        play("the third part") { said(part(Chapter.SONGS)) }
    }

    @Test fun theSongsBecomeAPlaylistAndThePictureCanBeShared() {
        Nour.calm = true
        show()
        for (chapter in Chapter.entries) { until(chapter.name) { said(part(chapter)) }; if (chapter != Chapter.CARD) on() }
        rule.onNodeWithContentDescription(text(R.string.make_playlist)).performClick()
        until("there is a playlist") { runBlocking { library.playlists.first() }.any { it.name == text(R.string.orbit, words.year(LocalDate.of(2025, 1, 1))) } }
        val list = runBlocking { library.playlists.first() }.single()
        assertEquals("the most played ones first", listOf(1L, 2L, 3L, 4L, 5L), runBlocking { library.songList(Scope.Playlist(list.id), emptyList()) }.map { it.id })

        // Something else takes the place of the list of apps, and only counts.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val chooser = instrumentation.addMonitor(IntentFilter(Intent.ACTION_CHOOSER), ActivityResult(Activity.RESULT_OK, null), true)
        for (picture in listOf(R.string.card_year, R.string.card_songs, R.string.card_moon)) {
            val before = chooser.hits
            rule.onNodeWithText(text(picture)).performClick()
            rule.onNodeWithContentDescription(text(R.string.share_picture)).performClick()
            until("the picture was handed on") { chooser.hits == before + 1 }
            val file = File(context.cacheDir, "shared").listFiles()!!.single()
            val made = BitmapFactory.decodeFile(file.path)
            assertNotNull(made)
            assertEquals(1080 to 1920, made.width to made.height)
            // Not a black sheet: the name of the year is there in white.
            assertTrue((0 until 1080).any { x -> (90 until 300).any { y -> made.getPixel(x, y) and 0xFF > 220 } })
        }
        instrumentation.removeMonitor(chooser)
    }
}
