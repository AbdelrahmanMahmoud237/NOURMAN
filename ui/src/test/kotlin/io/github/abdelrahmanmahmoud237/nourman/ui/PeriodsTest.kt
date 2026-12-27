// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.library.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.LocalDate

class PeriodsTest {
    private fun day(text: String) = LocalDate.parse(text)
    private fun span(first: String, end: String) = Span(day(first).toEpochDay(), day(end).toEpochDay())

    @Test fun weeksBeginWhereTheyDo() {
        // A Friday.
        assertEquals(span("2026-12-21", "2026-12-28"), Period.of(Stretch.WEEK, day("2026-12-25"), MONDAY).span)
        assertEquals(span("2026-12-19", "2026-12-26"), Period.of(Stretch.WEEK, day("2026-12-25"), SATURDAY).span)
        assertEquals(span("2026-12-21", "2026-12-28"), Period.of(Stretch.WEEK, day("2026-12-21"), MONDAY).span)
    }

    @Test fun countsPeriodsFromTheBeginning() {
        fun periods(stretch: Stretch, since: String) = Periods(stretch, day(since), day("2026-12-25"), MONDAY)
        assertEquals(1, periods(Stretch.WEEK, "2026-12-21").count)
        assertEquals(2, periods(Stretch.WEEK, "2026-12-20").count)
        assertEquals(12, periods(Stretch.MONTH, "2026-01-31").count)
        assertEquals(3, periods(Stretch.YEAR, "2024-12-31").count)
        val months = periods(Stretch.MONTH, "2025-11-05")
        assertEquals(span("2025-11-01", "2025-12-01"), months[0].span)
        assertEquals(span("2026-02-01", "2026-03-01"), months[3].span)
        assertEquals(span("2026-12-01", "2027-01-01"), months[months.count - 1].span)
        assertEquals(span("2024-01-01", "2025-01-01"), periods(Stretch.YEAR, "2024-12-31")[0].span)
        assertEquals(span("2025-11-05", "2026-12-26"), periods(Stretch.ALWAYS, "2025-11-05")[0].span)
        assertEquals("a clock that was set back", 1, periods(Stretch.MONTH, "2027-03-01").count)
    }

    /** A week that has just begun must not look poor beside a whole one. */
    @Test fun comparesTheSameDays() {
        val today = day("2026-12-23") // a Wednesday
        val week = Period.of(Stretch.WEEK, today, MONDAY)
        assertEquals(span("2026-12-14", "2026-12-17"), week.before(today))
        assertEquals("one that is over is compared with a whole one", span("2026-12-07", "2026-12-14"), week.back(1).before(today))
        val march = Period.of(Stretch.MONTH, day("2026-03-31"), MONDAY)
        assertEquals("February is shorter", span("2026-02-01", "2026-03-01"), march.before(day("2026-03-31")))
        assertEquals(span("2025-01-01", "2025-03-02"), Period.of(Stretch.YEAR, day("2026-03-01"), MONDAY).before(day("2026-03-01")))
        assertNull(Periods(Stretch.ALWAYS, day("2025-01-01"), today, MONDAY)[0].before(today))
    }
}
