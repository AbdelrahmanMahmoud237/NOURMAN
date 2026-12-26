// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** mpv plays through our own audio track. An emulator has one output, which has to stand in for two. */
@RunWith(AndroidJUnit4::class)
class OutputsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var outputs: Outputs
    private lateinit var player: MpvPlayer
    private var error: PlaybackException? = null

    @Before fun create() = main {
        outputs = PlayerSettings(instrumentation.targetContext).outputs
        player = MpvPlayer(instrumentation.targetContext)
        player.addListener(object : Player.Listener { override fun onPlayerError(e: PlaybackException) { error = e } })
    }

    @After fun release() {
        main { player.release(); outputs.pretend(1) }
        waitFor("tracks are gone") { outputs.tracks.isEmpty() }
    }

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitFor(what: String, seconds: Int = 12, condition: () -> Boolean) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (!main(condition)) {
            check(System.nanoTime() < deadline) { main { "Timed out: $what (state ${player.playbackState}, at ${position()}, ${outputs.tracks.size} tracks, ${player.playerError})" } }
            Thread.sleep(10)
        }
    }

    private fun play(vararg names: String) = main {
        player.setMediaItems(names.map { MediaItem.Builder().setMediaId(it).setUri(Uri.fromFile(Fixtures.file(it))).build() })
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.prepare()
        player.play()
    }

    /** What mpv says is heard now, in milliseconds. */
    private fun position() = ((player.engineProperty("audio-pts")?.toDoubleOrNull() ?: -1.0) * 1000).toLong()

    /** The music goes on as fast as time does. The emulator is not exact, and a busy one even less. */
    private fun assertRuns(what: String) {
        val (at, from) = main { SystemClock.elapsedRealtime() to position() }
        Thread.sleep(700)
        val (later, to) = main { SystemClock.elapsedRealtime() to position() }
        val moved = (to - from + LENGTH) % LENGTH
        Log.i("TIMING", "$what: $moved ms of music in ${later - at} ms")
        assertTrue("$what: $moved ms of music in ${later - at} ms", abs(moved - (later - at)) < 250)
        assertEquals(null, error)
    }

    @Test fun mpvPlaysThroughOurTrack() {
        play("flac.flac")
        waitFor("playing") { player.isPlaying && position() > 100 }
        assertEquals(1, outputs.tracks.size)
        assertRuns("one output")
    }

    /** mpv threw away what was in the buffers at every pause: up to 150 ms of music. */
    @Test fun aPauseSkipsNothing() {
        play("flac.flac")
        waitFor("playing") { player.isPlaying && position() > 300 }
        repeat(3) {
            main { player.pause() }
            Thread.sleep(250)
            val before = main(::position)
            val from = main { player.play(); SystemClock.elapsedRealtime() }
            waitFor("goes on") { position() > before + 100 }
            val (passed, moved) = main { SystemClock.elapsedRealtime() - from to position() - before }
            Log.i("TIMING", "after a pause: $moved ms of music in $passed ms")
            assertTrue("after a pause: $moved ms of music in $passed ms", moved < passed + 60)
        }
    }

    @Test fun aSecondOutputJoinsAndLeavesWhileMusicPlays() {
        play("flac.flac", "flac_24.flac", "mp3.mp3")
        waitFor("playing") { player.isPlaying && position() > 100 }
        main { outputs.pretend(2) }
        waitFor("both in step") { outputs.isInStep("test 0") && outputs.isInStep("test 1") }
        assertRuns("two outputs")

        main { player.pause() }
        Thread.sleep(200)
        val stopped = main(::position)
        Thread.sleep(200)
        assertEquals("stands still", stopped.toDouble(), main(::position).toDouble(), 5.0)
        main { player.play() }
        assertRuns("after a pause")

        main { player.seekTo(0, 1000) }
        waitFor("at the new place") { player.isPlaying && position() in 1000..1900 }
        waitFor("the next song") { player.currentMediaItemIndex == 1 }
        main { outputs.pretend(1) }
        Thread.sleep(400)
        assertRuns("one again")
    }

    @Test fun startsWithTwoOutputs() {
        main { outputs.pretend(3) }
        play("mp3.mp3", "opus.opus")
        waitFor("all in step") { (0..2).all { outputs.isInStep("test $it") } }
        assertRuns("three outputs")
        waitFor("the next song") { player.currentMediaItemIndex == 1 && position() > 100 }
        assertEquals(null, error)
    }

    @Test fun thePhoneItselfIsAnOutput() {
        val all = main { outputs.all.value }
        assertTrue("$all", all.any { it.place == Place.PHONE } && all.count { it.on } == 1 && all.none { it.refused })
        val phone = all.first { it.place == Place.PHONE }
        main { outputs.setVolume(phone.key, 40); outputs.setTrim(phone.key, -900) }
        main { outputs.all.value.first { it.key == phone.key } }.let { assertEquals(40 to -500, it.volume to it.trimMs) }
        main { outputs.setVolume(phone.key, 100); outputs.setTrim(phone.key, 0) }
        main { outputs.set(phone.key, false) }
        assertTrue("one is always on", main { outputs.all.value.count { it.on } == 1 })
    }

    /** Of every file here, in milliseconds. */
    private companion object { const val LENGTH = 3000 }
}
