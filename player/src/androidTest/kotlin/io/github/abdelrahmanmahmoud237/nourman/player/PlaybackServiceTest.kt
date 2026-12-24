// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The real service with the real audio output, driven the way the app and the system drive it. */
@RunWith(AndroidJUnit4::class)
class PlaybackServiceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var controller: MediaController

    @Before fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).setApplicationLooper(context.mainLooper).buildAsync()
        controller = future.get(10, TimeUnit.SECONDS)
    }

    @After fun disconnect() = instrumentation.runOnMainSync {
        controller.stop()
        controller.clearMediaItems()
        controller.release()
    }

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 15_000_000_000
        while (!condition()) {
            check(System.nanoTime() < deadline) {
                "Timed out: $what " + main { "(state ${controller.playbackState}, at ${controller.currentPosition}, " +
                    "error ${controller.playerError?.message})" }
            }
            Thread.sleep(50)
        }
    }

    private fun item(name: String): MediaItem {
        val uri = Uri.fromFile(Fixtures.file(name))
        return MediaItem.Builder().setMediaId(name)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build()).build()
    }

    @Test fun playsInTheForegroundWithANotification() {
        main { controller.setMediaItems(listOf(item("mod.mod"), item("wav_16.wav"))); controller.prepare(); controller.play() }
        waitFor("sound is moving") { main { controller.isPlaying && controller.currentPosition > 500 } }
        assertEquals(7680.0, main { controller.duration }.toDouble(), 100.0)

        val notifications = context.getSystemService(NotificationManager::class.java)
        waitFor("foreground notification") {
            notifications.activeNotifications.any { it.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0 }
        }
        main { controller.pause() }
        waitFor("paused") { main { !controller.isPlaying } }
        val at = main { controller.currentPosition }
        Thread.sleep(300)
        assertTrue("position moved while paused", main { controller.currentPosition } - at < 50)

        main { controller.seekToNext(); controller.play() }
        waitFor("second track plays to its end") {
            main { controller.currentMediaItemIndex == 1 && controller.playbackState == Player.STATE_ENDED }
        }
    }
}
