// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Paint
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.HeardGroup
import io.github.abdelrahmanmahmoud237.nourman.library.HeardSong
import io.github.abdelrahmanmahmoud237.nourman.library.Listen
import io.github.abdelrahmanmahmoud237.nourman.library.Mood
import io.github.abdelrahmanmahmoud237.nourman.library.Streak
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Directed
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.LocalVeil
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.playSeen
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val NONE = -1L

/** What the listening history adds up to: how much, when and what. */
@Composable
internal fun ListeningPage(desk: Desk, ui: LibraryUi, player: PlayerState, visible: Boolean, list: LazyListState) {
    val stats = desk.model.statistics
    val since by remember(stats) { stats.firstDay.map { it ?: NONE } }.collectAsStateWithLifecycle(null)
    if (visible) ReportDrawnWhen { since != null }
    val first = since ?: return
    val entrance = rememberEntrance(visible && hasCome())
    if (first == NONE) return LazyColumn(Modifier.fillMaxSize(), list) {
        item { ListHead(desk, ui, stringResource(R.string.tab_listening), null, entrance) { } }
        item { NothingHeard(entrance) }
        item { Remembering(desk, false) }
    }
    val words = rememberWords()
    val today = rememberToday()
    val stretch by stats.stretch.collectAsStateWithLifecycle()
    val periods = remember(stretch, first, today, words) { Periods(stretch, LocalDate.ofEpochDay(first), today, weekStart(words.locale)) }
    val pager = key(stretch) { rememberPagerState(periods.count - 1) { periods.count } }
    val period = periods[pager.currentPage.coerceAtMost(periods.count - 1)]
    val settled = periods[pager.settledPage.coerceAtMost(periods.count - 1)]
    val overviews = remember(stretch) { mutableStateMapOf<Period, Overview>() }
    var chosen by remember(stretch) { mutableStateOf<Int?>(null) }
    LaunchedEffect(period) { chosen = null }
    val report = rememberLive(visible, settled to today, stats.knownReport(settled)) { stats.report(settled, today) }
    val years = rememberLive(visible, first to today, stats.knownYears) { stats.years(LocalDate.ofEpochDay(first), today) }.orEmpty()
    val actions = rememberSongActions(desk::act)
    var songsShown by remember { mutableIntStateOf(5) }

    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
        item("head") {
            ListHead(desk, ui, stringResource(R.string.tab_listening), null, entrance) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                    for (one in Stretch.entries) Choice(stringResource(one.label), one == stretch) { stats.stretch.value = one }
                }
            }
        }
        item("picture") {
            key(stretch) {
                Column(Modifier.fillMaxWidth().arrives(entrance, 3, Arrivals.Rise)) {
                    if (stretch != Stretch.ALWAYS) Stepper(words, period, pager)
                    val spot = Spot(period, overviews[period], chosen, today)
                    if (stretch != Stretch.YEAR) Amount(spot, words, Modifier.padding(horizontal = 20.dp).padding(top = if (stretch == Stretch.ALWAYS) 12.dp else 0.dp))
                    // Time runs from left to right in every language, so the pages do it, too.
                    val direction = LocalLayoutDirection.current
                    Directed(LayoutDirection.Ltr) {
                        HorizontalPager(pager, Modifier.fillMaxWidth(), beyondViewportPageCount = if (hasCome()) 1 else 0, key = { it - periods.count }, verticalAlignment = Alignment.Top) { page ->
                            val shown = periods[page.coerceAtMost(periods.count - 1)]
                            rememberLive(visible, shown to today, stats.known(shown)) { stats.overview(shown, periods.since, today) }?.let { SideEffect { overviews[shown] = it } }
                            Directed(direction) {
                                Picture(Spot(shown, overviews[shown], chosen.takeIf { shown == period }, today), words, periods, visible) { if (shown == period) chosen = it }
                            }
                        }
                    }
                }
            }
        }
        if (report == null) return@LazyColumn
        val overview = overviews[settled] ?: stats.known(settled)
        if (overview == null || overview.totals.heardMs == 0L) {
            if (overview != null) item("silence") { Help(stringResource(R.string.nothing_in_period), Modifier.padding(20.dp)) }
        } else {
            item("figures") {
                Figures(
                    listOf(
                        stringResource(R.string.figure_plays) to words.number(overview.totals.plays), stringResource(R.string.figure_songs) to words.number(overview.totals.songs),
                        stringResource(R.string.figure_artists) to words.number(overview.totals.artists), stringResource(R.string.figure_new) to words.number(report.newSongs),
                    ), Modifier.arrives(entrance, 6, Arrivals.Swing),
                )
            }
            item("hours") { Hours(report, words, visible) }
            if (report.songs.isNotEmpty()) {
                item("songs") {
                    Heading(R.string.top_songs) {
                        IconButton(Icons.Play, stringResource(R.string.play_top_songs)) { desk.playThese(report.songs.filter { it.here }.map { it.song }) }
                    }
                }
                val most = report.songs.maxOf { it.times }.coerceAtLeast(1)
                items(report.songs.take(songsShown).size, { "song ${report.songs[it].song.id}" }, { "song" }) { i ->
                    val heard = report.songs[i]
                    HeardRow(desk, heard, i, most, player, actions, Modifier.animateItem(fadeInSpec = Nour.settle(200), placementSpec = Nour.settle(300), fadeOutSpec = null)) {
                        val all = report.songs.filter { it.here }
                        desk.playThese(all.map { it.song }, all.indexOf(heard))
                    }
                }
                if (report.songs.size > songsShown) item("more") {
                    TextButton(stringResource(R.string.show_more), Modifier.padding(start = 20.dp, top = 12.dp)) { songsShown = if (songsShown < 20) 20 else Statistics.TOP }
                }
            }
            if (report.artists.isNotEmpty()) item("artists") {
                Heading(R.string.top_artists)
                val most = report.artists.first().heardMs
                Shelf(report.artists.map { it.exhibit(desk, ui, GroupKind.ARTIST, words, most) }, Entrance.Done, 0, 104.dp)
            }
            if (report.albums.isNotEmpty()) item("albums") {
                Heading(R.string.top_albums)
                Shelf(report.albums.map { it.exhibit(desk, ui, GroupKind.ALBUM, words, 0) }, Entrance.Done, 0)
            }
            if (report.genres.isNotEmpty()) {
                item("genres") { Heading(R.string.top_genres) }
                items(report.genres, { "genre ${it.group.key}" }, { "genre" }) { genre ->
                    Share(genre.heardMs.toFloat() / report.genres.first().heardMs.coerceAtLeast(1), Modifier.clickable(genre.here) { desk.send(LibraryAction.OpenGroup(GroupKind.GENRE, genre.group)) }) {
                        Text(genre.group.name ?: stringResource(R.string.unknown_genre), Modifier.weight(1f))
                        Text(words.duration(genre.heardMs), style = Nour.type.mono, color = Nour.colors.muted)
                    }
                }
            }
            report.mood?.let { mood -> report.usualEnergy?.let { usual -> item("mood") { MoodLine(mood, usual) } } }
        }
        if (years.isNotEmpty()) {
            item("years") { Heading(R.string.years_in_review) }
            items(years, { "year ${it.first}" }, { "year" }) { (year, overview) -> OrbitRow(year, overview, today, words) { desk.openOrbit(year) } }
        }
        if (report.streak.longest > 1) item("streak") { StreakLine(report.streak, words) }
        item("history") {
            Heading(R.string.history)
            EntryRow(stringResource(R.string.everything_heard), null, picture = { Icon(Icons.Clock, Nour.colors.muted) }, end = { Icon(Icons.Forward, Nour.colors.muted, 18.dp) }) { desk.send(LibraryAction.OpenScreen(Screen.HISTORY)) }
        }
        item("remember") { Remembering(desk, true) }
    }
}

