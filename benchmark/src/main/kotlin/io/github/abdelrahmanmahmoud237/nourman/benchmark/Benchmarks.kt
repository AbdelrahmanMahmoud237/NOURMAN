// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Measures the release build: `./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest`. The numbers of an emulator are only good for comparing. */
@RunWith(AndroidJUnit4::class)
class Benchmarks {
    @get:Rule val rule = MacrobenchmarkRule()

    @Before fun songs() = prepare()

    private val withProfile = CompilationMode.Partial(BaselineProfileMode.Require)

    @Test fun coldStart() = start(withProfile)
    @Test fun coldStartWithoutProfile() = start(CompilationMode.None())

    private fun start(mode: CompilationMode) = rule.measureRepeated(APP, listOf(StartupTimingMetric()), mode, StartupMode.COLD, iterations = 8, setupBlock = { pressHome() }) {
        startActivityAndWait()
        waitForSongs()
    }

    @Test fun scrollSongs() = frames({}) { fling() }
    @Test fun scrollAlbums() = frames({ tap(By.text("Albums")) }) { fling() }

    private fun frames(before: MacrobenchmarkScope.() -> Unit, block: MacrobenchmarkScope.() -> Unit) =
        rule.measureRepeated(APP, listOf(FrameTimingMetric()), CompilationMode.Partial(BaselineProfileMode.UseIfAvailable), iterations = 5, setupBlock = {
            killProcess()
            startActivityAndWait()
            waitForSongs()
            before()
        }) { block() }
}
