// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.library.HeardDay
import io.github.abdelrahmanmahmoud237.nourman.library.HeardDot
import io.github.abdelrahmanmahmoud237.nourman.library.HeardHour
import io.github.abdelrahmanmahmoud237.nourman.library.Streak
import io.github.abdelrahmanmahmoud237.nourman.library.Totals
import io.github.abdelrahmanmahmoud237.nourman.theme.Moon
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitTest {
    private val hour = 3_600_000L
    private fun day(text: String) = LocalDate.parse(text)

    /** A review of 2025 with music on [days], at the [hours] of the day, and with songs that were played as often as [times] says. */
    private fun orbit(today: String, days: List<HeardDay>, hours: Map<Int, Long> = mapOf(20 to hour), times: List<Int> = List(10) { 1 }) = Orbit(
        Period.of(Stretch.YEAR, day("2025-01-01"), DayOfWeek.MONDAY), day(today),
        Overview(Totals(days.sumOf { it.heardMs }, times.sum(), times.size, 1, 1, days.size), null, days),
        Report(emptyList(), emptyList(), emptyList(), emptyList(), hours.map { HeardHour(0, it.key, it.value) }, 0, 0, null, null, Streak(0, 0, 0)),
        times.mapIndexed { i, times -> HeardDot(i.toLong(), 0, times, true) }, List(12) { null }, emptyList(),
    )

    private fun heard(date: String, ms: Long = hour) = HeardDay(day(date).toEpochDay(), ms, 1)

    @Test fun knowsHowFarTheYearHasCome() {
        val days = listOf(heard("2025-01-01"), heard("2025-02-10", 3 * hour), heard("2025-02-11"), heard("2025-02-12"))
        val running = orbit("2025-02-12", days)
        assertFalse(running.isOver)
        assertEquals(43, running.passed)
        assertEquals(day("2025-02-10").toEpochDay(), running.longest!!.day)
        assertEquals(3, running.row.longest)
        assertEquals("the row goes on", 3, running.row.now)
        val over = orbit("2026-01-01", days)
        assertTrue(over.isOver)
        assertEquals(365, over.passed)
        assertEquals("the row did not reach the end of the year", 0, over.row.now)
        assertEquals(365, over.times.size)
        assertEquals(6 * hour, over.times.sum())
    }

    @Test fun theMoonShowsDaylightAndVariety() {
        val days = listOf(heard("2025-01-01"))
        // All songs were played once: many had a turn, so it grows.
        val night = orbit("2026-01-01", days, mapOf(23 to hour, 5 to hour, 18 to hour))
        assertEquals(0f, night.daylight, 0f)
        assertEquals("the top fifth had a fifth", 0.2f, night.favorites, 0.001f)
        assertTrue(night.phase < 0.5f)
        val noon = orbit("2026-01-01", days, mapOf(6 to hour, 17 to hour))
        assertEquals(1f, noon.daylight, 0f)
        assertEquals(R.string.moon_full, moonName(noon.phase))
        // One song of five had 96 of 100 plays.
        val half = orbit("2026-01-01", days, mapOf(12 to hour, 0 to hour), listOf(96, 1, 1, 1, 1))
        assertEquals(0.96f, half.favorites, 0.001f)
        assertEquals(0.5f, Moon.lit(half.phase), 0.001f)
        assertEquals(R.string.moon_last_quarter, moonName(half.phase))
    }

    @Test fun theFavoritesAreTheTopFifthAndAtLeastOne() {
        assertEquals(0f, Orbit.favorites(emptyList()), 0f)
        assertEquals(1f, Orbit.favorites(listOf(3)), 0f)
        assertEquals(0.5f, Orbit.favorites(listOf(1, 5, 1, 2, 1)), 0.001f)
        assertEquals("two of six", 0.8f, Orbit.favorites(listOf(4, 1, 0, 4, 0, 1)), 0.001f)
    }

    /** The same names as in a calendar, in the order of the sky. */
    @Test fun namesTheMoon() {
        val names = (0..99).map { moonName(it / 100f) }.fold(emptyList<Int>()) { all, name -> if (all.lastOrNull() == name) all else all + name }
        assertEquals(
            listOf(
                R.string.moon_new, R.string.moon_waxing_crescent, R.string.moon_first_quarter, R.string.moon_waxing_gibbous, R.string.moon_full,
                R.string.moon_waning_gibbous, R.string.moon_last_quarter, R.string.moon_waning_crescent, R.string.moon_new,
            ), names,
        )
    }

    @Test fun littleMusicIsNoReview() {
        assertTrue(orbit("2026-01-01", listOf(heard("2025-01-01"))).chapters.isNotEmpty())
        assertEquals(emptyList<Chapter>(), orbit("2026-01-01", listOf(heard("2025-01-01", hour - 1))).chapters)
        assertEquals(emptyList<Chapter>(), orbit("2026-01-01", listOf(heard("2025-01-01")), times = List(4) { 9 }).chapters)
    }

    /** Parts without anything to tell are left out. */
    @Test fun everyPartHasSomethingToTell() {
        assertEquals(listOf(Chapter.OPENING, Chapter.TIME, Chapter.SONGS, Chapter.HOURS, Chapter.MOON, Chapter.CARD), orbit("2026-01-01", listOf(heard("2025-01-01"))).chapters)
    }
}
