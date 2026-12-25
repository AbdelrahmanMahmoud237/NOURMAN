// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.benchmark

import android.os.Build
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File

internal const val APP = "io.github.abdelrahmanmahmoud237.nourman"

/** Lets the app see music, and puts some there if the phone has none. A library that is there already is left alone. */
internal fun prepare() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val device = UiDevice.getInstance(instrumentation)
    device.executeShellCommand("pm grant $APP android.permission.${if (Build.VERSION.SDK_INT >= 33) "READ_MEDIA_AUDIO" else "READ_EXTERNAL_STORAGE"}")
    if (device.executeShellCommand("ls /sdcard/Music").isNotBlank()) return
    val folder = instrumentation.context.getExternalFilesDir(null)!!
    device.executeShellCommand("mkdir -p /sdcard/Music/Benchmark")
    for (name in listOf("flac.flac", "mp3.mp3", "opus.opus", "vorbis.ogg", "aac.m4a", "gapless_a.flac", "gapless_b.flac", "wav_16.wav")) {
        val file = File(folder, name)
        instrumentation.context.assets.open(name).use { from -> file.outputStream().use(from::copyTo) }
        repeat(25) { device.executeShellCommand("cp ${file.path} /sdcard/Music/Benchmark/$it-$name") }
    }
    device.executeShellCommand("content call --uri content://media --method scan_volume --arg external_primary")
}

private const val WAIT_MS = 10_000L

internal fun MacrobenchmarkScope.tap(what: BySelector) {
    val found = device.wait(Until.findObject(what), WAIT_MS) ?: error("Not on screen: $what")
    found.click()
    device.waitForIdle()
}

/** Until the list shows songs, which takes a scan after the first start. */
internal fun MacrobenchmarkScope.waitForSongs() {
    check(device.wait(Until.hasObject(By.textContains(":0")), 60_000)) { "No songs in the list" }
}

/** Down and up again. A short list, such as few albums, does not scroll and is left as it is. */
internal fun MacrobenchmarkScope.fling(times: Int = 2) {
    for (direction in listOf(Direction.DOWN, Direction.UP)) repeat(times) { flingOnce(direction) }
}

private fun MacrobenchmarkScope.flingOnce(direction: Direction, tries: Int = 3) {
    val list = device.wait(Until.findObject(By.scrollable(true)), 2000) ?: return
    try {
        // Away from the edges, where Android has gestures of its own.
        list.setGestureMargin(device.displayWidth / 5)
        list.fling(direction)
    } catch (e: StaleObjectException) {
        // The list was replaced in the meantime, for example because the scan found songs.
        if (tries > 1) flingOnce(direction, tries - 1) else throw e
    }
    device.waitForIdle()
}

/** Once around the app, by everything people use every day. Begins with the list of songs. */
internal fun MacrobenchmarkScope.lookAround() {
    fling()
    tap(By.desc("Search"))
    (device.wait(Until.findObject(By.clazz("android.widget.EditText")), WAIT_MS) ?: error("No field to search")).text = "a"
    device.waitForIdle()
    tap(By.desc("Back"))
    tap(By.text("Albums"))
    fling(1)
    tap(By.text("Songs"))
    tap(By.textContains(":0"))
    // The small player lies above the tabs, with its button for the next song at the end.
    val next = device.wait(Until.findObject(By.desc("Next")), WAIT_MS) ?: error("Nothing plays")
    device.click(device.displayWidth / 3, next.visibleCenter.y)
    tap(By.desc("Open lyrics"))
    tap(By.desc("Close lyrics"))
    tap(By.desc("Queue"))
    tap(By.desc("Close queue"))
    tap(By.desc("Next"))
    tap(By.desc("Close player"))
}