internal val Stretch.label get() = when (this) {
    Stretch.WEEK -> R.string.stretch_week
    Stretch.MONTH -> R.string.stretch_month
    Stretch.YEAR -> R.string.stretch_year
    Stretch.ALWAYS -> R.string.stretch_always
}

/** What [flow] says while the page is [visible]. What was shown before stays until there is something newer. */
@Composable
internal fun <T : Any> rememberLive(visible: Boolean, key: Any, known: T?, flow: () -> Flow<T>): T? {
    val owner = LocalLifecycleOwner.current
    var value by remember { mutableStateOf(known) }
    LaunchedEffect(key, visible, owner) {
        if (known != null) value = known
        if (visible) owner.repeatOnLifecycle(Lifecycle.State.STARTED) { flow().collect { value = it } }
    }
    return value
}

/** The heading of a part of a page, with buttons at its end. If there is [more] of it, all of the heading leads there. */
@Composable
internal fun Heading(title: Int, more: Int? = null, onMore: () -> Unit = {}, modifier: Modifier = Modifier, end: @Composable RowScope.() -> Unit = {}) = Row(
    (if (more == null) modifier else modifier.clickable(onClickLabel = stringResource(more), onClick = onMore))
        .fillMaxWidth().padding(start = 20.dp, end = if (more == null) 8.dp else 23.dp, top = 24.dp).heightIn(min = 48.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(stringResource(title), Modifier.weight(1f).semantics { heading() }, Nour.type.large)
    if (more != null) Icon(Icons.Forward, Nour.colors.text, 18.dp)
    end()
}

/** Goes from one period to the next, for those who do not swipe. */
@Composable
private fun Stepper(words: Words, period: Period, pager: PagerState) {
    val scope = rememberCoroutineScope()
    fun go(by: Int) { scope.launch { pager.animateScrollToPage(pager.targetPage + by, animationSpec = Nour.settle(420)) } }
    val direction = LocalLayoutDirection.current
    Directed(LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.Back, stringResource(R.string.period_before), enabled = pager.targetPage > 0) { go(-1) }
            Directed(direction) {
                Box(Modifier.weight(1f), Alignment.Center) { Text(words.label(period), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Nour.type.body, lines = 2) }
            }
            IconButton(Icons.Forward, stringResource(R.string.period_after), enabled = pager.targetPage < pager.pageCount - 1) { go(1) }
        }
    }
}

