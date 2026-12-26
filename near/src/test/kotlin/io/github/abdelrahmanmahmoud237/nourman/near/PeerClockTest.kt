// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerClockTest {
    private val clock = PeerClock()
    private val random = Random(7)
    private val second = 1_000_000_000L
    /** The other clock runs a bit faster and began long ago. */
    private fun there(here: Long) = 5_000 * second + here + (here * 40e-6).toLong()

    /** Asks at [at]. Both ways take 4 to 12 ms, and sometimes one of them much longer. Returns when the answer was back. */
    private fun ask(at: Long, slow: Double = 0.2, slowMs: Int = 80): Long {
        fun way() = ((4 + random.nextDouble() * 8 + if (random.nextDouble() < slow) random.nextDouble() * slowMs else 0.0) * 1e6).toLong()
        val received = at + way()
        val answered = received + 300_000
        val back = answered + way()
        clock.add(at, there(received), there(answered), back)
        return back
    }

    private fun wrongMs(now: Long) = abs(clock.ahead(now)!! - (there(now) - now)) / 1e6

    @Test fun `says nothing before it knows enough`() {
        assertNull(clock.ahead(0))
        ask(0); ask(second / 10)
        assertNull(clock.ahead(second))
        ask(second / 5)
        assertNotNull(clock.ahead(second))
    }

    @Test fun `finds the other clock within a few milliseconds`() {
        var now = 0L
        repeat(6) { now = ask(now + 80_000_000) }
        assertTrue("after half a second: ${wrongMs(now)} ms", wrongMs(now) < 6)
        val errors = (1..1200).map { now += 3 * second; repeat(4) { now = ask(now + 60_000_000) }; wrongMs(now) }
        assertTrue("for an hour at most: ${errors.max()} ms", errors.max() < 6)
        assertTrue("usually: ${errors.average()} ms", errors.average() < 2)
        assertTrue(clock.doubtMs(now)!! < 12)
    }

    @Test fun `good answers survive a time of slow ones`() {
        var now = 0L
        repeat(20) { now = ask(now + 80_000_000, slow = 0.0) }
        val before = wrongMs(now)
        // A minute of files: each answer waits behind them, mostly on one of the two ways.
        repeat(20) { now += 3 * second; repeat(4) { now = ask(now + 60_000_000, slow = 1.0, slowMs = 400) } }
        assertTrue("before $before, after ${wrongMs(now)} ms", wrongMs(now) < 15)
    }

    @Test fun `impossible answers do not count`() {
        repeat(5) { clock.add(sent = 1000, received = 0, answered = 5000, back = 2000) }
        repeat(5) { clock.add(sent = 1000, received = 0, answered = 0, back = 500) }
        assertNull(clock.ahead(3000))
    }

    @Test fun `the same clock is not ahead`() {
        repeat(3) { clock.add(it * 100L, it * 100L + 10, it * 100L + 10, it * 100L + 20) }
        assertEquals(0L, clock.ahead(400))
    }
}
