// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.library.HeardDay
import io.github.abdelrahmanmahmoud237.nourman.library.HeardDot
import io.github.abdelrahmanmahmoud237.nourman.library.HeardSong
import io.github.abdelrahmanmahmoud237.nourman.library.Streak
import io.github.abdelrahmanmahmoud237.nourman.library.Totals
import io.github.abdelrahmanmahmoud237.nourman.theme.Moon
import java.time.LocalDate

/** The parts of a review, and how many seconds each stays if nobody touches it. The last one stays for good. */
internal enum class Chapter(val title: Int, val seconds: Int) {
    OPENING(R.string.chapter_opening, 7), TIME(R.string.chapter_time, 9), SONGS(R.string.chapter_songs, 9), TOP_SONG(R.string.chapter_top_song, 9),
    TOP_FIVE(R.string.chapter_top_five, 9), ARTIST(R.string.chapter_artist, 9), MONTHS(R.string.chapter_months, 11), SOUND(R.string.chapter_sound, 8),
    HOURS(R.string.chapter_hours, 9), MOON(R.string.chapter_moon, 11), CARD(R.string.chapter_card, 0);

    /** Text all over the page, where stars would be in the way. */
    val hasText get() = this == TOP_FIVE || this == SOUND || this == CARD
}

/**
 * A year of listening, counted once for its review. Everything in it is counted from the history on this phone. Nothing is
 * compared with other people, because the app knows nothing about them.
 */
internal class Orbit(
    val period: Period, val today: LocalDate, val overview: Overview, val report: Report, val dots: List<HeardDot>,
    /** What was played most in each month, or null for a month without music. */
    val months: List<HeardSong?>,
    /** The days with the song that was played most. */
    val ofSong: List<HeardDay>,
) {
    val year get() = period.first.year
    val isOver = period.isOver(today)
    /** The days of the year that have passed. */
    val passed: Int = if (isOver) period.days else (today.toEpochDay() - period.span.first).toInt() + 1
    val times: List<Long> = overview.times(period)
    val longest: HeardDay? = overview.days.maxByOrNull { it.heardMs }
    val row: Streak = Streak.of(overview.days, minOf(today, period.end.minusDays(1)).toEpochDay())

    /** How much was heard by daylight, from 6 to 18 o'clock, as a part of the whole. */
    val daylight: Float = report.byHour.let { hours -> if (hours.sum() == 0L) 0f else hours.subList(6, 18).sum().toFloat() / hours.sum() }

    /** The part of the plays that went to the most played fifth of the songs. */
    val favorites: Float = favorites(dots.map { it.times })

    /** The year as a moon: lit as far as music was heard by daylight, and growing if many songs had a turn. */
    val phase: Float = phaseOf(daylight).let { if (favorites < 0.5f) it else 1 - it }

    val chapters: List<Chapter> = if (!enough(overview.totals)) emptyList() else Chapter.entries.filter { chapter ->
        when (chapter) {
            Chapter.TOP_SONG -> report.songs.isNotEmpty()
            Chapter.TOP_FIVE -> report.songs.size >= 3
            Chapter.ARTIST -> report.artists.isNotEmpty()
            Chapter.MONTHS -> months.count { it != null } >= 3
            Chapter.SOUND -> report.genres.any { it.group.name != null } || report.mood != null && report.usualEnergy != null
            else -> true
        }
    }

    companion object {
        /** An hour of music and five songs are the least that says something about a year. */
        fun enough(totals: Totals) = totals.heardMs >= 3_600_000 && totals.songs >= 5

        fun favorites(times: List<Int>): Float {
            val all = times.sum()
            return if (all == 0) 0f else times.sortedDescending().take((times.size + 4) / 5).sum().toFloat() / all
        }
    }
}

/** What people call the moon at this [phase]. */
internal fun moonName(phase: Float): Int {
    val lit = Moon.lit(phase)
    val grows = phase <= 0.5f
    return when {
        lit < 0.03f -> R.string.moon_new
        lit > 0.97f -> R.string.moon_full
        lit in 0.42f..0.58f -> if (grows) R.string.moon_first_quarter else R.string.moon_last_quarter
        lit < 0.5f -> if (grows) R.string.moon_waxing_crescent else R.string.moon_waning_crescent
        else -> if (grows) R.string.moon_waxing_gibbous else R.string.moon_waning_gibbous
    }
}