/** One picture: its [period], what is known about it, and the part of it that the user points at. */
private class Spot(val period: Period, val overview: Overview?, val chosen: Int?, val today: LocalDate) {
    /** The parts of the picture as first day and the day after the last: days, or months and years for the whole history. */
    val parts: List<Pair<LocalDate, LocalDate>> by lazy {
        if (period.stretch != Stretch.ALWAYS) return@lazy List(period.days) { period.day(it) to period.day(it + 1) }
        val months = ChronoUnit.MONTHS.between(period.first.withDayOfMonth(1), period.end.minusDays(1).withDayOfMonth(1)).toInt() + 1
        if (months <= MOST_MONTHS) List(months) { period.first.withDayOfMonth(1).plusMonths(it.toLong()).run { this to plusMonths(1) } }
        else List(period.end.minusDays(1).year - period.first.year + 1) { period.first.withDayOfYear(1).plusYears(it.toLong()).run { this to plusYears(1) } }
    }
    val byYear get() = period.stretch == Stretch.ALWAYS && parts[0].first.plusYears(1) == parts[0].second

    val times: List<Long> by lazy {
        val days = overview?.days.orEmpty()
        parts.map { (first, end) -> days.sumOf { if (it.day >= first.toEpochDay() && it.day < end.toEpochDay()) it.heardMs else 0 } }
    }
    val plays: Int get() = if (chosen == null) overview?.totals?.plays ?: 0 else parts[chosen].let { (first, end) ->
        overview?.days.orEmpty().sumOf { if (it.day >= first.toEpochDay() && it.day < end.toEpochDay()) it.plays else 0 }
    }
    val heardMs: Long get() = if (chosen == null) overview?.totals?.heardMs ?: 0 else times[chosen]

    fun name(part: Int, words: Words): String = parts[part].first.let { if (byYear) words.year(it) else if (period.stretch == Stretch.ALWAYS) words.monthOfYear(it) else words.day(it) }

    private companion object { const val MOST_MONTHS = 24 }
}

