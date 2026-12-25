// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.util.LruCache
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.HeardDay
import io.github.abdelrahmanmahmoud237.nourman.library.HeardGroup
import io.github.abdelrahmanmahmoud237.nourman.library.HeardHour
import io.github.abdelrahmanmahmoud237.nourman.library.HeardSong
import io.github.abdelrahmanmahmoud237.nourman.library.Listening
import io.github.abdelrahmanmahmoud237.nourman.library.Mood
import io.github.abdelrahmanmahmoud237.nourman.library.Span
import io.github.abdelrahmanmahmoud237.nourman.library.Streak
import io.github.abdelrahmanmahmoud237.nourman.library.Totals
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/** How long was listened in a period, day by day. [before] is the time of the one before, or null if there was no history yet. */
internal class Overview(val totals: Totals, val before: Long?, val days: List<HeardDay>) {
    private val byDay = days.associateBy { it.day }
    /** The time of every day of [period], also of those without music. */
    fun times(period: Period): List<Long> = List(period.days) { byDay[period.first.toEpochDay() + it]?.heardMs ?: 0 }
}

/** What was listened to in a period. */
internal class Report(
    val songs: List<HeardSong>, val artists: List<HeardGroup>, val albums: List<HeardGroup>, val genres: List<HeardGroup>,
    val hours: List<HeardHour>, val newSongs: Int, val newArtists: Int, val mood: Mood?, val usualEnergy: Int?, val streak: Streak,
) {
    /** The time of each hour of the day. */
    val byHour: List<Long> by lazy { LongArray(24).also { all -> hours.forEach { all[it.hour] += it.heardMs } }.toList() }
}

/** Reads the listening history for the screen, and again whenever more was heard. What was read last is there at once. */
internal class Statistics(private val listening: Listening) {
    val stretch = MutableStateFlow(Stretch.WEEK)
    val firstDay: Flow<Long?> get() = listening.firstDay
    /** Whether listening is remembered. */
    val on: Flow<Boolean> get() = listening.on

    private val overviews = LruCache<Period, Overview>(24)
    private val reports = LruCache<Period, Report>(6)

    fun known(period: Period): Overview? = overviews[period]
    fun knownReport(period: Period): Report? = reports[period]

    fun overview(period: Period, since: LocalDate, today: LocalDate): Flow<Overview> = listening.changes.conflate().map {
        coroutineScope {
            val totals = async { listening.totals(period.span) }
            val days = async { listening.days(period.span) }
            // Without a full period to compare with, a comparison would only flatter.
            val before = period.before(today)?.takeIf { it.first >= since.toEpochDay() }?.let { listening.totals(it).heardMs }
            Overview(totals.await(), before, days.await())
        }
    }.onEach { overviews.put(period, it) }

    fun report(period: Period, today: LocalDate): Flow<Report> = listening.changes.conflate().map {
        val span = period.span
        coroutineScope {
            val songs = async { listening.songs(span, TOP) }
            val artists = async { listening.groups(GroupKind.ARTIST, span, 12) }
            val albums = async { listening.groups(GroupKind.ALBUM, span, 12) }
            val genres = async { listening.groups(GroupKind.GENRE, span, 6) }
            val hours = async { listening.hours(span) }
            val new = async { listening.discovered(span) }
            val mood = async { listening.mood(span) }
            val streak = async { Streak.of(listening.days(Span(0, today.toEpochDay() + 1)), today.toEpochDay()) }
            Report(
                songs.await(), artists.await(), albums.await(), genres.await(), hours.await(), new.await().first, new.await().second, mood.await(), listening.usualEnergy(), streak.await(),
            )
        }
    }.onEach { reports.put(period, it) }

    private val orbits = LruCache<Pair<Int, LocalDate>, Orbit>(3)
    fun knownOrbit(year: Int, today: LocalDate): Orbit? = orbits[year to today]

    /** Counts the review of [year]. */
    suspend fun orbit(year: Int, today: LocalDate): Orbit {
        val period = Period.of(Stretch.YEAR, LocalDate.of(year, 1, 1), DayOfWeek.MONDAY)
        orbits[year to today]?.let { if (it.overview.totals == listening.totals(period.span)) return it }
        val since = LocalDate.ofEpochDay(listening.firstDay.first() ?: today.toEpochDay())
        return coroutineScope {
            val overview = async { overview(period, since, today).first() }
            val report = async { report(period, today).first() }
            val dots = async { listening.dots(period.span) }
            val months = async { List(12) { period.first.plusMonths(it.toLong()).let { month -> listening.songs(Span(month.toEpochDay(), month.plusMonths(1).toEpochDay()), 1).firstOrNull() } } }
            val ofSong = report.await().songs.firstOrNull()?.let { listening.daysOf(it.song.id, period.span) }.orEmpty()
            Orbit(period, today, overview.await(), report.await(), dots.await(), months.await(), ofSong)
        }.also { orbits.put(year to today, it) }
    }

    /** The years with enough music for a review, the latest first. */
    fun years(since: LocalDate, today: LocalDate): Flow<List<Pair<Int, Overview>>> = listening.changes.conflate().map {
        (today.year downTo since.year).mapNotNull { year ->
            val period = Period.of(Stretch.YEAR, LocalDate.of(year, 1, 1), DayOfWeek.MONDAY)
            val totals = listening.totals(period.span)
            if (Orbit.enough(totals)) year to Overview(totals, null, listening.days(period.span)) else null
        }
    }.onEach { knownYears = it }
    var knownYears: List<Pair<Int, Overview>>? = null
        private set

    companion object { const val TOP = 50 }
}
