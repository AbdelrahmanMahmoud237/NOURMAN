// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import org.junit.Assert.assertEquals
import org.junit.Test

class StreakTest {
    private fun days(vararg days: Long) = days.map { HeardDay(it, 60_000, 1) }

    @Test fun countsDaysInARow() {
        assertEquals(Streak(0, 0, 0), Streak.of(emptyList(), 100))
        assertEquals(Streak(now = 2, longest = 4, last = 13), Streak.of(days(10, 11, 12, 13, 99, 100), 100))
        assertEquals("today is not over yet", 3, Streak.of(days(97, 98, 99), 100).now)
        assertEquals("a day without music ends it", 0, Streak.of(days(96, 97, 98), 100).now)
        assertEquals("the first of two equal ones", 11L, Streak.of(days(10, 11, 20, 21), 100).last)
    }

    @Test fun someSecondsAreNotADay() =
        assertEquals(1, Streak.of(listOf(HeardDay(8, 1, 1), HeardDay(9, 6_000, 0), HeardDay(10, 1, 1)), 10).longest)
}