/** The one large number of the page, and what to make of it. */
@Composable
private fun Amount(spot: Spot, words: Words, modifier: Modifier = Modifier, middle: Boolean = false, size: TextUnit = 50.sp) = Column(modifier, horizontalAlignment = if (middle) Alignment.CenterHorizontally else Alignment.Start) {
    val chosen = spot.chosen
    val style = Nour.type.display.copy(fontSize = size, lineHeight = size * 1.12f)
    Rolling(words.duration(spot.heardMs), style, Modifier.fits(), spoken = words.duration(spot.heardMs, true))
    val plays = pluralStringResource(R.plurals.plays, spot.plays, words.number(spot.plays))
    val note = when {
        spot.overview == null -> ""
        chosen != null -> stringResource(R.string.day_and_plays, spot.name(chosen, words), plays)
        spot.period.stretch == Stretch.ALWAYS -> stringResource(R.string.since, words.date(spot.period.first))
        else -> comparison(spot, words) ?: plays
    }
    // Two lines have room, so that nothing below moves when the user points at something.
    BasicText(note, style = Nour.type.small.copy(color = Nour.colors.muted, textAlign = if (middle) TextAlign.Center else Nour.type.small.textAlign), minLines = 2, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun comparison(spot: Spot, words: Words): String? {
    val now = spot.overview?.totals?.heardMs ?: 0
    val before = spot.overview?.before ?: return null
    val change = now - before
    val (more, less, same) = when (spot.period.stretch) {
        Stretch.WEEK -> Triple(R.string.week_more, R.string.week_less, R.string.week_same)
        Stretch.MONTH -> Triple(R.string.month_more, R.string.month_less, R.string.month_same)
        else -> Triple(R.string.year_more, R.string.year_less, R.string.year_same)
    }
    return if (abs(change) < maxOf(before / 20, 5 * 60_000)) stringResource(same) else stringResource(if (change > 0) more else less, words.duration(abs(change)))
}

/** A week and a month are moons, a year is a corona, and everything together are columns. */
@Composable
private fun Picture(spot: Spot, words: Words, periods: Periods, visible: Boolean, onChoose: (Int?) -> Unit) {
    val period = spot.period
    val come = hasCome()
    val ready = spot.overview != null && visible && come
    // On the smallest phones seven days need the whole width to be large enough for a finger.
    val narrow = LocalWindowInfo.current.containerSize.width < with(LocalDensity.current) { 340.dp.toPx() }
    val side = Modifier.fillMaxWidth().padding(horizontal = if (narrow) 5.dp else 14.dp)
    val said = stringResource(R.string.value_of)
    val marks = remember(spot.overview, period, spot.today, words) {
        spot.parts.mapIndexed { i, (first, end) ->
            val name = when {
                period.stretch == Stretch.WEEK -> first.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, words.locale)
                period.stretch == Stretch.MONTH -> words.number(first.dayOfMonth)
                spot.byYear -> words.year(first)
                spot.parts.size <= 12 -> words.monthLetter(first.monthValue)
                first.monthValue == 1 || i == 0 && first.monthValue < 10 -> words.year(first)
                else -> ""
            }
            Mark(spot.times[i], name, String.format(words.locale, said, spot.name(i, words), words.duration(spot.times[i], true)), first <= spot.today && end > periods.since)
        }
    }
    when (period.stretch) {
        Stretch.WEEK -> Moons(marks, 0, null, spot.today.toEpochDay().toInt() - period.span.first.toInt(), spot.chosen, rememberEntrance(ready), 34.dp, onChoose, side.padding(top = 4.dp))
        Stretch.MONTH -> Moons(
            marks, (period.first.dayOfWeek.value - periods.weekStart.value + 7) % 7, List(7) { periods.weekStart.plus(it.toLong()).getDisplayName(TextStyle.NARROW_STANDALONE, words.locale) },
            spot.today.toEpochDay().toInt() - period.span.first.toInt(), spot.chosen, rememberEntrance(ready), 22.dp, onChoose, side.padding(top = 4.dp), rows = 6,
        )
        Stretch.YEAR -> {
            val grown = rememberGrowth(ready)
            val starts = remember(period, words) { monthMarks(period, words) }
            val spoken = remember(marks) { monthSums(period, spot.times, words, said) }
            val most = spot.times.maxOf { it }
            Corona(spot.times, starts, if (most > 0) words.duration(most) else "", spot.chosen, grown, Modifier.fillMaxWidth().padding(horizontal = 12.dp), spoken, onChoose) {
                Amount(spot, words, Modifier.fillMaxWidth(RIM * 0.74f).padding(top = 24.dp), middle = true, size = 64.sp)
            }
        }
        Stretch.ALWAYS -> Columns(marks, words, spot.chosen, rememberEntrance(ready), 2, onChoose, Modifier.fillMaxWidth().padding(horizontal = 20.dp))
    }
}

/** Where the names of the months stand on the circle of a year. */
internal fun monthMarks(period: Period, words: Words) = List(12) { (period.first.plusMonths(it.toLong()).plusDays(14).dayOfYear - 1f) / period.days to words.monthLetter(it + 1) }

/** The same circle in words, month by month. [said] puts a name and a value together. */
internal fun monthSums(period: Period, times: List<Long>, words: Words, said: String) = List(12) { month ->
    val first = period.first.plusMonths(month.toLong())
    String.format(words.locale, said, words.month(first), words.duration((0 until first.lengthOfMonth()).sumOf { times[first.dayOfYear - 1 + it] }, true))
}

/** Goes from 0 to 1 once, as soon as it is [ready], and never again for the same page, also after the screen was turned. */
@Composable
internal fun rememberGrowth(ready: Boolean, ms: Int = 1700): () -> Float {
    var grew by rememberSaveable { mutableStateOf(false) }
    val calm = Nour.calm
    val grown = remember { Animatable(if (grew || calm) 1f else 0f) }
    val veil = LocalVeil.current
    LaunchedEffect(ready) {
        if (!ready || grown.value == 1f) return@LaunchedEffect
        grew = true
        veil.playSeen { again ->
            if (again) grown.snapTo(0f)
            grown.animateTo(1f, tween(ms, easing = LinearEasing))
        }
    }
    return { grown.value }
}

/** Some numbers side by side, with their names below them. */
@Composable
internal fun Figures(figures: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val line = Nour.colors.line
    val columns = if (LocalDensity.current.fontScale > 1.3f) 2 else figures.size
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 20.dp)) {
        for (row in figures.chunked(columns)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).lineAbove()) {
            row.forEachIndexed { i, (name, value) ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().drawBehind { if (i > 0) drawRect(line, Offset(if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - 1.dp.toPx(), 0f), Size(1.dp.toPx(), size.height)) }
                        .semantics(true) { }.padding(start = if (i > 0) 10.dp else 0.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                ) {
                    Text(value, style = Nour.type.mono.copy(fontSize = 18.sp, lineHeight = 24.sp))
                    Text(name, style = Nour.type.small, color = Nour.colors.muted, lines = 2)
                }
            }
        }
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(line))
    }
}

