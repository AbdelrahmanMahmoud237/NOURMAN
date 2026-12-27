// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Activity
import android.app.Instrumentation.ActivityMonitor
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.core.content.IntentCompat
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.near.NearState
import io.github.abdelrahmanmahmoud237.nourman.near.Question
import io.github.abdelrahmanmahmoud237.nourman.near.R as NearR
import io.github.abdelrahmanmahmoud237.nourman.near.Transfer
import io.github.abdelrahmanmahmoud237.nourman.near.Tune
import io.github.abdelrahmanmahmoud237.nourman.player.Beat
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import io.github.abdelrahmanmahmoud237.nourman.player.Upcoming
import io.github.abdelrahmanmahmoud237.nourman.player.Wish
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What somebody does with two phones beside each other. This phone is the whole app, the one called There is made up. */
@RunWith(AndroidJUnit4::class)
class TwoPhonesTest : WholeApp() {
    private val there by lazy { street.phone("There", haste = 1) }
    private val state: NearState get() = near.state.value
    private val clock = Executors.newSingleThreadScheduledExecutor()

    /** These are on both phones. To this phone they sound like a minute of silence. */
    private val shared = (10L..12L).map { Tune(it, "$it.mp3", "song number $it".toByteArray(), "Song $it") }
    /** Only on this phone, as real files. */
    private val own = (20L..22L).map { Tune(it, "$it.mp3", Random(it).nextBytes(50_000), "Song $it") }
    private fun Tune.upcoming() = Upcoming(id, "$id", title, "Artist", "Album", 60_000)

    override fun prepare(db: SQLiteConnection) {
        for (tune in shared) db.execSQL("UPDATE files SET hash = '${tune.hash}', size = ${tune.bytes.size} WHERE id = ${tune.id}")
        for (tune in own) {
            val file = File(context.cacheDir, tune.name).apply { writeBytes(tune.bytes) }
            db.execSQL("UPDATE files SET hash = '${tune.hash}', size = ${tune.bytes.size}, uri = '${Uri.fromFile(file)}' WHERE id = ${tune.id}")
        }
    }

    @After fun stop() { clock.shutdownNow(); for (tune in own) File(context.cacheDir, tune.name).delete() }

    /** Finds the other phone and connects with it. */
    private fun link(look: (String, String) -> Unit = { _, sign -> until(sign) { sees(sign) } }) {
        there.music += shared
        there.on { there.near.open() }
        app.library = library
        arrival = Arrival(toPlayer = false, toNear = true)
        look("near-idle", text(R.string.near_idle))
        tap(text(R.string.near_search))
        look("near-found", text(R.string.near_here))
        tap("There")
        until("linked") { state.peer == "There" }
        until("the page says so") { sees(text(NearR.string.near_linked, "There")) }
    }

    /** The other phone plays these songs from now on, and tells about it as a real one does. */
    private fun playThere() {
        val begun = System.nanoTime()
        there.on { there.player.audience!!.onProgram(shared.map { it.upcoming() }) }
        clock.scheduleWithFixedDelay({
            // From the beginning again before the song is over.
            val ms = (System.nanoTime() - begun) / 1e6
            there.on { there.player.audience?.onBeat(Beat(shared[0].id, ms % 50_000, there.now(), playing = true, round = (ms / 50_000).toInt())) }
        }, 0, 250, TimeUnit.MILLISECONDS)
    }

    /** The one with exactly this name that was opened last. */
    private fun button(name: Int) = rule.onAllNodes(hasContentDescription(text(name))).onLast()

