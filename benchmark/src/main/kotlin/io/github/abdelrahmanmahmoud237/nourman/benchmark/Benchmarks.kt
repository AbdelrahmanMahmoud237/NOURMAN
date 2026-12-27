// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.benchmark

import android.os.SystemClock
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Measures the release build: `./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest`. The numbers of an emulator are only good for comparing. */
@RunWith(AndroidJUnit4::class)
class Benchmarks {
    @get:Rule val rule = MacrobenchmarkRule()

    /** Only starts after the first one are measured, because the very first one also reads all music files. */
    @Before fun songs() {
        prepare()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.executeShellCommand("am force-stop $APP")
        device.executeShellCommand("am start -W -n $APP/.MainActivity")
        waitForHome(device)
        Thread.sleep(10_000)
        device.pressHome()
        device.executeShellCommand("am force-stop $APP")
        Thread.sleep(2000)
    }

    private val withProfile = CompilationMode.Partial(BaselineProfileMode.Require)

    @Test fun coldStart() = start(withProfile)
    @Test fun coldStartWithoutProfile() = start(CompilationMode.None())

    private fun start(mode: CompilationMode) = rule.measureRepeated(APP, listOf(StartupTimingMetric()), mode, StartupMode.COLD, iterations = 8, setupBlock = { pressHome() }) {
        startActivityAndWait()
        waitForHome()
    }

    /** Not a measurement: in the release build, native code must still find the classes that it asks for by name, or there is no sound. */
    @Test fun plays() {
        val scope = MacrobenchmarkScope(APP, launchWithClearTask = true)
        scope.pressHome()
        scope.startActivityAndWait()
        scope.waitForHome()
        scope.openSongs()
        scope.tap(SONG)
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val app = device.executeShellCommand("pidof $APP").trim()
        // Each song is over after three seconds, and the next one follows.
        val until = SystemClock.uptimeMillis() + 15_000
        fun plays() = device.executeShellCommand("dumpsys audio").lineSequence().any { "AudioPlaybackConfiguration" in it && "/$app " in it && "state:started" in it }
        while (!plays()) {
            check(SystemClock.uptimeMillis() < until) { "Nothing is heard" }
            Thread.sleep(200)
        }
        device.executeShellCommand("am force-stop $APP")
    }

    @Test fun scrollHome() = frames({}) { fling() }
    @Test fun scrollSongs() = frames({ openSongs() }) { fling() }

    private fun frames(before: MacrobenchmarkScope.() -> Unit, block: MacrobenchmarkScope.() -> Unit) =
        rule.measureRepeated(APP, listOf(FrameTimingMetric()), CompilationMode.Partial(BaselineProfileMode.UseIfAvailable), iterations = 5, setupBlock = {
            killProcess()
            startActivityAndWait()
            waitForHome()
            before()
        }) { block() }
}