/** The hours of the day, and where most of the music is. */
@Composable
private fun Hours(report: Report, words: Words, visible: Boolean) = Column(Modifier.fillMaxWidth()) {
    Heading(R.string.when_listened)
    val times = report.byHour
    var chosen by remember { mutableStateOf<Int?>(null) }
    // Three hours that follow each other, also over midnight.
    val best = remember(times) { times.indices.maxBy { times[it] + times[(it + 1) % 24] + times[(it + 2) % 24] } }
    val said = stringResource(R.string.value_of)
    val at = chosen
    Text(
        if (at == null) stringResource(R.string.mostly_between, words.hour(best), words.hour(best + 3))
        else stringResource(R.string.between_hours, words.hour(at), words.hour(at + 1), words.duration(times[at])),
        Modifier.padding(horizontal = 20.dp), Nour.type.small, Nour.colors.muted, lines = 2,
    )
    val marks = remember(times, words) { times.mapIndexed { i, ms -> Mark(ms, if (i % 6 == 0) words.hour(i) else "", String.format(words.locale, said, words.hour(i), words.duration(ms, true))) } }
    Columns(marks, words, chosen, rememberEntrance(visible), 0, { chosen = it }, Modifier.padding(horizontal = 20.dp).padding(top = 8.dp), 112.dp)
}

/** A row whose lower line is lit as far as its [share]. */
@Composable
internal fun Share(share: Float, modifier: Modifier = Modifier, high: Dp = Nour.row, content: @Composable RowScope.() -> Unit) {
    val colors = Nour.colors
    val lit by animateFloatAsState(share.coerceIn(0f, 1f), Nour.settle(500), label = "share")
    Row(
        modifier.fillMaxWidth().drawBehind {
            val from = 20.dp.toPx()
            val room = size.width - 2 * from
            val high = 2.dp.toPx()
            drawRect(colors.line, Offset(from, size.height - high / 2), Size(room, high / 2))
            val long = (room * lit).coerceAtLeast(high)
            drawRect(colors.text, Offset(if (layoutDirection == LayoutDirection.Ltr) from else size.width - from - long, size.height - high), Size(long, high))
        }.heightIn(min = high).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically, content,
    )
}