    @Test fun playsAlongWithTheOtherPhone() {
        play()
        link(::look)
        there.on { there.player.current = shared[0].upcoming(); there.player.isPlaying = true; there.near.invite() }
        look("near-asked_to_join", text(NearR.string.near_ask_join, "There"))
        // The button in the question. The one behind it says the same.
        tap(text(R.string.near_play))
        there.await("the answer") { together?.leads == true }
        playThere()
        until("the same song here") { connection.state.value.run { follows && isPlaying && current?.songId == 10L && count == 3 } }
        until("in step") { state.together?.phase == Phase.IN_STEP }
        look("near-follows", text(R.string.near_follows, "There"))

        // What is heard now is on the page of the player, but the other phone decides about it.
        arrival = Arrival(true)
        look("player-together", text(R.string.near_with, "There"))
        button(R.string.shuffle).assertIsNotEnabled()
        button(R.string.repeat).assertIsNotEnabled()
        button(R.string.next).performClick()
        until("the wish arrives") { there.player.wishes.contains(Wish.Go(shared[1].id)) }
        tap(text(R.string.queue))
        look("player-together_queue", text(R.string.near_queue_help))
        tap(text(R.string.close_queue))
        tap(text(R.string.sound_and_sleep))
        tap(text(R.string.playback))
        look("player-together_sound", text(R.string.near_sets_speed))
        tap(text(R.string.close))
        val songs = runBlocking { library.songsById(listOf(20, 21)).filterNotNull() }
        send(PlayerAction.QueueSongs(songs, next = true))
        until("why this cannot be") { sees(text(R.string.near_declined)) }
        assertEquals(3, connection.state.value.count)

        // Playing something else is always possible.
        send(PlayerAction.PlaySongs(runBlocking { library.songsById(listOf(30, 31)).filterNotNull() }, 0))
        until("the own music") { connection.state.value.run { !follows && isPlaying && current?.songId == 30L && count == 2 } }
        there.await("the end of playing together") { together == null && peer == "Here" }
        assertEquals(null, state.together)
    }

    @Test fun theOtherPhonePlaysAlong() {
        play()
        link()
        tap(text(R.string.near_play))
        look("near-inviting", text(R.string.near_inviting, "There"))
        there.await("the question") { question is Question.Join }
        assertTrue("${there.state.question}", (there.state.question as Question.Join).song!!.title.startsWith("A song whose name"))
        there.on { there.near.answer(true) }
        until("leads") { state.together?.leads == true }
        there.await("the program") { there.player.programs.isNotEmpty() && there.player.beats.isNotEmpty() }
        assertEquals("a paused song, and what comes after it", 7L to listOf("Song 8", "Song 9"), connection.state.value.current!!.songId to there.player.programs.last().drop(1).take(2).map { it.title })
        assertEquals(false, there.player.beats.last().playing)
        there.on { there.player.guide!!.onProgress(Phase.IN_STEP, 4.0, emptyList()) }
        until("in step") { state.together?.phase == Phase.IN_STEP }
        look("near-leads", text(R.string.near_leads, "There"))
        there.on { there.player.guide!!.onWish(Wish.Next); there.player.guide!!.onWish(Wish.Play) }
        until("the wish is done") { connection.state.value.run { isPlaying && current?.songId == 8L } }

        // Somebody goes to the next room with one of the phones, and comes back.
        there.radio.isFar = true
        street.airs.last().cut()
        look("near-lost", text(NearR.string.near_lost, "There"))
        assertFalse("the page says it already", sees(text(R.string.near_broke_off, "There")))
        assertTrue("the music goes on here", connection.state.value.isPlaying)
        arrival = Arrival(true)
        see("player-lost", text(NearR.string.near_lost, "There"))
        there.radio.isFar = false
        until("both play on by themselves") { state.together?.leads == true && there.state.together?.leads == false }

        arrival = Arrival(toPlayer = false, toNear = true)
        tap(text(R.string.near_part))
        there.await("the end of playing together") { together == null }
        assertTrue(connection.state.value.isPlaying)
        tap(text(R.string.near_disconnect))
        there.await("the end of the connection") { peer == null }
        until("the page is as it was") { sees(text(R.string.near_idle)) }
    }

    @Test fun sendsSongsFromTheLibrary() {
        link()
        tap(text(R.string.near_choose))
        until("the songs") { model.state.value.picking && sees("Song 1") }
        look("pick-none", text(R.string.near_pick))
        for (tune in own.take(2)) tap(tune.title)
        assertEquals(2, model.state.value.selected.size)
        look("pick-two", text(R.string.near_pass))
        tap(text(R.string.near_pass))
        until("they wait on the page of the phones") { state.tray?.files == 2 && sees(text(R.string.near_send_to, "There")) }
        assertEquals("nothing is selected any more", 0, model.state.value.selected.size)
        look("near-tray", text(R.string.near_send_to, "There"))
        tap(text(R.string.near_send_to, "There"))
        there.await("the question") { question is Question.Songs }
        assertTrue("nothing is sent before", there.shelf.kept.isEmpty())
        look("near-waits", text(R.string.near_waits, "There"))
        there.on { there.near.answer(true) }
        until("all of it was sent") { state.sending?.stage == Transfer.Stage.DONE }
        for (tune in own.take(2)) assertArrayEquals(tune.bytes, there.shelf.kept[tune.name])
        assertEquals(2, there.shelf.kept.size)
        look("near-sent", count(R.plurals.near_sent, 2, 2))
    }

