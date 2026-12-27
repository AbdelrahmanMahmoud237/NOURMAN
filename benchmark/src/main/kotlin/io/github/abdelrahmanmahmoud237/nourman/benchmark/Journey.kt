// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.benchmark

import android.graphics.Point
import android.os.Build
import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.util.regex.Pattern

internal const val APP = "io.github.abdelrahmanmahmoud237.nourman"

/** The length of a song. Only in the app, because the clock of the phone also says things like 18:02. */
internal val SONG: BySelector = By.pkg(APP).text(Pattern.compile("[0-9:]*[0-9]:[0-9]{2}"))

/** The first page, once it knows songs. */
internal val HOME: BySelector = By.desc("Play tonight's mix")

/** Lets the app see music, and puts some there if the phone has none. A library that is there already is left alone. */
internal fun prepare() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val device = UiDevice.getInstance(instrumentation)
    device.executeShellCommand("pm grant $APP android.permission.${if (Build.VERSION.SDK_INT >= 33) "READ_MEDIA_AUDIO" else "READ_EXTERNAL_STORAGE"}")
    if (device.executeShellCommand("ls /sdcard/Music").isNotBlank()) return
    val folder = File(instrumentation.context.getExternalFilesDir(null)!!, "Benchmark").apply { mkdirs() }
    val sound = withoutTag(instrumentation.context.assets.open("mp3.mp3").use { it.readBytes() })
    repeat(SONGS) { File(folder, "$it.mp3").writeBytes(tag(it) + lasting(sound, 60 + it * 7 % 40)) }
    device.executeShellCommand("cp -r ${folder.path} /sdcard/Music/")
    device.executeShellCommand("content call --uri content://media --method scan_volume --arg external_primary")
}

private const val SONGS = 240
private val WORDS = "paper river glass signal echo harbor velvet orbit dust copper winter neon hollow tide window".split(' ')

private fun withoutTag(mp3: ByteArray): ByteArray {
    if (String(mp3, 0, 3, Charsets.ISO_8859_1) != "ID3") return mp3
    val size = (6..9).fold(0) { sum, i -> (sum shl 7) + mp3[i] }
    return mp3.copyOfRange(10 + size, mp3.size)
}

/** The same three seconds of [mp3], in a file that says it lasts for [seconds]. The app would not put three seconds into a mix. */
private fun lasting(mp3: ByteArray, seconds: Int): ByteArray {
    val info = String(mp3, 0, 200, Charsets.ISO_8859_1).indexOf("Info")
    check(info > 0) { "The file does not say how long it is" }
    // The name is followed by four bytes that say what comes, and then by the number of frames.
    return mp3.copyOf().also { ByteBuffer.wrap(it).putInt(info + 8, seconds * 44_100 / 1152) }
}

/** An ID3 tag with made-up names and lyrics, so that lists, albums and the search in lyrics have something to do. */
private fun tag(song: Int): ByteArray {
    fun words(from: Int, count: Int) = (0 until count).joinToString(" ") { WORDS[(from * 7 + it * (3 + from % 4)) % WORDS.size] }
    fun number(n: Int) = ByteBuffer.allocate(4).putInt(n).array()
    fun frame(id: String, before: ByteArray, text: String): ByteArray {
        val body = before + text.toByteArray(Charsets.ISO_8859_1)
        return id.toByteArray() + number(body.size) + ByteArray(2) + body
    }
    val latin = byteArrayOf(0)
    val lyrics = (0 until 30).joinToString("\n") { "[00:%02d.00]%s".format(Locale.ROOT, it, words(song + it, 6)) }
    val frames = frame("TIT2", latin, words(song, 2) + " $song") + frame("TPE1", latin, words(song / 12, 1) + " band") +
        frame("TALB", latin, words(song / 8, 2)) + frame("USLT", latin + "eng".toByteArray() + 0, lyrics)
    val size = ByteArray(4) { (frames.size shr (21 - 7 * it) and 0x7F).toByte() }
    return "ID3".toByteArray() + byteArrayOf(3, 0, 0) + size + frames
}

private const val WAIT_MS = 10_000L

/** Taps [what] once it has come to rest, because pages and panels move when they open. */
internal fun MacrobenchmarkScope.tap(what: BySelector) {
    var place = place(what)
    repeat(20) {
        Thread.sleep(100)
        val before = place
        place = place(what)
        if (place == before) {
            device.click(place.x, place.y)
            device.waitForIdle()
            return
        }
    }
    error("Does not come to rest: $what")
}

private fun MacrobenchmarkScope.place(what: BySelector, tries: Int = 3): Point {
    val found = device.wait(Until.findObject(what), WAIT_MS) ?: error("Not on screen: $what")
    return try { found.visibleCenter } catch (e: StaleObjectException) { if (tries > 1) place(what, tries - 1) else throw e }
}

internal fun MacrobenchmarkScope.waitForHome() = waitForHome(device)

/** Until the first page shows songs, which takes a scan after the first start. */
internal fun waitForHome(device: UiDevice) {
    if (device.wait(Until.hasObject(HOME), 60_000)) return
    // Gradle fetches the picture. Without it nobody knows what an emulator in CI showed instead.
    InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let { device.takeScreenshot(File(it, "no-songs.png")) }
    error("No songs on the first page")
}

internal fun MacrobenchmarkScope.openSongs() {
    tap(By.text("Songs"))
    check(device.wait(Until.hasObject(SONG), WAIT_MS)) { "No songs in the list" }
}

/** Down and up again. A short list, such as few albums, does not scroll and is left as it is. */
internal fun MacrobenchmarkScope.fling(times: Int = 2) {
    for (direction in listOf(Direction.DOWN, Direction.UP)) repeat(times) { flingOnce(direction) }
}

private fun MacrobenchmarkScope.flingOnce(direction: Direction, tries: Int = 5) {
    val list = device.wait(Until.findObject(By.scrollable(true)), 2000) ?: return
    try {
        // Away from the edges, where Android has gestures of its own.
        list.setGestureMargin(device.displayWidth / 5)
        list.fling(direction)
    } catch (e: StaleObjectException) {
        // The list was replaced in the meantime, for example because the scan found songs, or because a page had only begun to load.
        if (tries == 1) throw e
        SystemClock.sleep(500)
        flingOnce(direction, tries - 1)
    }
    device.waitForIdle()
}

/** Scrolls down until [what] is there. It touches only the upper half, because the keyboard may cover the lower one. */
private fun MacrobenchmarkScope.scrollTo(what: BySelector) {
    repeat(8) {
        if (device.hasObject(what)) return
        device.swipe(device.displayWidth / 2, device.displayHeight / 2, device.displayWidth / 2, device.displayHeight / 5, 20)
        device.waitForIdle()
    }
    check(device.hasObject(what)) { "Not on screen: $what" }
}

/** Once around the app, by everything people use every day. Begins with the first page. */
internal fun MacrobenchmarkScope.lookAround() {
    fling()
    openSongs()
    fling()
    tap(By.desc("Search"))
    (device.wait(Until.findObject(By.clazz("android.widget.EditText")), WAIT_MS) ?: error("No field to search")).text = "paper"
    check(device.wait(Until.hasObject(SONG), WAIT_MS)) { "The search found nothing" }
    scrollTo(By.text("Lyrics"))
    tap(By.desc("Back"))
    tap(By.text("Albums"))
    fling(1)
    tap(By.desc("More"))
    tap(By.text("Listening"))
    fling(1)
    device.pressBack()
    tap(By.desc("Back"))
    openSongs()
    tap(SONG)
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
