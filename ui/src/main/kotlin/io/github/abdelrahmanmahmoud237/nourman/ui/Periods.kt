// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.abdelrahmanmahmoud237.nourman.library.Span
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Formatter
import java.util.Locale

/** How long the periods of the statistics are. */
enum class Stretch { WEEK, MONTH, YEAR, ALWAYS }

/** A week, month or year of the calendar, or the whole history. [end] is the day after the last. */
internal data class Period(val stretch: Stretch, val first: LocalDate, val end: LocalDate) {
    val span get() = Span(first.toEpochDay(), end.toEpochDay())
    val days: Int get() = span.days
    fun day(index: Int): LocalDate = first.plusDays(index.toLong())

    /** The period [n] before this one. */
    fun back(n: Long): Period = when (stretch) {
        Stretch.WEEK -> copy(first = first.minusWeeks(n), end = end.minusWeeks(n))
        Stretch.MONTH -> first.minusMonths(n).let { Period(stretch, it, it.plusMonths(1)) }
        Stretch.YEAR -> first.minusYears(n).let { Period(stretch, it, it.plusYears(1)) }
        Stretch.ALWAYS -> this
    }

    /** What this one is compared with: the period before, but only as many days of it as this one has had by [today]. */
    fun before(today: LocalDate): Span? {
        if (stretch == Stretch.ALWAYS) return null
        val before = back(1)
        val passed = if (today < end) ChronoUnit.DAYS.between(first, today) + 1 else before.days.toLong()
        return Span(before.first.toEpochDay(), minOf(before.first.plusDays(passed), before.end).toEpochDay())
    }

    fun isOver(today: LocalDate) = today >= end

    companion object {
        fun of(stretch: Stretch, day: LocalDate, weekStart: DayOfWeek): Period = when (stretch) {
            Stretch.WEEK -> day.with(TemporalAdjusters.previousOrSame(weekStart)).let { Period(stretch, it, it.plusWeeks(1)) }
            Stretch.MONTH -> day.withDayOfMonth(1).let { Period(stretch, it, it.plusMonths(1)) }
            Stretch.YEAR -> day.withDayOfYear(1).let { Period(stretch, it, it.plusYears(1)) }
            Stretch.ALWAYS -> Period(stretch, day, day.plusDays(1))
        }

        /** The whole [year]. */
        fun of(year: Int) = LocalDate.of(year, 1, 1).let { Period(Stretch.YEAR, it, it.plusYears(1)) }
    }
}

/** All periods of one length, from the one in which the history begins to the one with [today]. */
internal data class Periods(val stretch: Stretch, val since: LocalDate, val today: LocalDate, val weekStart: DayOfWeek) {
    private val last = if (stretch == Stretch.ALWAYS) Period(stretch, since, today.plusDays(1)) else Period.of(stretch, today, weekStart)
    val count: Int = when (stretch) {
        Stretch.ALWAYS -> 1L
        Stretch.WEEK -> ChronoUnit.WEEKS.between(Period.of(stretch, since, weekStart).first, last.first) + 1
        Stretch.MONTH -> ChronoUnit.MONTHS.between(since.withDayOfMonth(1), last.first) + 1
        Stretch.YEAR -> ChronoUnit.YEARS.between(since.withDayOfYear(1), last.first) + 1
    }.toInt().coerceAtLeast(1)

    operator fun get(index: Int): Period = last.back((count - 1 - index).toLong())
}

/** The first day of the week where the user lives. */
internal fun weekStart(locale: Locale): DayOfWeek = WeekFields.of(locale).firstDayOfWeek

/** The current day. It changes at midnight, also while the screen is on. */
@Composable
internal fun rememberToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(today) {
        delay(Duration.between(LocalDateTime.now(), today.plusDays(1).atTime(LocalTime.MIDNIGHT)).toMillis().coerceAtLeast(0) + 500)
        today = LocalDate.now()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { today = LocalDate.now() }
    return today
}

/** Writes days, periods and lengths of time the way they are written where the user lives. */
internal class Words(private val context: Context, val locale: Locale) {
    private val narrow by lazy { MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.NARROW) }
    private val wide by lazy { MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE) }
    private val hours by lazy { formatter(if (DateFormat.is24HourFormat(context)) "H" else "ha") }
    private val clock by lazy { formatter(if (DateFormat.is24HourFormat(context)) "Hmm" else "hma") }
    private val month by lazy { formatter("LLLL") }
    private val monthOfYear by lazy { formatter("yMMMM") }
    private val date by lazy { formatter("yMMMMd") }
    private val weekday by lazy { formatter("EEEEdMMMM") }

    private fun formatter(skeleton: String) = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

    /** A length of time such as "12h 34m". [spoken] writes the units out. */
    fun duration(ms: Long, spoken: Boolean = false): String {
        val minutes = if (ms in 1..59_999) 1 else (ms + 30_000) / 60_000
        val parts = listOfNotNull(
            Measure(minutes / 60, MeasureUnit.HOUR).takeIf { minutes >= 60 },
            Measure(minutes % 60, MeasureUnit.MINUTE).takeIf { minutes < 60 || minutes < 100 * 60 && minutes % 60 > 0 },
        )
        return (if (spoken) wide else narrow).formatMeasures(*parts.toTypedArray())
    }

    /** "20:00" or "8 PM", and shorter where only the hour counts. */
    fun hour(hour: Int): String = hours.format(LocalTime.of(hour % 24, 0)).replace(' ', '\u00a0')
    fun clock(time: LocalTime): String = clock.format(time)
    fun month(day: LocalDate): String = month.format(day)
    fun monthLetter(month: Int): String = java.time.Month.of(month).getDisplayName(TextStyle.NARROW_STANDALONE, locale)
    fun monthOfYear(day: LocalDate): String = monthOfYear.format(day)
    fun year(day: LocalDate): String = String.format(locale, "%d", day.year)
    fun date(day: LocalDate): String = date.format(day)
    fun day(day: LocalDate): String = weekday.format(day)
    fun number(number: Number): String = String.format(locale, "%,d", number.toLong())

    fun label(period: Period): String = when (period.stretch) {
        Stretch.WEEK -> {
            val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or if (period.first.year == LocalDate.now().year) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR
            fun noon(day: LocalDate) = day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            DateUtils.formatDateRange(context, Formatter(StringBuilder(), locale), noon(period.first), noon(period.end.minusDays(1)), flags, "UTC").toString()
        }
        Stretch.MONTH -> monthOfYear.format(period.first)
        Stretch.YEAR -> year(period.first)
        Stretch.ALWAYS -> date(period.first)
    }
}

@Composable
internal fun rememberWords(): Words {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    return remember(context, locale) { Words(context, locale) }
}