@Composable
private fun HeardRow(desk: Desk, heard: HeardSong, place: Int, most: Int, player: PlayerState, actions: SongActionMaker, modifier: Modifier, onClick: () -> Unit) {
    val song = heard.song
    val colors = Nour.colors
    val current = song.id == player.current?.songId
    val own = remember(song, actions) { actions.of(song) }
    val row = @Composable {
        Share(heard.times.toFloat() / most, if (heard.here) Modifier.rowActions(*own.all).clickable(onClick = onClick) else Modifier) {
            Box(Modifier.widthIn(min = 20.dp)) { Text("${place + 1}", style = Nour.type.mono, color = colors.muted) }
            Box(Modifier.size(Nour.row - 14.dp).eclipsed(current)) { Cover(song.art, Covers.Size.TINY) }
            Column(Modifier.weight(1f)) {
                Text(song.title, color = if (current) colors.accent else if (heard.here) colors.text else colors.muted)
                Text(song.artist ?: stringResource(R.string.unknown_artist), style = Nour.type.small, color = colors.muted)
            }
            Text(stringResource(R.string.times, heard.times), style = Nour.type.mono, color = if (heard.here) colors.text else colors.muted)
        }
    }
    Box(modifier) { if (heard.here) SwipeRow(own.toEnd, own.toStart) { row() } else row() }
}

/** An artist or album that was heard. Artists are lit as far as they come near the first one, which is heard for [most]. */
private fun HeardGroup.exhibit(desk: Desk, ui: LibraryUi, kind: GroupKind, words: Words, most: Long) = Exhibit(
    group.key, group.art, group.name.orEmpty(), words.duration(heardMs), round = kind == GroupKind.ARTIST, to = if (here) ui.next(Place.OfGroup(kind, group)) else null,
    phase = if (most > 0) phaseOf((heardMs.toFloat() / most).coerceAtLeast(0.12f)) else null,
) { if (here) desk.send(LibraryAction.OpenGroup(kind, group)) }

@Composable
private fun MoodLine(mood: Mood, usual: Int) = Column(Modifier.fillMaxWidth()) {
    Heading(R.string.mood)
    MoodScale(mood, usual)
}

/** Whether the songs were livelier than those of the library are. */
@Composable
internal fun MoodScale(mood: Mood, usual: Int) {
    val change = mood.energy - usual
    val text = stringResource(if (change > 4) R.string.mood_livelier else if (change < -4) R.string.mood_calmer else R.string.mood_usual)
    val spoken = stringResource(R.string.mood_spoken, text, mood.energy, usual)
    val colors = Nour.colors
    val at by animateFloatAsState(mood.energy / 100f, Nour.settle(600), label = "mood")
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clearAndSetSemantics { contentDescription = spoken }, Arrangement.spacedBy(10.dp)) {
        Text(text, style = Nour.type.small, color = colors.muted, lines = 2)
        Spacer(Modifier.fillMaxWidth().height(20.dp).drawBehind {
            val hair = 1.dp.toPx()
            val r = 6.dp.toPx()
            fun x(part: Float) = (r + (size.width - 2 * r) * part).let { if (layoutDirection == LayoutDirection.Ltr) it else size.width - it }
            drawRect(colors.line, Offset(0f, center.y - hair / 2), Size(size.width, hair))
            drawRect(colors.muted, Offset(x(usual / 100f) - hair, 2.dp.toPx()), Size(2 * hair, size.height - 4.dp.toPx()))
            drawCircle(colors.surface, r + 2.dp.toPx(), Offset(x(at), center.y))
            drawCircle(colors.text, r, Offset(x(at), center.y))
        })
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(stringResource(R.string.calm), style = Nour.type.small, color = colors.muted)
            mood.tempo?.let { Text(stringResource(R.string.about_bpm, it), style = Nour.type.mono, color = colors.muted) }
            Text(stringResource(R.string.lively), style = Nour.type.small, color = colors.muted)
        }
    }
}

