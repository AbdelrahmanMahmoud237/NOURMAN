// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Two players in one app stand for two phones. The messages between them take as long as over Bluetooth. */
@RunWith(AndroidJUnit4::class)
class EnsembleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val handler = Handler(Looper.getMainLooper())
    private val heard = Collections.synchronizedList(mutableListOf<String>())
    /** What lies on both phones. */
    private val songs = ConcurrentHashMap<String, MediaItem>()
    private val scope = MainScope()

    private val host = object : PlaybackHost {
        override fun onPlayed(mediaId: String) = Unit
        override fun onHeard(mediaId: String, startedAt: Long, heardMs: Long, counted: Boolean) { heard += mediaId }
        override fun loadArtwork(uri: Uri, done: (Bitmap?) -> Unit) = done(null)
        override val playerSettings by lazy { PlayerSettings(context) }
        override fun onLeftAt(mediaId: String, positionMs: Long) = Unit
        override suspend fun findItems(mediaIds: List<String>) = mediaIds.map(songs::get)
        override fun onPlayer(player: Player?) = Unit
        override suspend fun findMore(mediaIds: List<String>) = emptyList<MediaItem>()
    }

    private inner class Phone(options: Map<String, String>) {
        val own = MpvPlayer(context, options, host)
        /** What screens and notification show. */
        var shown: Player = own
        val ensemble = PlayerEnsemble(context, own, host, scope, options) { shown = it }
        fun close() { ensemble.close(); own.release() }
    }

    private lateinit var lead: Phone
    private lateinit var guest: Phone
    private val missing = mutableSetOf<String>()
    private var progress: Triple<Phase, Double?, List<Long>>? = null
    private var left = false

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitFor(what: String, seconds: Int = 15, condition: () -> Boolean) {
        val deadline = System.nanoTime() + seconds * 1_000_000_000L
        while (!main(condition)) {
            check(System.nanoTime() < deadline) {
                main { "Timed out: $what ($progress, lead ${lead.own.currentMediaItemIndex} at ${lead.own.currentPosition}, guest ${guest.shown.currentMediaItemIndex} at ${guest.shown.currentPosition})" }
            }
            Thread.sleep(20)
        }
    }

    private fun begin(options: Map<String, String> = mapOf("ao" to "null")) = main { lead = Phone(options); guest = Phone(options) }

    @After fun release() = main { lead.close(); guest.close(); scope.cancel() }

    /** A tone of its own for each song. */
    private fun song(name: String, seconds: Int): MediaItem {
        val file = File(context.cacheDir, "together-$name.wav")
        val rate = 16_000
        val samples = rate * seconds
        if (file.length() != 44L + samples * 2) {
            val bytes = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN)
            bytes.put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(samples * 2)
            val pitch = 200 + name.hashCode().mod(400)
            for (i in 0 until samples) bytes.putShort((sin(2 * PI * pitch * i / rate) * 3000).toInt().toShort())
            file.writeBytes(bytes.array())
        }
        // As the library makes them: the address is only in the request.
        return MediaItem.Builder().setMediaId(name).setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.fromFile(file)).build())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).setDurationMs(seconds * 1000L).build()).build().also { songs[name] = it }.addressed()!!
    }

    private fun play(vararg songs: MediaItem) = main { lead.own.setMediaItems(songs.toList()); lead.own.prepare(); lead.own.play() }

    /** What Bluetooth would do. */
    private fun connect() = main {
        fun send(block: () -> Unit) { handler.postDelayed(block, 20) }
        guest.ensemble.follow(object : Ensemble.Guide {
            override fun onWish(wish: Wish) = send { lead.ensemble.obey(wish) }
            override fun onProgress(phase: Phase, lateMs: Double?, missing: List<Long>) { progress = Triple(phase, lateMs, missing) }
            override fun onLeft() { left = true; lead.ensemble.lead(null) }
        })
        lead.ensemble.lead(object : Ensemble.Audience {
            override fun onProgram(songs: List<Upcoming>) {
                send { guest.ensemble.program(songs.map { if (it.mediaId in missing) it.copy(mediaId = null) else it }) }
            }
            override fun onBeat(beat: Beat) = send { guest.ensemble.beat(beat) }
        })
    }

    private fun MpvPlayer.audible() = engineProperty("audio-pts")?.toDoubleOrNull()?.times(1000)
    private fun FollowPlayer.audible() = engineProperty("audio-pts")?.toDoubleOrNull()?.times(1000)

    /** How much later the second one is heard, as mpv says. The middle of many looks, because a busy emulator is not exact. */
    private fun lateMs(): Double = List(15) {
        Thread.sleep(40)
        val before = System.nanoTime()
        val a = lead.own.audible()
        val b = guest.ensemble.following?.audible()
        val after = System.nanoTime()
        if (a == null || b == null) null else a - b + (after - before) / 2e6
    }.filterNotNull().median()

    private fun assertInStep(what: String, limit: Double = 40.0) {
        waitFor("in step: $what") { progress?.first == Phase.IN_STEP }
        Thread.sleep(2500)
        val late = lateMs()
        Log.i("TIMING", "$what: $late ms, says ${progress?.second}")
        assertTrue("$what: $late ms, says ${progress?.second}", abs(late) < limit)
    }

    @Test fun aSecondPhoneJoinsAndGoesOnWithTheSongs() {
        begin()
        play(song("one", 14), song("two", 12), song("three", 40))
        waitFor("music") { lead.own.isPlaying && lead.own.currentPosition > 1000 }
        connect()
        assertInStep("joined")
        main {
            assertTrue("screens show the other player", guest.shown !== guest.own)
            assertEquals("one", guest.shown.currentMediaItem?.mediaId)
            assertEquals(3, guest.shown.mediaItemCount)
            assertTrue(guest.shown.isPlaying)
        }
        waitFor("the second song") { guest.shown.currentMediaItem?.mediaId == "two" && lead.own.currentMediaItemIndex == 1 && guest.shown.currentPosition > 2000 }
        assertInStep("second song")
        waitFor("the third song", 25) { guest.shown.currentMediaItem?.mediaId == "three" && lead.own.currentMediaItemIndex == 2 && guest.shown.currentPosition > 2000 }
        assertInStep("third song")
        assertTrue("$heard", "one" in heard && "two" in heard)
    }

    @Test fun jumpsPausesAndSkips() {
        begin()
        play(song("long", 60), song("other", 60))
        connect()
        assertInStep("joined")
        main { lead.own.seekTo(40_000) }
        waitFor("jump") { guest.shown.currentPosition in 40_000..50_000 }
        assertInStep("after a jump")
        main { lead.own.pause() }
        waitFor("pause") { !guest.shown.playWhenReady && progress?.first == Phase.PAUSED }
        main { lead.own.play() }
        assertInStep("after a pause")
        main { lead.own.seekToNext() }
        waitFor("next") { guest.shown.currentMediaItem?.mediaId == "other" }
        assertInStep("after a skip")
        main { lead.own.playbackParameters = PlaybackParameters(1.5f) }
        waitFor("speed") { guest.shown.playbackParameters.speed == 1.5f }
        Thread.sleep(2000)
        assertInStep("faster", 60.0)
    }

    @Test fun bothPhonesCanPauseAndSkip() {
        begin()
        play(song("long", 60), song("other", 60), song("third", 60))
        connect()
        assertInStep("joined")
        main { guest.shown.pause() }
        waitFor("pause") { !lead.own.playWhenReady && !guest.shown.playWhenReady }
        main { guest.shown.play() }
        waitFor("play") { lead.own.isPlaying && guest.shown.isPlaying }
        main { guest.shown.seekTo(30_000) }
        waitFor("jump") { lead.own.currentPosition in 30_000..36_000 && guest.shown.currentPosition in 30_000..36_000 }
        main { guest.shown.seekToNext() }
        waitFor("next") { lead.own.currentMediaItemIndex == 1 && guest.shown.currentMediaItem?.mediaId == "other" }
        main { guest.shown.seekToDefaultPosition(guest.shown.currentMediaItemIndex + 1) }
        waitFor("third") { lead.own.currentMediaItemIndex == 2 && guest.shown.currentMediaItem?.mediaId == "third" }
        assertInStep("after all of it")
    }

    @Test fun ownMusicWaitsAndComesBack() {
        begin()
        val mine = song("mine", 30)
        main { guest.own.setMediaItems(listOf(mine, song("mine too", 30)), 1, 7_000); guest.own.prepare(); guest.own.play() }
        waitFor("own music") { guest.own.isPlaying && guest.own.currentPosition > 8000 }
        play(song("long", 60))
        connect()
        waitFor("own music pauses") { !guest.own.isPlaying }
        assertInStep("joined")
        main { guest.ensemble.leave() }
        main {
            assertTrue(guest.shown === guest.own)
            assertEquals(1, guest.own.currentMediaItemIndex)
            assertEquals(2, guest.own.mediaItemCount)
            assertTrue("${guest.own.currentPosition}", guest.own.currentPosition in 7_000..15_000)
            assertTrue("it stays paused", !guest.own.playWhenReady)
            assertNull(guest.ensemble.following)
        }
        assertTrue("the other phone plays on", main { lead.own.isPlaying })
    }

    @Test fun ownMusicEndsIt() {
        begin()
        play(song("long", 60))
        connect()
        assertInStep("joined")
        val mine = song("mine", 30)
        main { guest.shown.run { setMediaItems(listOf(mine), 0, 5_000); prepare(); play() } }
        waitFor("own music") { left && guest.shown === guest.own && guest.own.isPlaying && guest.own.currentPosition in 5_000..12_000 }
        assertEquals("mine", main { guest.own.currentMediaItem?.mediaId })
    }

    @Test fun saysWhatIsMissing() {
        begin()
        missing += "gone"
        play(song("one", 8), song("gone", 6), song("three", 40))
        connect()
        waitFor("the list") { progress?.third?.size == 1 }
        waitFor("the missing song", 20) { progress?.first == Phase.MISSING }
        assertEquals("gone", main { guest.shown.mediaMetadata.title?.toString() })
        waitFor("the next one", 20) { guest.shown.currentMediaItem?.mediaId == "three" }
        assertInStep("after it")
    }

    /** Through the audio system of Android. How exact that is on an emulator says nothing about phones, so this only looks that it works. */
    @Test fun worksWithRealSound() {
        begin(emptyMap())
        play(song("long", 60))
        waitFor("music") { lead.own.isPlaying && lead.own.currentPosition > 1000 }
        connect()
        waitFor("in step", 30) { progress?.first == Phase.IN_STEP }
        Thread.sleep(3000)
        Log.i("TIMING", "with real sound: ${lateMs()} ms, says ${progress?.second}")
        main { lead.own.seekTo(30_000) }
        waitFor("jump") { guest.shown.currentPosition in 30_000..45_000 }
        waitFor("in step again", 30) { progress?.first == Phase.IN_STEP }
        Log.i("TIMING", "with real sound after a jump: ${lateMs()} ms, says ${progress?.second}")
    }
}
