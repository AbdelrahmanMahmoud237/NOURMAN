// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackEngineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /**
     * Bad files fail within milliseconds, so with a slow main thread mpv is done with the next track
     * before the queue asks for it. Asking again must not play it a second time.
     */
    @Test fun playsEachTrackOnceWhenTheMainThreadIsSlow() {
        val sources = listOf("corrupt.mp3", "empty.flac", "corrupt.mp3", "empty.flac", "flac.flac")
            .mapIndexed { i, name -> PlaybackEngine.Source(i.toLong(), Uri.fromFile(Fixtures.file(name))) }
        val started = CopyOnWriteArrayList<Long>()
        val ready = CountDownLatch(1)
        lateinit var engine: PlaybackEngine
        val listener = object : PlaybackEngine.Listener {
            override fun onStarted(id: Long, entry: Long) {
                started += id
                Thread.sleep(150)
                engine.setNext(entry, sources.getOrNull(id.toInt() + 1))
            }
            override fun onLoaded(id: Long, durationMs: Long?) = Unit
            override fun onReady() = ready.countDown()
            override fun onAnchor(anchor: PlaybackEngine.Anchor) = Unit
            override fun onError(id: Long, message: String) = Unit
            override fun onQueueFinished() = Unit
            override fun onFatal(message: String) = error(message)
        }
        instrumentation.runOnMainSync {
            engine = PlaybackEngine(instrumentation.targetContext, listener, mapOf("ao" to "null"))
            engine.load(sources[0], sources[1], 0, paused = false)
        }
        try {
            assertTrue("the good file never played, started $started", ready.await(15, TimeUnit.SECONDS))
            assertEquals(listOf(0L, 1L, 2L, 3L, 4L), started.toList())
        } finally {
            instrumentation.runOnMainSync(engine::release)
        }
    }
}