@Composable
private fun StreakLine(streak: Streak, words: Words) = Column(Modifier.fillMaxWidth()) {
    Heading(R.string.in_a_row)
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(2.dp)) {
        val longest = pluralStringResource(R.plurals.days, streak.longest, words.number(streak.longest))
        Text(if (streak.now > 0) pluralStringResource(R.plurals.streak_now, streak.now, words.number(streak.now)) else stringResource(R.string.streak_none), lines = 2)
        Text(
            if (streak.now == streak.longest) stringResource(R.string.streak_best) else stringResource(R.string.streak_longest, longest, words.date(LocalDate.ofEpochDay(streak.last))),
            style = Nour.type.small, color = Nour.colors.muted, lines = 2,
        )
    }
}

/** A page without anything to tell yet: an empty moon, and how it fills. */
@Composable
private fun NothingHeard(entrance: Entrance) = Column(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(20.dp)) {
    val colors = Nour.colors
    Spacer(Modifier.size(96.dp).arrives(entrance, 1, Arrivals.Wax).drawBehind { moon(Path(), center, size.minDimension / 2, 0f, colors.text, colors.raised, colors.line) })
    Column(Modifier.arrives(entrance, 3, Arrivals.Rise), Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.nothing_heard_yet), style = Nour.type.large, lines = 2)
        Help(stringResource(R.string.nothing_heard_yet_help))
    }
}

/** A year whose review can be watched. */
@Composable
internal fun OrbitRow(year: Int, overview: Overview, today: LocalDate, words: Words, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val period = Period.of(year)
    val time = words.duration(overview.totals.heardMs)
    EntryRow(
        stringResource(R.string.orbit, words.year(period.first)), stringResource(if (period.isOver(today)) R.string.orbit_heard else R.string.orbit_heard_so_far, time), modifier,
        picture = { Halo(remember(overview, year) { overview.times(period) }, Modifier.size(44.dp)) }, end = { Icon(Icons.Forward, Nour.colors.muted, 18.dp) }, onClick = onClick,
    )
}

/** A year in the size of an icon: how much was heard in each of its weeks, around a dark disc. */
@Composable
internal fun Halo(days: List<Long>, modifier: Modifier = Modifier) {
    val colors = Nour.colors
    Spacer(modifier.drawWithCache {
        val weeks = days.chunked(7) { it.sum() }
        val most = weeks.max().coerceAtLeast(1)
        val middle = Offset(size.width / 2, size.height / 2)
        val from = size.minDimension * 0.29f
        val room = size.minDimension / 2 - from
        val lines = FloatArray(4 * weeks.size) { i ->
            val angle = ((i / 4 + 0.5f) / weeks.size * 2 * PI).toFloat()
            val far = if (i % 4 < 2) from else from + room * weeks[i / 4] / most
            if (i % 2 == 0) middle.x + sin(angle) * far else middle.y - cos(angle) * far
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.2.dp.toPx(); color = colors.text.toArgb() }
        onDrawBehind {
            drawCircle(colors.line, from - 1.5.dp.toPx(), style = Stroke(1.dp.toPx()))
            drawIntoCanvas { it.nativeCanvas.drawLines(lines, paint) }
        }
    })
}

/** Whether listening is remembered, and the way to forget it. */
@Composable
private fun Remembering(desk: Desk, any: Boolean) = Column(Modifier.fillMaxWidth()) {
    val on by desk.model.statistics.on.collectAsStateWithLifecycle(null)
    Switch(R.string.remember_listening, R.string.remember_listening_help, on ?: return@Column) { desk.send(LibraryAction.RememberListening(it)) }
    if (!any) return@Column
    var asking by remember { mutableStateOf(false) }
    val view = remember { BringIntoViewRequester() }
    // The question is longer than the button was, and lies at the end of the page.
    LaunchedEffect(asking) { if (asking) { withFrameNanos { }; view.bringIntoView() } }
    Column(Modifier.bringIntoViewRequester(view).padding(horizontal = 20.dp, vertical = 16.dp), Arrangement.spacedBy(12.dp)) {
        if (!asking) TextButton(stringResource(R.string.delete_history)) { asking = true }
        else {
            Text(stringResource(R.string.delete_history_ask), lines = 8)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(stringResource(R.string.delete_history)) { asking = false; desk.send(LibraryAction.ForgetListening) }
                TextButton(stringResource(R.string.cancel)) { asking = false }
            }
        }
    }
}

