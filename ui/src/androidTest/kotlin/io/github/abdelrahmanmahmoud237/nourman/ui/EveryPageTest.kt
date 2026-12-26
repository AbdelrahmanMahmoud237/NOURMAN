// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.animation.ValueAnimator
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.core.view.doOnLayout
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Field
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.MixKind
import io.github.abdelrahmanmahmoud237.nourman.library.Playlist
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Rule
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.Test as Check
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import java.time.LocalDate
import kotlin.math.abs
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

/** The whole app with music in it, page by page. Each must fit every kind of screen, and all of its controls must have a name and room for a finger. */
@RunWith(AndroidJUnit4::class)
class EveryPageTest {
    @get:org.junit.Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library(context)
    private val host = Host(context, library)
    private val settings = PlayerSettings(context)
    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var model: LibraryViewModel
    private lateinit var words: LyricsViewModel
    private lateinit var connection: PlayerConnection
    private var form by mutableStateOf(Form.USUAL)
    private var keyboard by mutableStateOf(false)
    private var arrival by mutableStateOf<Arrival?>(null)
    private var moonrise by mutableStateOf<Moonrise?>(null)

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
            connection = PlayerConnection(context, scope)
        }
        // The real keyboard of a small test device would push the page away. How a keyboard covers a page is made up, too: see Formed.
        rule.runOnUiThread { rule.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING) }
        val covers = drawnCovers(context)
        val backup = Backup(context, library, settings, host.appearance)
        rule.setContent { Formed(form, keyboard) { NourmanUi(model, words, connection, covers, settings, host.appearance, backup, arrival, moonrise) } }
    }

    @After fun end() {
        host.appearance.update { Custom() }
        rule.runOnUiThread { connection.send(PlayerAction.Clear); model.viewModelScope.cancel(); words.viewModelScope.cancel(); connection.release(); scope.cancel() }
        runBlocking { library.listening.clear(); library.playlists.first().forEach { library.deletePlaylist(it.id) }; library.vibes.first().forEach { library.deleteVibe(it.id) } }
    }

    private fun until(what: String, check: () -> Boolean) = try { rule.waitUntil(10_000, check) } catch (e: Throwable) { throw AssertionError("Never happened: $what", e) }
    private fun send(action: LibraryAction) = rule.runOnUiThread { model.send(action) }
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)
    private fun nodes(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true))
    /** What was opened last is also the last in the tree. It may lie further down on its page. */
    private fun tap(text: String) {
        val lists = rule.onAllNodes(hasScrollToNodeAction())
        if (nodes(text).fetchSemanticsNodes().isEmpty()) lists.fetchSemanticsNodes().indices.first { runCatching { lists[it].performScrollToNode(hasText(text, substring = true)) }.isSuccess }
        nodes(text).onLast().performClick()
        rule.waitForIdle()
    }

    /** Looks at the page in every form, once [sign] can be seen. */
    private fun look(name: String, sign: String) {
        for (now in Form.entries) {
            form = now
            until("$sign on $name in $now") { nodes(sign).fetchSemanticsNodes().isNotEmpty() }
            rule.audit("$name in $now", rule.densityOf(now))
            rule.picture("page-$name-${now.ordinal}-${now.name.lowercase()}")
        }
        form = Form.USUAL
        rule.waitForIdle()
    }

    /** Shows what Android shows while an app starts: the icon in the middle of everything. */
    private fun start(gone: () -> Unit): Moonrise {
        val rise = Moonrise()
        rule.runOnUiThread {
            val all = rule.activity.findViewById<ViewGroup>(android.R.id.content)
            val icon = View(rule.activity)
            val screen = FrameLayout(rule.activity)
            screen.setBackgroundColor(Color.BLACK)
            screen.addView(icon, FrameLayout.LayoutParams(ICON, ICON, Gravity.CENTER))
            all.addView(screen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            moonrise = rise
            screen.doOnLayout { rise.hold(screen, icon) { all.removeView(screen); gone() } }
        }
        return rise
    }

    /** The picture of the start must not stay, whatever the first page is. */
    @Test fun startPictureGoes() {
        val moon = hasContentDescription(text(R.string.moon_of_mix))
        until("the moon") { rule.onAllNodes(moon).fetchSemanticsNodes().isNotEmpty() }
        val place = rule.onNode(moon).fetchSemanticsNode().boundsInWindow
        for (page in listOf("home", "songs", "player")) {
            if (page == "songs") send(LibraryAction.OpenTab(Tab.SONGS))
            if (page == "player") { send(LibraryAction.OpenTab(Tab.HOME)); play(); arrival = Arrival(true) }
            rule.waitForIdle()
            var isGone = false
            val rise = start { isGone = true }
            until("the picture of the start goes away on $page") { isGone && !rise.isUp }
            if (page == "home") assertEquals(place, rule.onNode(moon).fetchSemanticsNode().boundsInWindow)
        }
    }

    /** The devices of CI have animations switched off. */
    private fun withMotion(block: () -> Unit) {
        fun scale(value: Float) {
            val command = "settings put global ${Settings.Global.ANIMATOR_DURATION_SCALE} $value"
            // Its output ends when it is done.
            ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        }
        val before = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        scale(1f)
        try {
            until("animations are on") { ValueAnimator.areAnimatorsEnabled() }
            block()
        } finally {
            scale(before)
        }
    }

    /** Where the icon showed its moon, the one of the page takes over. */
    @Test fun moonOfThePageBeginsAsTheOneOfTheIcon() = withMotion {
        val moon = hasContentDescription(text(R.string.moon_of_mix))
        until("the moon") { rule.onAllNodes(moon).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        val place = rule.onNode(moon).fetchSemanticsNode().boundsInWindow
        rule.mainClock.autoAdvance = false
        start { }
        val way = List(10) { rule.mainClock.advanceTimeByFrame(); rule.runOnIdle { }; rule.onNode(moon).fetchSemanticsNode().boundsInWindow }
        val all = rule.activity.findViewById<View>(android.R.id.content)
        val corner = IntArray(2).also(all::getLocationInWindow)
        val icon = Rect(Offset(corner[0] + all.width / 2f, corner[1] + all.height / 2f), ICON * 0.75f / 2)
        assertTrue("$icon is not on the way: $way", way.any { (it.center - icon.center).getDistance() < 2 && abs(it.width - icon.width) < 2 })
        rule.mainClock.autoAdvance = true
        until("the moon has come") { rule.onNode(moon).fetchSemanticsNode().boundsInWindow == place }
    }

    /** With the keys of a keyboard everything can be reached, but nothing that lies behind something else. */
    @Test fun keysStayOnTop() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Presses Tab and tells what was marked: the panes it lies in, and how many different things there were.
        fun tabbed(times: Int): Pair<Set<String?>, Int> {
            val marked = (1..times).mapNotNull {
                // Android leaves the touch mode with it, as with a real keyboard.
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                rule.waitForIdle()
                rule.onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()
            }
            return marked.map { node -> generateSequence(node) { it.parent }.firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.PaneTitle) } }.toSet() to marked.map { it.id }.toSet().size
        }
        fun on(title: Int, atLeast: Int) {
            until("the pane ${text(title)}") { rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, text(title))).fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle()
            val (panes, count) = tabbed(14)
            assertEquals(setOf<String?>(text(title)), panes)
            assertTrue("Only $count things can be reached on ${text(title)}", count >= atLeast)
        }
        try {
            play()
            send(LibraryAction.OpenTab(Tab.PLAYLISTS))
            rule.waitForIdle()
            val (panes, count) = tabbed(20)
            assertEquals(setOf<String?>(null), panes)
            assertTrue("Only $count things can be reached on the page", count >= 12)
            send(LibraryAction.Show(Panel.NEW))
            on(R.string.new_here, 5)
            send(LibraryAction.ClosePanel)
            rule.waitForIdle()
            assertEquals(setOf<String?>(null), tabbed(2).first)
            arrival = Arrival(true)
            on(R.string.now_playing, 10)
            nodes(text(R.string.queue)).onLast().performClick()
            on(R.string.queue, 5)
        } finally {
            instrumentation.setInTouchMode(true)
        }
    }

    @Test fun lightLook() = dressed("daylight") { it.copy(look = Custom.PRESETS.first { preset -> preset.id == "daylight" }.changes) }

    /** Without motion, a page is finished as soon as its content is there. */
    @Test fun lowPower() = dressed("calm") { it.copy(lowPower = LowPower.ON) }

    /** The pages that draw something of their own, in another look. */
    private fun dressed(name: String, change: (Custom) -> Custom) {
        until("the settings") { host.appearance.custom.value != null }
        host.appearance.update { change(Custom()) }
        fun see(page: String, sign: String) {
            until("$sign on $page") { nodes(sign).fetchSemanticsNodes().isNotEmpty() }
            rule.audit("$page, $name", rule.densityOf(Form.USUAL))
            rule.picture("$name-$page")
        }
        fun open(page: String, sign: String, action: LibraryAction) { send(action); see(page, sign) }
        open("home", text(R.string.moon_of_mix), LibraryAction.OpenTab(Tab.HOME))
        open("songs", "Song", LibraryAction.OpenTab(Tab.SONGS))
        open("albums", "Album", LibraryAction.OpenTab(Tab.ALBUMS))
        open("artist", "Song", LibraryAction.OpenGroup(GroupKind.ARTIST, runBlocking { library.group(GroupKind.ARTIST, "8")!! }))
        open("album", "Song", LibraryAction.OpenGroup(GroupKind.ALBUM, runBlocking { library.group(GroupKind.ALBUM, "9")!! }))
        open("genre", "Song", LibraryAction.OpenGroup(GroupKind.GENRE, runBlocking { library.group(GroupKind.GENRE, "2")!! }))
        send(LibraryAction.OpenTab(Tab.LISTENING))
        for (stretch in Stretch.entries) {
            model.statistics.stretch.value = stretch
            see("listening_${stretch.name.lowercase()}", if (stretch < Stretch.YEAR) " minutes" else " hours")
        }
        open("history", "Song", LibraryAction.OpenScreen(Screen.HISTORY))
        open("widgets", text(R.string.widget_player), LibraryAction.OpenScreen(Screen.WIDGETS))
        play()
        arrival = Arrival(true)
        see("player", text(R.string.close_player))
        tap(text(R.string.open_lyrics))
        see("lyrics", text(R.string.edit_lyrics))
        tap(text(R.string.close_lyrics))
        tap(text(R.string.sound_and_sleep))
        see("equalizer", text(R.string.equalizer))
    }

    @Test fun mainLists() = lists(Tab.entries.take(7))

    @Test fun moreLists() = lists(Tab.entries.drop(7))

    private fun lists(tabs: List<Tab>) {
        val signs = mapOf(
            Tab.HOME to text(R.string.moon_of_mix), Tab.ALBUMS to "Album", Tab.ARTISTS to "Artist", Tab.VIBES to "songs", Tab.GENRES to "Ambient", Tab.FOLDERS to "Music", Tab.YEARS to "19",
            Tab.PLAYLISTS to "Out and about", Tab.LISTENING to text(R.string.tab_listening), Tab.ALBUM_ARTISTS to "",
        )
        for (tab in tabs) {
            send(LibraryAction.OpenTab(tab))
            look("list-${tab.name.lowercase()}", signs[tab] ?: "Song")
        }
    }

    @Test fun openedLists() {
        fun open(name: String, sign: String, action: LibraryAction) { send(LibraryAction.OpenTab(Tab.SONGS)); send(action); look("opened-$name", sign) }
        val groups = mapOf(GroupKind.ALBUM to "9", GroupKind.ARTIST to "8", GroupKind.GENRE to "2")
        for ((kind, key) in groups) open(kind.name.lowercase(), "Song", LibraryAction.OpenGroup(kind, runBlocking { library.group(kind, key)!! }))
        val vibe = runBlocking { library.vibes.first { it.isNotEmpty() }.mapNotNull { library.group(GroupKind.VIBE, "${it.id}") }.maxBy { it.songs } }
        open("vibe", "Song", LibraryAction.OpenGroup(GroupKind.VIBE, vibe))
        val playlists = runBlocking { library.playlists.first() }
        for (playlist in playlists.filter { it.name != "Long drives" }) open(playlist.kind.name.lowercase(), if (playlist.kind == PlaylistKind.FOLDER) "Long drives" else "Song", LibraryAction.OpenPlaylist(playlist))
        open("mix", "Song", LibraryAction.OpenMix(runBlocking { library.mixes(LocalDate.now().toEpochDay()) }.first { it.kind == MixKind.GENRE }))
        open("similar", "Song", LibraryAction.OpenSimilar(20))
    }

    @Test fun otherPages() {
        for ((screen, sign) in mapOf(
            Screen.MORE to text(R.string.tab_listening), Screen.SOURCES to "", Screen.LYRICS to "", Screen.MISSING to "", Screen.HISTORY to "", Screen.WIDGETS to text(R.string.widget_player), Screen.SEND to text(R.string.send_app_help), Screen.SEARCH to "",
        )) {
            send(LibraryAction.OpenScreen(screen))
            look("page-${screen.name.lowercase()}", sign)
        }
        send(LibraryAction.Search("song"))
        look("page-found", "Song")
        keyboard = true
        look("page-found-typing", "Song")
        keyboard = false
        send(LibraryAction.Search("needs two lines"))
        look("page-found_lyrics", "Line")
    }

    @Test fun panels() {
        val rain: Playlist = runBlocking { library.playlists.first().first { it.name == "Rain" } }
        val smart = runBlocking { library.playlists.first().first { it.kind == PlaylistKind.SMART } }
        send(LibraryAction.OpenTab(Tab.SONGS))
        until("songs") { nodes("Song").fetchSemanticsNodes().isNotEmpty() }
        fun show(name: String, vararg actions: LibraryAction) { actions.forEach(::send); look("panel-$name", ""); send(LibraryAction.ClosePanel) }
        show("sort", LibraryAction.Show(Panel.SORT))
        show("filter", LibraryAction.ToggleFilter)
        keyboard = true
        look("panel-filter-typing", "Song")
        keyboard = false
        send(LibraryAction.ToggleFilter)
        show("selected", LibraryAction.ToggleSelected(8), LibraryAction.ToggleSelected(9))
        show("add_to", LibraryAction.AddSelected)
        show("vibes", LibraryAction.ShowVibes(listOf(8, 9)))
        show("options", LibraryAction.ShowOptions(rain))
        send(LibraryAction.OpenTab(Tab.PLAYLISTS))
        show("new", LibraryAction.Show(Panel.NEW))
        for (typing in listOf(false, true)) {
            keyboard = typing
            val also = if (typing) "-typing" else ""
            show("name$also", LibraryAction.StartDraft(Draft(PlaylistKind.SONGS)))
            show("rules$also", LibraryAction.StartDraft(Draft(PlaylistKind.SMART, smart.id, smart.name, rules = smart.rules!!)))
        }
    }

    private fun play() {
        rule.runOnUiThread { connection.send(PlayerAction.PlaySongs(runBlocking { library.songsById((6L..40).toList()).filterNotNull() }, 1)) }
        until("the song plays") { connection.state.value.isPlaying }
        rule.runOnUiThread { connection.send(PlayerAction.SeekTo(24_000)); connection.send(PlayerAction.PlayPause) }
        until("the song pauses") { !connection.state.value.isPlaying }
    }

    @Test fun player() {
        play()
        look("player-mini", text(R.string.moon_of_mix))
        arrival = Arrival(true)
        look("player-full", text(R.string.close_player))
        tap(text(R.string.queue))
        look("player-queue", text(R.string.close_queue))
        tap(text(R.string.close_queue))
        tap(text(R.string.open_lyrics))
        look("player-lyrics", text(R.string.edit_lyrics))
        tap(text(R.string.lyrics_look))
        look("player-lyrics_look", text(R.string.close_lyrics))
        tap(text(R.string.lyrics_look))
        tap(text(R.string.edit_lyrics))
        look("player-editor", text(R.string.edit_text))
        tap(text(R.string.edit_text))
        look("player-editor_text", text(R.string.open_lyrics_file))
        keyboard = true
        look("player-editor_text-typing", text(R.string.edit_timing))
    }

    @Test fun settings() {
        play()
        arrival = Arrival(true)
        until("the player") { nodes(text(R.string.sound_and_sleep)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        tap(text(R.string.sound_and_sleep))
        look("settings-equalizer", text(R.string.equalizer))
        tap(text(R.string.playback))
        look("settings-playback", text(R.string.playback))
        tap(text(R.string.close))
        tap(text(R.string.look_of_song))
        look("settings-look_of_song", text(R.string.close))
        arrival = Arrival(false)
        rule.waitForIdle()
        send(LibraryAction.OpenScreen(Screen.MORE))
        rule.waitForIdle()
        tap(text(R.string.customize))
        for (part in listOf(R.string.part_look, R.string.part_layout, R.string.part_gestures, R.string.part_backup)) {
            tap(text(part))
            look("settings-${text(part).lowercase()}", text(part))
        }
    }

    private companion object {
        const val ICON = 200
    }
}
