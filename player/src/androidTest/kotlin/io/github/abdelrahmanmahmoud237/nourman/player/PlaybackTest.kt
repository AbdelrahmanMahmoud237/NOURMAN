// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.graphics.Bitmap
import android.net.Uri
import android.system.Os
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections

@RunWith(AndroidJUnit4::class)
class PlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var player: MpvPlayer
    private val transitions = Collections.synchronizedList(mutableListOf<Int>())

    @Before fun create() = main {
        player = MpvPlayer(instrumentation.targetContext, mapOf("ao" to "null"))
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                transitions += player.currentMediaItemIndex
            }
        })
    }

    @After fun release() = main { player.release() }

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 15_000_000_000
        while (!main(condition)) {
            check(System.nanoTime() < deadline) {
                main { "Timed out: $what (state ${player.playbackState}, item ${player.currentMediaItemIndex}, " +
                    "at ${player.currentPosition}, error ${player.playerError?.message})" }
            }
            Thread.sleep(20)
        }
    }

    private fun start(vararg names: String, play: Boolean = true) {
        val items = names.map { MediaItem.fromUri(Uri.fromFile(Fixtures.file(it))) }
        main { player.setMediaItems(items); player.prepare(); if (play) player.play() }
    }

    @Test fun flacPlaysWithoutAGap() = assertGapless("gapless_a.flac", "gapless_b.flac")
    @Test fun mp3PlaysWithoutAGap() = assertGapless("gapless_a.mp3", "gapless_b.mp3")

    private fun assertGapless(a: String, b: String) {
        val joined = record(Fixtures.file(a), Fixtures.file(b))
        assertNull(joined.error)
        assertEquals("total length", 3.0, joined.seconds, 0.002)
        assertTrue("silent samples in a row: ${joined.longestSilence()}", joined.longestSilence() < 24)
        assertTrue("tone at the join", joined.toneShare(1000.0) > 0.98)
    }

    /** Songs from a CUE sheet share a file. Each must look like a file of its own. */
    @Test fun playsPartsOfAFileAsSongs() {
        val uri = Uri.fromFile(Fixtures.file("cue_album.wav"))
        fun part(startMs: Long, endMs: Long?) = MediaItem.Builder().setUri(uri).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs)
                .apply { endMs?.let(::setEndPositionMs) }.build(),
        ).build()
        main { player.setMediaItems(listOf(part(0, 2000), part(2000, null))); player.prepare(); player.play() }
        waitFor("first part") { player.isPlaying }
        assertEquals(2000L, main { player.duration })
        main { player.seekTo(1500) }
        waitFor("second part") { player.currentMediaItemIndex == 1 && player.isPlaying }
        waitFor("length of the second part") { player.duration == 2000L }
        assertTrue("position counts from the part's start", main { player.currentPosition } < 1000)
        main { player.seekTo(1000) }
        waitFor("seek inside the part") { player.isPlaying && player.currentPosition in 1000..1900 }
        waitFor("end") { player.playbackState == Player.STATE_ENDED }
        assertEquals(listOf(0, 1), transitions.toList())
    }

    @Test fun playsTheQueueInOrderAndEnds() {
        start("flac.flac", "mp3.mp3", "opus.opus")
        main { player.playbackParameters = PlaybackParameters(4f) }
        waitFor("end of queue") { player.playbackState == Player.STATE_ENDED }
        assertEquals(listOf(0, 1, 2), transitions.toList())
        main { assertNull(player.playerError) }
    }

    /**
     * Catches a position that is off by a buffer's length (350 to 500 ms) after a gapless change.
     * It cannot show finer accuracy: single readings vary by up to about 110 ms here, even within
     * one track, because the simulated output advances in bursts. Hence the median and the limit.
     */
    @Test fun positionStaysCloseAfterAnAutomaticTrackChange() {
        start("flac.flac", "mp3.mp3")
        main { player.seekTo(1500) }
        waitFor("second track") { player.currentMediaItemIndex == 1 }
        Thread.sleep(500)
        // Position minus time passed: constant while the calculation is right.
        fun offset() = main { player.currentPosition - System.nanoTime() / 1e6 }
        val calculated = offset()
        val measured = List(15) {
            main { player.resync() }
            Thread.sleep(70)
            offset()
        }.sorted()[7]
        assertEquals("calculated position is off", measured, calculated, 150.0)
    }

    @Test fun pausesSeeksAndReportsPosition() {
        start("flac.flac", play = false)
        waitFor("ready") { player.playbackState == Player.STATE_READY }
        main { assertEquals(3000L, player.duration); player.seekTo(2000) }
        Thread.sleep(400)
        main { assertEquals("paused position", 2000.0, player.currentPosition.toDouble(), 60.0); player.play() }
        waitFor("position moves") { player.currentPosition > 2200 }
        waitFor("end") { player.playbackState == Player.STATE_ENDED }
    }

    /** The answer to the first jump arrives after the second was asked for, and must not win over it. */
    @Test fun theLastOfTwoQuickJumpsWins() {
        start("flac.flac")
        waitFor("playing") { player.isPlaying }
        repeat(8) {
            main { player.seekTo(2400); player.seekTo(0) }
            repeat(25) { Thread.sleep(8); assertTrue("jumped back", main { player.currentPosition } < 1500) }
        }
    }

    @Test fun skipsForwardAndBack() {
        start("flac.flac", "mp3.mp3", "opus.opus")
        waitFor("ready") { player.playbackState == Player.STATE_READY }
        main { player.seekToNext(); player.seekToNext() }
        waitFor("third item plays") { player.currentMediaItemIndex == 2 && player.isPlaying }
        main { player.seekToPreviousMediaItem() }
        waitFor("second item plays") { player.currentMediaItemIndex == 1 && player.isPlaying }
    }

    @Test fun repeatOneRestartsTheTrack() {
        start("flac.flac")
        main { player.repeatMode = Player.REPEAT_MODE_ONE; player.seekTo(2500) }
        waitFor("past 2.5 s") { player.currentPosition > 2500 }
        waitFor("restarted") { player.isPlaying && player.currentPosition in 1..1500 }
    }

    @Test fun skipsFilesThatCannotBePlayed() {
        start("corrupt.mp3", "empty.flac", "flac.flac")
        waitFor("good file plays") { player.currentMediaItemIndex == 2 && player.isPlaying }
        main { assertNull(player.playerError) }
    }

    /** Bad files fail faster than the next one can be queued, which must not strand the player. */
    @Test fun survivesManyBadFilesInARow() = repeat(5) {
        val bad = Array(12) { if (it % 2 == 0) "corrupt.mp3" else "empty.flac" }
        start(*bad, "flac.flac")
        waitFor("good file plays") { player.currentMediaItemIndex == bad.size && player.isPlaying }
        main { assertNull(player.playerError) }
    }

    @Test fun reportsAnErrorWhenNothingPlays() {
        start("corrupt.mp3", "empty.flac")
        waitFor("error") { player.playerError != null }
        main { assertNotNull(player.playerError); assertEquals(Player.STATE_IDLE, player.playbackState) }
    }

    /** As when a memory card with thousands of songs is taken out. */
    @Test fun doesNotRunThroughAQueueThatIsGone() {
        val gone = List(500) { MediaItem.fromUri("file:///storage/0000-0000/$it.mp3") }
        main { player.setMediaItems(listOf(MediaItem.fromUri(Uri.fromFile(Fixtures.file("flac.flac")))) + gone, 0, 0); player.prepare(); player.play() }
        waitFor("error") { player.playerError != null }
        main { assertEquals("waits at the first song that is gone", 1, player.currentMediaItemIndex) }
        // When the songs are back, one tap goes on.
        main { player.seekToDefaultPosition(0); player.prepare(); player.play() }
        waitFor("plays again") { player.isPlaying && player.playerError == null }
    }

    /** A card that was put back gives its files new addresses, but the queue still has the old ones. */
    @Test fun findsSongsThatMoved() {
        val context = instrumentation.targetContext
        val host = object : PlaybackHost {
            override fun onPlayed(mediaId: String) = Unit
            override fun loadArtwork(uri: Uri, done: (Bitmap?) -> Unit) = done(null)
            override val playerSettings get() = error("not used")
            override fun onLeftAt(mediaId: String, positionMs: Long) = Unit
            override suspend fun findItems(mediaIds: List<String>) = mediaIds.map { if (it == "7") MediaItem.fromUri(Uri.fromFile(Fixtures.file("flac.flac"))) else null }
        }
        fun gone(id: String) = MediaItem.Builder().setMediaId(id).setUri("content://media/external/audio/media/99999$id").build()
        main {
            player.release()
            player = MpvPlayer(context, mapOf("ao" to "null"), host)
            player.setMediaItems(listOf(gone("7"), gone("8"))); player.prepare(); player.play()
        }
        waitFor("the song plays from its new place") { player.isPlaying && player.currentMediaItemIndex == 0 }
        waitFor("a song that is nowhere is an error") { player.playerError != null }
    }

    /** Android ends apps that keep files on a card open while it is taken out. */
    @Test fun letsGoOfACardBeforeItIsGone() {
        val folder = Fixtures.file("flac.flac").parentFile!!
        start("wav_16.wav", "flac.flac")
        waitFor("playing") { player.isPlaying && player.currentPosition > 300 }
        fun open() = File("/proc/self/fd").listFiles().orEmpty().mapNotNull { runCatching { Os.readlink(it.path) }.getOrNull() }.filter { it.endsWith("wav_16.wav") }
        assertTrue(open().toString(), open().isNotEmpty())
        main { player.onEject("some-other-card") }
        assertTrue(main { player.isPlaying })
        main { player.onEject(folder.name) }
        waitFor("the file is closed") { open().isEmpty() }
        val at = main { player.currentPosition }
        main { assertEquals(false, player.playWhenReady); assertTrue("$at", at > 300); assertEquals(0, player.currentMediaItemIndex) }
        main { player.prepare(); player.play() }
        waitFor("goes on") { player.isPlaying }
        main { assertTrue("from there: ${player.currentPosition}", player.currentPosition >= at) }
    }

    @Test fun removingTheCurrentItemPlaysTheNext() {
        start("flac.flac", "mp3.mp3")
        waitFor("playing") { player.isPlaying }
        main { player.removeMediaItem(0) }
        waitFor("remaining item plays") { player.mediaItemCount == 1 && player.isPlaying }
        main { assertTrue(player.currentMediaItem!!.localConfiguration!!.uri.path!!.endsWith("mp3.mp3")) }
    }
}
