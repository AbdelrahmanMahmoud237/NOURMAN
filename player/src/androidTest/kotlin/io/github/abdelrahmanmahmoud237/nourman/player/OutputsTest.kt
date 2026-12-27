// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        waitFor("mpv is gone") { Thread.getAllStackTraces().keys.none { it.name == "nourman-events" } }
    }

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitFor(what: String, seconds: Int = 12, condition: () -> Boolean) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (!main(condition)) {
            check(System.nanoTime() < deadline) { main { "Timed out: $what (state ${player.playbackState}, at ${position()}, ${outputs.tracks.size} tracks: ${outputs.tracks.toList()}, ${player.playerError})" } }
            Thread.sleep(10)
        }
    }

    private fun play(vararg names: String) = play(names.map(Fixtures::file))
    private fun play(files: List<File>) = main {
        player.setMediaItems(files.map { MediaItem.Builder().setMediaId(it.name).setUri(Uri.fromFile(it)).build() })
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
        play(listOf(Fixtures.tone("outputs", LONG), Fixtures.file("flac_24.flac"), Fixtures.file("mp3.mp3")))
        waitFor("playing") { player.isPlaying && position() > 100 }
        main { outputs.pretend(2) }
        waitFor("both in step") { outputs.isInStep("test 0") && outputs.isInStep("test 1") }
        Log.i("TIMING", "two outputs: ${outputs.tracks.toList()}")
        assertRuns("two outputs")

        main { player.pause() }
        // mpv's clock goes on until it has passed what lay in the buffer, although nobody hears that before the music goes on.
        Thread.sleep(600)
        val stopped = main(::position)
        Thread.sleep(200)
        assertEquals("stands still", stopped.toDouble(), main(::position).toDouble(), 5.0)
        main { player.play() }
        assertRuns("after a pause")

        main { player.seekTo(0, LONG * 1000L - 2000) }
        waitFor("at the new place") { player.isPlaying && position() in LONG * 1000 - 2000..LONG * 1000 - 200 }
        // It has another format, so all outputs are made anew.
        waitFor("the next song") { player.currentMediaItemIndex == 1 && position() in 100..2000 }
        main { outputs.pretend(1) }
        Thread.sleep(400)
        assertRuns("one again")
    }

    @Test fun startsWithTwoOutputs() {
        main { outputs.pretend(3) }
        play(listOf(Fixtures.tone("outputs", LONG), Fixtures.file("opus.opus")))
        waitFor("all in step") { (0..2).all { outputs.isInStep("test $it") } }
        assertRuns("three outputs")
        main { player.seekToNextMediaItem() }
        waitFor("the next song") { player.currentMediaItemIndex == 1 && position() > 100 }
        assertEquals(null, error)
    }

    /**
     * mpv begins the next write sooner than another thread can wake up. If it does not let that one in between, the second output never
     * comes. This one writes without any pause at all, and stops and starts while the outputs change.
     */
    @Test fun aBusyWriterLetsASecondOutputIn() = repeat(16) { round ->
        main { outputs.pretend(1) }
        val format = AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
        val buffer = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = SplitTrack(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build(), format, buffer, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE)
        val goesOn = AtomicBoolean(true)
        val piece = ByteBuffer.allocateDirect(RATE / 200 * 4)
        val writer = thread { while (goesOn.get()) { piece.clear(); track.write(piece, piece.capacity(), AudioTrack.WRITE_BLOCKING) } }
        fun heard(what: String) = track.playbackHeadPosition.let { from -> waitFor("$what, round $round: $track") { track.playbackHeadPosition > from + RATE / 50 } }
        try {
            track.play()
            heard("begins")
            main { outputs.pretend(2) }
            if (round % 2 == 0) waitFor("a second output, round $round", seconds = 4) { "test 1" in track.toString() } else Thread.sleep(round / 2L)
            track.pause()
            track.play()
            heard("goes on")
            waitFor("still two outputs, round $round", seconds = 4) { "test 1" in track.toString() }
        } finally {
            goesOn.set(false)
            track.stop()
            writer.join(3000)
            track.release()
        }
        assertFalse("the writer ends, round $round", writer.isAlive)
    }

    /** mpv makes a new output for each format. If one of them does not let go of the old one, there is no sound ever again. */
    @Test fun changesTheFormatAtAnyMoment() {
        play("flac.flac", "flac_24.flac", "mp3.mp3", "opus.opus")
        waitFor("playing") { player.isPlaying && position() > 100 }
        repeat(24) { round ->
            if (round == 12) main { outputs.pretend(2) }
            main { player.seekToNextMediaItem() }
            Thread.sleep(round % 12 * 23L)
        }
        val index = main { player.currentMediaItemIndex }
        waitFor("still plays") { player.isPlaying && player.currentMediaItemIndex == index && position() > 300 }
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

    private companion object {
        /** Of the short files, in milliseconds. */
        const val LENGTH = 3000
        /** Of the long one, in seconds: until all is in step on a slow emulator. */
        const val LONG = 40
        const val RATE = 48_000
    }
}
