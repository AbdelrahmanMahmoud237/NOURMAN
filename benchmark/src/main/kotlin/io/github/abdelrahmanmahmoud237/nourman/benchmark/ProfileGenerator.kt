// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Notes which code the first seconds need, so that Android compiles it when the app is installed.
 * Needs Android 13 or a rooted emulator: `./gradlew :app:generateBaselineProfile`.
 */
@RunWith(AndroidJUnit4::class)
class ProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Before fun songs() = prepare()

    @Test fun start() = rule.collect(APP, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        waitForSongs()
    }

    @Test fun use() = rule.collect(APP) {
        pressHome()
        startActivityAndWait()
        waitForSongs()
        lookAround()
    }
}