/** A row of the history: a day, or a song that was heard on it. */
sealed interface Past {
    val key: String
    data class OfDay(val day: Long) : Past { override val key get() = "day $day" }
    data class Heard(val listen: Listen) : Past { override val key get() = "${listen.startedAt} ${listen.song.id}" }
}

/** Everything that was heard, day by day, the latest first. */
@Composable
internal fun HistoryPage(desk: Desk, ui: LibraryUi, player: PlayerState) {
    val list = rememberLazyListState()
    val rows = rememberRows(desk.model, "history") { desk.model.history() }
    val entrance = rememberEntrance(rows.isLoaded && hasCome())
    val words = rememberWords()
    val today = rememberToday()
    val actions = rememberSongActions(desk::act)
    // All times are as wide as a long one, so that what follows them stands in a column.
    val mono = Nour.type.mono
    val measurer = rememberTextMeasurer()
    val clock = with(LocalDensity.current) { remember(words, mono, density) { measurer.measure(words.clock(LocalTime.of(22, 0)), mono).size.width }.toDp() }
    Page(desk, ui, stringResource(R.string.history), list::gone, false, { desk.send(LibraryAction.Back) }) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item(contentType = "head") { ListName(stringResource(R.string.history), null, entrance, Modifier.padding(horizontal = 20.dp)) }
            if (rows.isEmpty()) item { Help(stringResource(R.string.nothing_heard_yet), Modifier.padding(20.dp)) }
            items(rows.itemCount, rows.itemKey { it.key }, rows.itemContentType { it::class.simpleName }) { i ->
                when (val row = rows[i]) {
                    null -> Spacer(Modifier.fillMaxWidth().height(Nour.row).lineBelow())
                    is Past.OfDay -> {
                        val day = LocalDate.ofEpochDay(row.day)
                        val name = when (ChronoUnit.DAYS.between(day, today)) {
                            0L -> stringResource(R.string.today)
                            1L -> stringResource(R.string.yesterday)
                            else -> if (day.year == today.year) words.day(day) else words.date(day)
                        }
                        Text(name, Modifier.fillMaxWidth().arrives(entrance, 1 + i, Arrivals.Swing).lineBelow().padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 10.dp).semantics { heading() }, Nour.type.large)
                    }
                    is Past.Heard -> Moment(row.listen, words, clock, player, actions, Modifier.arrives(entrance, 1 + i, Arrivals.Swing)) { desk.playThese(listOf(row.listen.song)) }
                }
            }
        }
    }
}

/** One time a song was heard. */
@Composable
private fun Moment(listen: Listen, words: Words, clock: Dp, player: PlayerState, actions: SongActionMaker, modifier: Modifier, onClick: () -> Unit) {
    val song = listen.song
    val colors = Nour.colors
    val current = song.id == player.current?.songId
    val own = remember(song, actions) { actions.of(song) }
    val time = remember(listen, words) { words.clock(LocalTime.ofSecondOfDay(Math.floorMod(listen.startedAt / 1000 + listen.zone * 60L, 86_400L))) }
    // Beside a column of large times there would be no room for the names. Then the time stands below them.
    val large = LocalDensity.current.fontScale > 1.3f && !isWide()
    val row = @Composable {
        Row(
            (if (listen.here) Modifier.rowActions(*own.all).clickable(onClick = onClick) else Modifier).fillMaxWidth().lineBelow().heightIn(min = Nour.row).padding(horizontal = 20.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            if (!large) Box(Modifier.width(clock + 1.dp), Alignment.CenterEnd) { Text(time, style = Nour.type.mono, color = colors.muted) }
            Box(Modifier.size(Nour.row - 14.dp).eclipsed(current)) { Cover(song.art, Covers.Size.TINY) }
            Column(Modifier.weight(1f)) {
                Text(song.title, color = if (current) colors.accent else if (listen.here) colors.text else colors.muted)
                Text(song.artist ?: stringResource(R.string.unknown_artist), style = Nour.type.small, color = colors.muted)
                if (large) Text(time, Modifier.padding(bottom = 6.dp), Nour.type.mono, colors.muted)
            }
            Text(time(listen.heardMs), style = Nour.type.mono, color = colors.muted)
        }
    }
    Box(modifier) { if (listen.here) SwipeRow(own.toEnd, own.toStart) { row() } else row() }
}
