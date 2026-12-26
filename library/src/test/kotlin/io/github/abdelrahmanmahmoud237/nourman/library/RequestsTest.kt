// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RequestsTest {
    private val requests = Requests(3.seconds)

    /** When the work began, if it takes a second each time and [ask] says who wants it. */
    private fun runs(ask: suspend TestScope.() -> Unit): List<Long> {
        val begun = mutableListOf<Long>()
        runTest {
            backgroundScope.launch { requests.answer { begun += currentTime; delay(1000) } }
            ask()
            delay(60_000)
        }
        return begun
    }

    @Test fun manyMessagesLeadToTwoRuns() =
        assertEquals(listOf(0L, 4000L), runs { repeat(300) { requests.ask(false); delay(10) } })

    @Test fun whoWaitsDoesNotWaitForThePause() =
        assertEquals(listOf(0L, 1500L), runs { requests.ask(false); delay(1500); requests.ask(true) })

    @Test fun whatIsAskedDuringARunIsDoneAfterIt() =
        assertEquals(listOf(0L, 1000L), runs { requests.ask(false); delay(500); requests.ask(true) })

    @Test fun oneHasteDoesNotShortenTheNextPause() {
        // Somebody was in a hurry, but that is over. The next message has to wait again.
        assertEquals(listOf(0L, 4000L), runs { requests.ask(true); delay(1500); requests.ask(false) })
    }

    @Test fun nobodyAsksAndNothingHappens() = assertEquals(emptyList<Long>(), runs { })
}
