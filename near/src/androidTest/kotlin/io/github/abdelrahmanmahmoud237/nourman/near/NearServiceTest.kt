// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The app goes on while it is connected, tells so, and stops afterwards. */
@RunWith(AndroidJUnit4::class)
class NearServiceTest {
    private val street = Street()
    private val here = street.phone("Here", main = Dispatchers.Main)
    private val there = street.phone("There")
    private val notes = app.getSystemService(NotificationManager::class.java)

    @Before fun prepare() {
        if (Build.VERSION.SDK_INT >= 31) allow("BLUETOOTH_CONNECT")
        if (Build.VERSION.SDK_INT >= 33) allow("POST_NOTIFICATIONS")
        app.phone = here
        here.onLinked = { NearService.start(app) }
    }

    @After fun close() { street.close(); waitFor("the end of the service") { !runs } }

    @Suppress("DEPRECATION") // It still tells about the services of this app.
    private val service get() = app.getSystemService(ActivityManager::class.java).getRunningServices(100).find { it.service.className == NearService::class.java.name }
    private val runs get() = service != null
    private fun texts() = notes.activeNotifications.filter { it.packageName == app.packageName }.map { it.notification.extras.run { "${getCharSequence(Notification.EXTRA_TITLE)}: ${getCharSequence(Notification.EXTRA_TEXT)}" } }
    private fun waitForText(part: String) = try { waitFor(part) { texts().any { part in it } } } catch (e: IllegalStateException) { throw AssertionError("${e.message}, instead of ${texts()}") }

    private fun link() {
        there.on { there.near.open() }
        here.on { here.near.open(); here.near.call(Phone("There", "There")) }
        here.await("the connection") { peer == "There" }
        waitFor("a service that Android leaves alone") { service?.foreground == true }
        waitForText("Linked with There")
    }

    @Test fun runsAsLongAsThereIsAConnection() {
        link()
        // Far enough away that nobody can call for a while: a connection that comes back at once is not worth a word.
        there.radio.isFar = true
        street.airs.last().cut()
        waitForText("Looking for There")
        there.radio.isFar = false
        there.await("the way back") { peer == "Here" }
        waitForText("Linked with There")
        // The button in the notification.
        notes.activeNotifications.first { it.notification.actions?.size == 1 }.notification.actions[0].actionIntent.send()
        there.await("the end") { peer == null }
        waitFor("the end of the service") { !runs }
        waitFor("no notifications") { texts().isEmpty() }
    }

    @Test fun asksWhoeverDoesNotLook() {
        link()
        there.on { there.near.invite() }
        waitForText("There would like to play together")
        here.on { here.near.answer(true) }
        waitForText("Playing together with There")
        waitFor("no question any more") { texts().none { "would like" in it } }
    }

    @Test fun showsHowFarTheSongsAre() {
        street.bytesPerSecond = 200_000
        link()
        val songs = List(3) { Tune(it + 1L, "Song $it.mp3", Random(it).nextBytes(300_000)) }
        there.music += songs
        there.on { there.near.choose(songs.map { it.id }) }
        there.await("the tray") { tray != null }
        there.on { there.near.sendTray() }
        waitForText("There would like to send you 3 songs")
        here.on { here.near.answer(true) }
        waitForText("Receiving song 2 of 3")
        here.await("all songs", ms = 20_000) { receiving?.stage == Transfer.Stage.DONE }
        assertEquals(songs.map { it.name }, here.shelf.kept.keys.toList())
        waitFor("no songs any more") { texts().none { "Receiving" in it } }
    }
}