    @Test fun takesSongsFromTheOtherPhone() {
        val new = (101L..103L).map { Tune(it, "$it.mp3", Random(it).nextBytes(200_000), "New song $it") }
        there.music += new
        play()
        // Slow enough to be seen.
        street.bytesPerSecond = 20_000
        link()
        // The question comes up over whatever is open.
        arrival = Arrival(true)
        there.on { there.near.choose(new.map { it.id } + shared.map { it.id }) }
        there.await("the songs") { tray?.files == 6 }
        there.on { there.near.sendTray() }
        look("asked_for_songs", count(NearR.plurals.near_ask_songs, 3, 3, "There"))
        assertTrue("what is here already is not taken again", sees(count(R.plurals.near_others_here, 3, 3)))
        assertTrue("nothing is kept before", shelf.kept.isEmpty())
        tap(count(R.plurals.near_take, 3))
        arrival = Arrival(toPlayer = false, toNear = true)
        look("near-receives", text(NearR.string.near_receiving, 1, 3).substringBefore('1'))
        street.airs.last().bytesPerSecond = 20_000_000
        until("all songs are here") { state.receiving?.stage == Transfer.Stage.DONE }
        for (tune in new) assertArrayEquals(tune.bytes, shelf.kept[tune.name])
        look("near-arrived", count(R.plurals.near_arrived, 3, 3))
        tap(text(R.string.near_show_arrived))
        until("the list of new songs") { model.state.value.shown == Tab.RECENT && sees(text(R.string.tab_recent)) }
    }

    @Test fun aQuestionCanBeAnsweredWithNo() {
        link()
        there.on { there.player.current = shared[0].upcoming(); there.near.invite() }
        until("the question") { state.question is Question.Join }
        tap(text(R.string.near_no))
        there.await("the answer") { !inviting && notice != null }
        until("nothing is asked any more") { state.question == null && !sees(text(NearR.string.near_ask_join, "There")) }
        assertEquals(null, state.together)
    }

    /** The other way to give songs away. It is much faster, and the other phone does not need this app. */
    @Test fun passesSongsOnWithAnotherApp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val sent = java.util.Collections.synchronizedList(mutableListOf<Intent>())
        // Takes the place of the list of apps.
        val chooser = object : ActivityMonitor() {
            override fun onStartActivity(intent: Intent): ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                sent += intent
                return ActivityResult(Activity.RESULT_OK, null)
            }
        }
        instrumentation.addMonitor(chooser)
        try {
            send(LibraryAction.OpenTab(Tab.SONGS))
            until("songs") { sees("Song") }
            for (tune in own) send(LibraryAction.ToggleSelected(tune.id))
            send(LibraryAction.AddSelected)
            until("the panel") { sees(text(R.string.near_pass_on)) }
            look("panel-pass_on", text(R.string.near_share))
            tap(text(R.string.near_share))
            until("the list of apps opens") { sent.isNotEmpty() }
        } finally {
            instrumentation.removeMonitor(chooser)
        }
        val send = checkNotNull(IntentCompat.getParcelableExtra(sent.single(), Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND_MULTIPLE, send.action)
        assertEquals("audio/*", send.type)
        val files = own.map { Uri.fromFile(File(context.cacheDir, it.name)) }.toSet()
        assertEquals(files, IntentCompat.getParcelableArrayListExtra(send, Intent.EXTRA_STREAM, Uri::class.java)!!.toSet())
        assertTrue("the chosen app may read them", send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("and this is what the permission is for", files, List(send.clipData!!.itemCount) { send.clipData!!.getItemAt(it).uri }.toSet())
        until("nothing is selected any more") { model.state.value.selected.isEmpty() && model.state.value.panel == null }
    }
}
