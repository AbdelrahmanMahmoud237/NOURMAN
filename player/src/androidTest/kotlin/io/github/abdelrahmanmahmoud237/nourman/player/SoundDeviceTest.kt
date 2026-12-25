// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.util.Collections
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The equalizer, mixing and sleeping, measured on what mpv really does. */
@RunWith(AndroidJUnit4::class)
class SoundDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var player: MpvPlayer
    private val transitions = Collections.synchronizedList(mutableListOf<Int>())
    private val remembered = Collections.synchronizedList(mutableListOf<Pair<String, Long>>())

    @Before fun create() = main {
        player = MpvPlayer(instrumentation.targetContext, mapOf("ao" to "null"))
        player.onRemember = { id, at -> remembered += id to at }
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) { transitions += player.currentMediaItemIndex }
        })
    }

    @After fun release() = main { player.release() }

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitFor(what: String, seconds: Int = 12, condition: () -> Boolean) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (!main(condition)) {
            check(System.nanoTime() < deadline) {
                main { "Timed out: $what (state ${player.playbackState}, item ${player.currentMediaItemIndex}, at ${player.currentPosition})" }
            }
            Thread.sleep(10)
        }
    }

    private fun item(name: String, album: String? = null, durationMs: Long? = null, leftAt: Long = 0) = MediaItem.Builder().setMediaId(name).setUri(Uri.fromFile(Fixtures.file(name)))
        .setMediaMetadata(MediaMetadata.Builder().setAlbumTitle(album).setDurationMs(durationMs).build())
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setExtras(Bundle().apply { putLong(MpvPlayer.EXTRA_LEFT_AT, leftAt) }).build()).build()

    private fun start(sound: Sound, vararg items: MediaItem) = main {
        player.apply(sound)
        player.setMediaItems(items.toList())
        player.prepare()
        player.play()
    }

    private val tone get() = listOf(Fixtures.file("flac.flac")) // 1000 Hz

    /** The curve on screen is only honest if FFmpeg does the same. */
    @Test fun theEqualizerDoesWhatTheCurveShows() {
        val before = record(tone).level()
        for (band in listOf(
            Band(Shape.PEAK, 1000f, 6f, 1.41f), Band(Shape.PEAK, 1500f, -12f, 1f), Band(Shape.LOW_SHELF, 1200f, -8f, 0.7f),
            Band(Shape.HIGH_SHELF, 900f, -10f, 0.7f), Band(Shape.LOW_SHELF, 900f, 6f, 2f),
        )) {
            val equalizer = Equalizer(true, bands = listOf(band), headroom = false, preamp = -7f)
            val after = record(tone, mapOf("af" to equalizer.filters().graph()))
            assertEquals(null, after.error)
            assertEquals("$band", band.response(1000f, 44100f) - 7, after.level() - before, 0.15)
        }
    }

    @Test fun aRunningEqualizerCanBeAdjusted() {
        val before = record(tone).level()
        val changed = Equalizer(true, List(10) { if (it == 5) -10f else 0f }, headroom = false, preamp = -2f)
        val after = record(tone, mapOf("af" to Equalizer(true).filters().graph())) { handle ->
            for (filter in changed.filters()) for ((key, value) in filter.values)
                assertTrue("$filter $key", Mpv.command(handle, arrayOf("af-command", EQUALIZER, key, value, filter.name)) >= 0)
        }
        assertEquals(changed.response(1000f) - 2, after.level() - before, 0.2)
    }

    /** FFmpeg refuses a 16 kHz band in a file with 8000 samples a second. */
    @Test fun theEqualizerWorksForSlowAndFastFormats() {
        for (name in listOf("amr_nb.amr", "dsd.dsf", "mod.mod", "wav_float.wav")) {
            val result = record(listOf(Fixtures.file(name)), mapOf("af" to Equalizer(true, List(10) { 1f }).filters().graph()))
            assertEquals(name, null, result.error)
            assertTrue("$name is silent", result.level() > 40)
        }
    }

    @Test fun songsStillFollowWithoutAGapWithTheEqualizer() {
        val joined = record(listOf(Fixtures.file("gapless_a.flac"), Fixtures.file("gapless_b.flac")), mapOf("af" to Equalizer(true, List(10) { 2f }).filters().graph()))
        assertEquals(3.0, joined.seconds, 0.002)
        assertTrue("silent samples in a row: ${joined.longestSilence()}", joined.longestSilence() < 24)
    }

    @Test fun pitchAndSpeedChangeOnTheirOwn() {
        val higher = record(tone, mapOf("pitch" to "1.5"))
        assertTrue("tone is not at 1500 Hz", higher.toneShare(1500.0) > 0.9)
        assertEquals(3.0, higher.seconds, 0.15)
        val faster = record(tone, mapOf("speed" to "1.5"))
        assertTrue("tone moved", faster.toneShare(1000.0) > 0.9)
        assertEquals(2.0, faster.seconds, 0.15)
    }

    private fun loudness(spare: Boolean) = (main { player.engineProperty("volume", spare) }?.toDoubleOrNull() ?: 0.0).let { (it / 100).pow(3) }

    /** Two songs of 3 seconds overlap by one: together they stay as loud as one. */
    @Test fun songsAreMixed() {
        start(Sound(crossfade = 5), item("flac.flac"), item("mp3.mp3"))
        waitFor("playing") { player.isPlaying }
        waitFor("second song") { player.currentMediaItemIndex == 1 }
        val from = SystemClock.elapsedRealtime()
        val levels = ArrayList<Pair<Double, Double>>()
        while (SystemClock.elapsedRealtime() - from < 800) { levels += loudness(true) to loudness(false); Thread.sleep(40) }
        val powers = levels.map { (old, new) -> old * old + new * new }
        assertTrue("fades over: $levels", levels.first().first > 0.9 && levels.last().second > 0.75 && levels.zipWithNext().all { (a, b) -> b.second >= a.second - 0.01 })
        assertTrue("together as loud as one: $powers", powers.all { it in 0.8..1.2 })
        assertTrue("still playing", main { player.isPlaying })
        waitFor("the old song is gone") { player.engineProperty("idle-active", true) == "yes" }
        assertEquals(1.0, loudness(false), 0.01)
        waitFor("end") { player.playbackState == Player.STATE_ENDED }
        val overlap = 6000 - (SystemClock.elapsedRealtime() - from + 3000)
        Log.i("TIMING", "crossfade: about $overlap ms less than one after the other")
        assertEquals(listOf(0, 1), transitions.toList())
    }

    @Test fun pausingAndSkippingDuringAMixLeavesOneSong() {
        start(Sound(crossfade = 5), item("flac.flac"), item("mp3.mp3"), item("opus.opus"))
        waitFor("second song") { player.currentMediaItemIndex == 1 }
        main { player.pause() }
        waitFor("the old song is gone") { player.engineProperty("idle-active", true) == "yes" }
        Thread.sleep(200)
        assertEquals(1.0, loudness(false), 0.01)
        assertEquals("yes", main { player.engineProperty("pause") })
        main { player.play() }
        waitFor("plays again") { player.isPlaying }
        main { player.seekTo(1700) }
        waitFor("third song") { player.currentMediaItemIndex == 2 }
        main { player.seekToPreviousMediaItem() }
        waitFor("back") { player.currentMediaItemIndex == 1 && player.isPlaying }
        assertEquals(1.0, loudness(false), 0.01)
        assertEquals(3, main { player.mediaItemCount })
    }

    @Test fun albumsAndBadFilesAreNotMixed() {
        start(Sound(crossfade = 5), item("flac.flac", "Moon"), item("mp3.mp3", "Moon"), item("corrupt.mp3"), item("opus.opus"))
        main { player.seekTo(2000) }
        waitFor("second song") { player.currentMediaItemIndex == 1 && player.isPlaying }
        assertEquals("only one engine", null, main { player.engineProperty("volume", true) })
        waitFor("fourth song") { player.currentMediaItemIndex == 3 && player.isPlaying }
        assertEquals(1.0, loudness(false), 0.01)
        assertEquals(null, main { player.playerError })
    }

    @Test fun theQueueMayChangeWhileTheNextSongGetsReady() {
        start(Sound(crossfade = 5), item("flac.flac"), item("mp3.mp3"), item("opus.opus"))
        waitFor("shortly before the mix") { player.currentPosition > 1650 }
        main { player.removeMediaItem(1) }
        waitFor("the song after the removed one") { player.currentMediaItemIndex == 1 && player.isPlaying }
        assertEquals("opus.opus", main { player.currentMediaItem!!.mediaId })
        waitFor("end") { player.playbackState == Player.STATE_ENDED }
    }

    @Test fun stopsAfterThisSong() {
        start(Sound(crossfade = 5), item("flac.flac"), item("mp3.mp3"))
        var slept = 0
        main { player.onSlept = { slept++ }; player.sleep = Sleep.AfterThisSong; player.seekTo(2000) }
        waitFor("paused at the next song") { !player.playWhenReady && player.currentMediaItemIndex == 1 }
        Thread.sleep(300)
        assertTrue("waits at the beginning", main { player.currentPosition } < 50)
        assertEquals(1, slept)
        main { player.play() }
        waitFor("goes on") { player.isPlaying && player.currentPosition > 200 }
    }

    @Test fun fallsAsleepOnTime() {
        start(Sound(), item("mod.mod"))
        waitFor("playing") { player.isPlaying }
        main { player.sleep = Sleep.At(SystemClock.elapsedRealtime() + 1500) }
        Thread.sleep(900)
        val halfway = loudness(false)
        assertTrue("fades: $halfway", halfway in 0.2..0.95)
        waitFor("paused", 3) { !player.playWhenReady }
        Thread.sleep(150)
        assertEquals("loud again for the next time", 1.0, loudness(false), 0.01)
        assertEquals(null, main { player.sleep })
    }

    @Test fun aCancelledTimerBringsTheSoundBack() {
        start(Sound(), item("mod.mod"))
        waitFor("playing") { player.isPlaying }
        main { player.sleep = Sleep.At(SystemClock.elapsedRealtime() + 2000) }
        Thread.sleep(800)
        main { player.sleep = null }
        Thread.sleep(1600)
        assertTrue(main { player.isPlaying })
        assertEquals(1.0, loudness(false), 0.01)
    }

    /** The files are short, so the queue says they are long. */
    @Test fun longRecordingsGoOnWhereTheyWereLeft() {
        start(Sound(), item("mod.mod", durationMs = 20 * 60_000), item("flac.flac"))
        waitFor("playing") { player.isPlaying }
        assertTrue(main { player.currentPosition } < 1500)
        main { player.setMediaItems(listOf(item("flac.flac"), item("mod.mod", durationMs = 20 * 60_000, leftAt = 3000))); player.seekTo(0, 2500) }
        waitFor("begins where it was left") { player.currentMediaItemIndex == 1 && player.isPlaying }
        assertTrue("at ${main { player.currentPosition }}", main { player.currentPosition } in 2900..4500)
        assertTrue("short songs are not remembered: $remembered", remembered.all { it.first == "mod.mod" })
    }

    @Test fun aRestoredQueueWaitsAndThenGoesOn() {
        main {
            player.restore(listOf(item("flac.flac"), item("mod.mod"), item("mp3.mp3")), intArrayOf(2, 1, 0), 1, 3000, RepeatMode.ALL)
            assertEquals(3, player.mediaItemCount)
            assertEquals(1, player.currentMediaItemIndex)
            assertEquals(3000L, player.currentPosition)
            assertTrue(player.shuffleModeEnabled && !player.isPlaying)
            player.prepare()
            player.play()
        }
        waitFor("plays") { player.isPlaying }
        assertTrue(abs(main { player.currentPosition } - 3000) < 800)
        main { player.shuffleModeEnabled = false }
        assertEquals(listOf("mp3.mp3", "mod.mod", "flac.flac"), main { List(3) { player.getMediaItemAt(it).mediaId } })
    }

    /** An MP3 with an ID3v2.3 tag in front that says how loud it is. */
    private fun tagged(gain: String): File {
        val text = byteArrayOf(0) + "replaygain_track_gain".toByteArray() + 0 + gain.toByteArray()
        val size = 10 + text.size // below 128, where ID3's way to write sizes is the usual one
        val tag = ByteBuffer.allocate(10 + size).put("ID3".toByteArray()).put(3).put(0).put(0).putInt(size)
            .put("TXXX".toByteArray()).putInt(text.size).putShort(0).put(text).array()
        return File(Fixtures.cache, "tagged.mp3").apply { writeBytes(tag + Fixtures.file("mp3.mp3").readBytes()) }
    }

    @Test fun loudnessFromTheFileIsUsed() {
        val file = listOf(tagged("-9.00 dB"))
        val before = record(file).level()
        assertEquals(-9.0, record(file, mapOf("replaygain" to "track")).level() - before, 0.1)
        assertEquals(-5.0, record(file, mapOf("replaygain" to "track", "replaygain-preamp" to "4")).level() - before, 0.1)
        assertEquals(-6.0, record(tone, mapOf("replaygain" to "track", "replaygain-fallback" to "-6")).level() - record(tone).level(), 0.1)
    }

    /** Mixing relies on this: mpv's volume is the cube root of the factor. */
    @Test fun halfTheVolumeIsSixDecibelsLess() {
        val half = record(tone, mapOf("volume" to "${100 * Math.cbrt(0.5)}")).level() - record(tone).level()
        assertEquals(-6.02, half, 0.1)
    }

    @Test fun anotherCoverDoesNotDisturbTheSong() {
        val first = item("flac.flac")
        start(Sound(), first, item("mp3.mp3"))
        waitFor("plays") { player.isPlaying && player.currentPosition > 300 }
        val before = main { player.currentPosition }
        main { player.replaceMediaItems(0, 1, listOf(first.buildUpon().setMediaMetadata(MediaMetadata.Builder().setTitle("New").build()).build())) }
        main {
            assertEquals("New", player.mediaMetadata.title)
            assertEquals(2, player.mediaItemCount)
            assertEquals(Player.STATE_READY, player.playbackState)
            assertTrue(player.currentPosition >= before)
        }
        waitFor("goes on") { player.isPlaying && player.currentPosition > before + 200 }
    }

    @Test fun theQueueIsThereAgainAfterARestart() {
        val folder = File(Fixtures.cache, "queue-test").apply { deleteRecursively(); mkdirs() }
        val file = File(folder, "queue")
        val names = listOf("flac.flac", "gone.mp3", "mod.mod", "mp3.mp3")
        fun entry(name: String) = item(name).let { it.buildUpon().setRequestMetadata(it.requestMetadata.buildUpon().setMediaUri(it.localConfiguration!!.uri).build()).build() }
        suspend fun find(ids: List<String>) = ids.map { if (it == "gone.mp3") null else entry(it) }
        val scope = MainScope()
        var store = main { QueueStore(file, player, scope, ::find) }
        waitFor("nothing was saved") { store.saved.isCompleted }
        main {
            player.setMediaItems(names.map { if (it == "gone.mp3") item("opus.opus").buildUpon().setMediaId(it).build() else item(it) }, 2, 4000)
            player.repeatMode = Player.REPEAT_MODE_ALL
        }
        Thread.sleep(800)
        main { player.seekTo(2, 5000); store.close(); player.release() }

        main { player = MpvPlayer(instrumentation.targetContext, mapOf("ao" to "null")) }
        store = main { QueueStore(file, player, scope, ::find) }
        waitFor("the queue is back") { player.mediaItemCount == 3 }
        main {
            assertEquals("mod.mod", player.currentMediaItem!!.mediaId)
            assertEquals(5000L, player.currentPosition)
            assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
            player.prepare()
            player.play()
        }
        waitFor("goes on") { player.isPlaying && player.currentPosition > 5000 }

        // When all was heard, playing begins with the last song again.
        main { player.repeatMode = Player.REPEAT_MODE_OFF; player.seekToDefaultPosition(2) }
        waitFor("the last song") { player.isPlaying && player.duration > 0 }
        main { player.seekTo(player.duration - 300) }
        waitFor("the end") { player.playbackState == Player.STATE_ENDED }
        assertTrue(main { player.currentPosition } > 500)
        Thread.sleep(800)
        main { store.close(); player.release(); player = MpvPlayer(instrumentation.targetContext, mapOf("ao" to "null")) }
        store = main { QueueStore(file, player, scope, ::find) }
        waitFor("the queue is back again") { player.mediaItemCount == 3 }
        main { assertEquals(2, player.currentMediaItemIndex); assertEquals(0L, player.currentPosition); player.prepare(); player.play() }
        waitFor("it plays") { player.isPlaying && player.playerError == null }
        main { store.close(); scope.cancel() }

        File(folder, "queue").writeBytes(byteArrayOf(0, 0, 0, 1, 9))
        val scope2 = MainScope()
        store = main { QueueStore(file, player, scope2, ::find) }
        waitFor("a damaged file is left alone") { store.saved.isCompleted }
        main { store.close(); scope2.cancel() }
    }
}
