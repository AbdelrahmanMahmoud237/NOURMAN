// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The queue as the screens see it, with the real player behind it. */
@RunWith(AndroidJUnit4::class)
class PlayerConnectionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun songs(count: Int): List<Song> {
        val rate = 8000
        val bytes = rate * 60 * 2
        val file = File(context.cacheDir, "silence.wav")
        file.writeBytes(
            ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(36 + bytes)
                .put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(bytes).array(),
        )
        return List(count) { Song(it + 1L, "S$it", null, null, 60_000, "pcm", null, Uri.fromFile(file).toString(), 0, null, null) }
    }

    @Test fun theQueueCanBeEditedAndRepaired() = runBlocking {
        withContext(Dispatchers.Main) {
            val scope = CoroutineScope(Dispatchers.Main)
            val player = PlayerConnection(context, scope)
            fun state() = player.state.value
            fun titles() = List(state().count) { player.itemAt(it)?.title?.drop(1)?.toInt() }
            suspend fun until(what: String, check: () -> Boolean) =
                assertNotNull("$what: ${state()} ${titles()}", withTimeoutOrNull(10_000) { while (!check()) delay(20) })
            /** Waits for the service, whose answer must not differ from what the screen already shows. */
            suspend fun settled(what: String, check: () -> Boolean) { until(what, check); delay(400); assertTrue("$what did not last", check()) }
            try {
                player.send(PlayerAction.PlaySongs(songs(6), 2))
                settled("plays") { state().isPlaying && state().currentIndex == 2 && state().count == 6 }
                assertEquals("each entry has its own key", 6, List(6) { player.itemAt(it)!!.key }.toSet().size)

                player.send(PlayerAction.Move(2, 5))
                assertEquals("shown at once", listOf(0, 1, 3, 4, 5, 2), titles())
                settled("the song moved along") { state().currentIndex == 5 && titles() == listOf(0, 1, 3, 4, 5, 2) }
                player.send(PlayerAction.Move(5, 0))
                settled("moved to the front") { state().currentIndex == 0 && titles() == listOf(2, 0, 1, 3, 4, 5) }

                player.send(PlayerAction.Remove(3))
                settled("removed") { titles() == listOf(2, 0, 1, 4, 5) }
                assertEquals("S3", player.removed.value?.title)
                player.send(PlayerAction.Undo)
                settled("back in place") { titles() == listOf(2, 0, 1, 3, 4, 5) && state().currentIndex == 0 }
                assertEquals(null, player.removed.value)

                player.send(PlayerAction.Next)
                assertEquals("skipping shows at once", "S0", state().current?.title)
                settled("next") { state().currentIndex == 1 && state().isPlaying }
                player.send(PlayerAction.SeekTo(30_000))
                assertTrue(player.positionMs() >= 30_000)
                player.send(PlayerAction.Previous)
                settled("back to the start of the song") { state().currentIndex == 1 && player.positionMs() < 5_000 }

                player.send(PlayerAction.ToggleShuffle)
                settled("shuffled around the current song") { state().shuffled && state().currentIndex == 0 && state().current?.title == "S0" }
                assertEquals((0..5).toSet(), titles().toSet())
                player.send(PlayerAction.ToggleShuffle)
                settled("the old order is back") { !state().shuffled && titles() == listOf(2, 0, 1, 3, 4, 5) && state().currentIndex == 1 }

                player.send(PlayerAction.PlayPause)
                settled("paused") { !state().isPlaying }
                player.send(PlayerAction.SkipTo(4))
                settled("a swipe does not start playback") { state().currentIndex == 4 && !state().isPlaying }

                player.send(PlayerAction.SeekTo(12_000))
                player.send(PlayerAction.Clear)
                settled("empty") { state().count == 0 && state().current == null }
                player.send(PlayerAction.Undo)
                settled("everything is back") { state().count == 6 && state().currentIndex == 4 && player.positionMs() in 11_000..13_000 }
                assertNotEquals(0L, state().current?.key)
            } finally {
                player.send(PlayerAction.Clear)
                delay(200)
                player.release()
                scope.cancel()
            }
        }
    }
}
