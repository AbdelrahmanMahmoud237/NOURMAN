// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Paint
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.HeardGroup
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Night
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.moonlight
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberMoon
import java.text.NumberFormat
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** One part of the review of a year. */
@Composable
internal fun Part(chapter: Chapter, orbit: Orbit?, year: Int, show: Show, story: Story, words: Words, model: LibraryViewModel, connection: PlayerConnection) {
    if (chapter == Chapter.OPENING) return Opening(year, orbit, show, words)
    if (orbit == null) return
    when (chapter) {
        Chapter.TIME -> HowMuch(orbit, show, story, words)
        Chapter.SONGS -> AllSongs(orbit, show, words)
        Chapter.TOP_SONG -> TopSong(orbit, show, words) { connection.send(PlayerAction.PlaySongs(listOf(it))) }
        Chapter.TOP_FIVE -> TopFive(orbit, show, words)
        Chapter.ARTIST -> TopArtist(orbit, show, words, model)
        Chapter.MONTHS -> SongOfMonths(orbit, show, story, words)
        Chapter.SOUND -> Sound(orbit, show, words)
        Chapter.HOURS -> DayAndNight(orbit, show, story, words)
        Chapter.MOON -> OwnMoon(orbit, show, words)
        else -> ToKeep(orbit, show, words, model, connection)
    }
}

/** Stars behind the parts, where the picture is and no text. Each part has its own, and they stand still, so they cost nothing. */
internal fun Modifier.starry(seed: Int, color: Color): Modifier = drawWithCache {
    val random = Random(7919 * seed + 1)
    val beside = size.width > size.height
    fun x() = random.nextFloat() * if (beside) size.width / 2 else size.width
    fun y() = random.nextFloat() * if (beside) size.height else size.height * 0.62f
    val stars = listOf(Triple(1f, 48, 0.30f), Triple(1.5f, 18, 0.45f), Triple(2.2f, 5, 0.75f)).map { (wide, count, bright) ->
        FloatArray(2 * count) { if (it % 2 == 1) y() else if (beside && layoutDirection == LayoutDirection.Rtl) size.width - x() else x() } to
            Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = wide.dp.toPx(); strokeCap = Paint.Cap.ROUND; this.color = color.copy(alpha = bright).toArgb() }
    }
    onDrawBehind { drawIntoCanvas { canvas -> for ((places, paint) in stars) canvas.nativeCanvas.drawPoints(places, paint) } }
}

/** A picture, and what it says below it. On a turned phone they stand side by side. */
@Composable
private fun Scene(picture: @Composable BoxScope.() -> Unit, text: @Composable ColumnScope.() -> Unit) {
    if (isWide()) Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
        Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center, content = picture)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally, text)
    } else BoxWithConstraints(Modifier.fillMaxSize()) {
        // Large text may take half of the page. What does not fit there can be scrolled to.
        val most = maxHeight * 0.6f
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), Alignment.Center, content = picture)
            Column(
                Modifier.fillMaxWidth().heightIn(max = most).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally, text,
            )
        }
    }
}

/** What a part is about, in large letters. */
@Composable
private fun Big(text: String, modifier: Modifier = Modifier, size: TextUnit = 32.sp, align: TextAlign = TextAlign.Center) = BasicText(
    text, modifier.semantics { heading() }, Nour.type.display.copy(color = Nour.colors.text, fontSize = size, lineHeight = size * 1.14f, textAlign = align, lineBreak = LineBreak.Heading),
    maxLines = 3, overflow = TextOverflow.Ellipsis,
)

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) = BasicText(text, modifier, Nour.type.body.copy(color = Nour.colors.muted, textAlign = TextAlign.Center, lineBreak = LineBreak.Heading), maxLines = 8)

@Composable
internal fun percent(part: Float, words: Words): String = remember(part, words) { NumberFormat.getPercentInstance(words.locale).format(part) }

/** The name of the review. The number stands out from the word, as in the name of the app. */
@Composable
internal fun orbitName(number: String): AnnotatedString {
    val name = stringResource(R.string.orbit, number)
    val gray = Nour.colors.brandGray
    val white = Nour.colors.text
    return remember(name, number, gray, white) {
        buildAnnotatedString {
            append(name)
            addStyle(SpanStyle(gray), 0, name.length)
            name.indexOf(number).let { if (it >= 0) addStyle(SpanStyle(white), it, it + number.length) }
        }
    }
}

/** A total eclipse ends, and behind it is the year. */
@Composable
private fun Opening(year: Int, orbit: Orbit?, show: Show, words: Words) = Scene({ Totality(show) }) {
    Box(Modifier.clipToBounds()) {
        BasicText(
            orbitName(words.year(LocalDate.of(year, 1, 1))), Modifier.comes(show, 1.9f, Arrivals.Moonrise, 1.3f).semantics { heading() }, Nour.type.display.copy(fontSize = 58.sp, lineHeight = 66.sp),
            maxLines = 1, autoSize = TextAutoSize.StepBased(24.sp, 58.sp, 1.sp),
        )
    }
    if (orbit != null) Note(stringResource(if (orbit.isOver) R.string.orbit_over else R.string.orbit_so_far), Modifier.comes(show, 2.9f))
}

@Composable
private fun Totality(show: Show) {
    val picture = rememberMoon()
    val colors = Nour.colors
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val r = size.minDimension * 0.38f
        val middle = Offset(size.width / 2, size.height / 2)
        val disc = Path().apply { addOval(Rect(middle, r + 1)) }
        val shadow = r * 1.05f
        val around = minOf(r * 1.55f, middle.y)
        val inner = r * 0.97f / around
        val corona = Brush.radialGradient(
            0f to Color.Transparent, inner to Color.Transparent, inner + 0.01f to colors.text.copy(alpha = 0.75f), inner + 0.05f to colors.text.copy(alpha = 0.26f),
            inner + 0.16f to colors.text.copy(alpha = 0.08f), 1f to Color.Transparent, center = middle, radius = around,
        )
        val spark = Brush.radialGradient(0f to Color.White, 0.12f to Color.White.copy(alpha = 0.9f), 0.3f to Color.White.copy(alpha = 0.22f), 1f to Color.Transparent, center = Offset.Zero, radius = r * 0.7f)
        onDrawBehind {
            val gone = show.glide(1f, 3.2f)
            if (gone > 0f && picture != null) moonlight(picture, middle, r)
            val at = Offset(middle.x + gone * (r + shadow) * 1.02f, middle.y)
            if (gone < 1f) clipPath(disc) {
                drawCircle(colors.shadow, shadow, at)
                drawCircle(colors.accent, shadow, at, 0.16f * (gone * 8).coerceAtMost(1f), Stroke(14.dp.toPx()))
                drawCircle(colors.accent, shadow, at, (gone * 8).coerceAtMost(1f), Stroke(2.dp.toPx()))
            }
            drawCircle(corona, around, middle, (show.progress(0f, 1f) * (1 - gone * 1.6f)).coerceIn(0f, 1f))
            // The first light at the edge.
            val flash = sin(PI.toFloat() * ((show.time - 0.95f) / 1.3f).coerceIn(0f, 1f))
            if (flash > 0f) translate(middle.x - r, middle.y) { drawCircle(spark, r * 0.7f, Offset.Zero, flash) }
        }
    })
}

@Composable
private fun HowMuch(orbit: Orbit, show: Show, story: Story, words: Words) {
    var chosen by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(chosen) { story.points = chosen != null }
    val totals = orbit.overview.totals
    val counts = show.reached(0.5f)
    val said = stringResource(R.string.value_of)
    val at = chosen
    Scene({
        Corona(
            orbit.times, remember(orbit, words) { monthMarks(orbit.period, words) }, "", at, { (show.time / 2.8f).coerceAtMost(1f) }, Modifier,
            remember(orbit, words) { monthSums(orbit.period, orbit.times, words, said) }, { chosen = it },
        ) {
            Column(Modifier.fillMaxWidth(RIM * 0.7f), horizontalAlignment = Alignment.CenterHorizontally) {
                val time = if (at == null) totals.heardMs else orbit.times[at]
                val text = words.duration(time)
                val style = Nour.type.display.copy(fontSize = 68.sp, lineHeight = 76.sp)
                Rolling(if (counts) text else text.map { if (it.isDigit()) it - it.digitToInt() else it }.joinToString(""), style, Modifier.fits(), spoken = words.duration(time, true))
                Note(if (at == null) pluralStringResource(R.plurals.plays, totals.plays, words.number(totals.plays)) else words.day(orbit.period.day(at)))
            }
        }
    }) {
        val days = (totals.heardMs / 86_400_000).toInt()
        if (days > 0) Big(pluralStringResource(R.plurals.orbit_days, days, words.number(days)), Modifier.comes(show, 1.6f), 26.sp)
        Note(stringResource(R.string.orbit_on_days, words.number(totals.days), words.number(orbit.passed)), Modifier.comes(show, 2.1f))
        val before = orbit.overview.before
        if (before != null && abs(totals.heardMs - before) >= maxOf(before / 20, 300_000)) Note(
            stringResource(if (totals.heardMs > before) R.string.year_more else R.string.year_less, words.duration(abs(totals.heardMs - before))), Modifier.comes(show, 2.4f),
        )
    }
}

/** Every song is a point. They are laid as a sunflower lays its seeds, the first of the year in the middle. */
@Composable
private fun AllSongs(orbit: Orbit, show: Show, words: Words) = Scene({
    val colors = Nour.colors
    val dots = orbit.dots
    val top = orbit.report.songs.firstOrNull()?.song?.id
    Spacer(Modifier.aspectRatio(1f).drawWithCache {
        val middle = Offset(size.width / 2, size.height / 2)
        val far = size.minDimension / 2 - 8.dp.toPx()
        val room = far * sqrt(PI.toFloat() / dots.size)
        val spacing = room.coerceAtMost(40.dp.toPx())
        val most = dots.maxOf { it.times }.coerceAtLeast(1)
        fun place(i: Int): Offset {
            val r = spacing * sqrt((i + 0.5f) / PI.toFloat())
            val angle = i * GOLDEN
            return Offset(middle.x + cos(angle) * r, middle.y + sin(angle) * r)
        }
        // Points of the same size and color are drawn together.
        val groups = dots.indices.filter { dots[it].song != top }.groupBy { i -> (sqrt(dots[i].times.toFloat() / most) * 3.99f).toInt().coerceAtMost(3) to dots[i].new }.map { (kind, members) ->
            val (size, new) = kind
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = (spacing * SIZES[size]).coerceAtLeast(1.2.dp.toPx())
                strokeCap = Paint.Cap.ROUND
                color = (if (new) colors.text else lerp(colors.raised, colors.text, 0.38f)).toArgb()
            }
            Triple(members.toIntArray(), FloatArray(2 * members.size) { j -> place(members[j / 2]).let { if (j % 2 == 0) it.x else it.y } }, paint)
        }
        val one = dots.indexOfFirst { it.song == top }
        onDrawBehind {
            val out = show.progress(0.2f, 3.4f)
            val shown = (dots.size * out).toInt()
            rotate(-150f * (1 - show.progress(0f, 4.6f)), middle) {
                drawIntoCanvas { canvas ->
                    for ((members, places, paint) in groups) {
                        val count = members.binarySearch(shown).let { if (it < 0) -it - 1 else it }
                        if (count > 0) canvas.nativeCanvas.drawPoints(places, 0, 2 * count, paint)
                    }
                }
                if (one in 0 until shown) {
                    val glow = show.progress(3.4f, 0.8f)
                    drawCircle(lerp(colors.text, colors.accent, glow), maxOf(spacing * SIZES[3] / 2, 2.5.dp.toPx()) * (1 + 0.25f * glow), place(one))
                }
            }
        }
    })
}) {
    val totals = orbit.overview.totals
    val new = orbit.dots.count { it.new }
    Big(pluralStringResource(R.plurals.orbit_songs, totals.songs, words.number(totals.songs)), Modifier.comes(show, 0.6f))
    Note(if (new > 0) pluralStringResource(R.plurals.orbit_new, new, words.number(new)) else stringResource(R.string.orbit_none_new), Modifier.comes(show, 1.4f))
    Note(stringResource(R.string.orbit_stood_out), Modifier.comes(show, 3.6f))
}

/** The angle between two seeds of a sunflower. */
private const val GOLDEN = 2.3999632f
private val SIZES = floatArrayOf(0.30f, 0.44f, 0.60f, 0.80f)

/** The most played song rises, and then a ray comes out for each day with it. */
@Composable
private fun TopSong(orbit: Orbit, show: Show, words: Words, onPlay: (Song) -> Unit) {
    val top = orbit.report.songs[0]
    val rays = remember(orbit) { LongArray(orbit.period.days).also { all -> for (day in orbit.ofSong) all[(day.day - orbit.period.span.first).toInt()] = day.heardMs }.toList() }
    Scene({
        Corona(rays, emptyList(), "", null, { ((show.time - 1.5f) / 2.4f).coerceIn(0f, 1f) }) {
            Box(Modifier.fillMaxSize(RIM - 0.01f).clip(CircleShape)) { MoonDisc(top.song.art, Covers.Size.FULL, Modifier.fillMaxSize().comes(show, 0.2f, Arrivals.Moonrise, 1.9f)) }
        }
    }) {
        Note(stringResource(R.string.chapter_top_song), Modifier.comes(show, 1f))
        Big(top.song.title, Modifier.comes(show, 1.2f))
        Text(top.song.artist ?: stringResource(R.string.unknown_artist), Modifier.comes(show, 1.4f), Nour.type.large)
        val plays = pluralStringResource(R.plurals.plays, top.times, words.number(top.times))
        Note(stringResource(R.string.orbit_song_days, plays, pluralStringResource(R.plurals.days, orbit.ofSong.size, words.number(orbit.ofSong.size))), Modifier.comes(show, 2f))
        if (top.here) TextButton(stringResource(R.string.play), Modifier.comes(show, 2.4f), Icons.Play) { onPlay(top.song) }
    }
}

/**
 * A list of up to five with its name above it and something [below], in the middle of the page. On a turned phone the list stands
 * beside them. It is told how high each entry may be.
 */
@Composable
private fun Listed(title: Int, show: Show, below: (@Composable () -> Unit)? = null, list: @Composable (high: Dp) -> Unit) {
    val name = @Composable {
        Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp).clipToBounds()) { Big(stringResource(title), Modifier.comes(show, 0.1f, Arrivals.Moonrise), align = TextAlign.Start) }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
        val high = maxHeight
        if (isWide()) Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(0.42f).verticalScroll(rememberScrollState())) { name(); below?.invoke() }
            Column(Modifier.weight(0.58f).verticalScroll(rememberScrollState())) { list(high / 5) }
        } else Column(Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            name()
            list((high - 76.dp) / 5)
            below?.invoke()
        }
    }
}

/** From the fifth to the first, one after the other. */
@Composable
private fun TopFive(orbit: Orbit, show: Show, words: Words) = Listed(R.string.chapter_top_five, show) { room ->
    val high = room.coerceIn(44.dp, 72.dp)
    val songs = orbit.report.songs.take(5)
    val most = songs[0].times.coerceAtLeast(1)
    songs.forEachIndexed { i, heard ->
        val at = 0.7f + 0.55f * (songs.size - 1 - i)
        val song = heard.song
        Box(Modifier.comes(show, at, Arrivals.Swing)) {
            Share(if (show.reached(at + 0.2f)) heard.times.toFloat() / most else 0f, high = high) {
                Box(Modifier.widthIn(min = 26.dp), Alignment.Center) { Text(words.number(i + 1), style = Nour.type.display.copy(fontSize = 28.sp, lineHeight = 34.sp), color = if (i == 0) Nour.colors.text else Nour.colors.muted) }
                Box(Modifier.size(high - 14.dp)) { Cover(song.art, Covers.Size.SMALL) }
                Column(Modifier.weight(1f)) {
                    Text(song.title, lines = if (high < 60.dp) 1 else 2)
                    Text(song.artist ?: stringResource(R.string.unknown_artist), style = Nour.type.small, color = Nour.colors.muted)
                }
                Text(stringResource(R.string.times, heard.times), style = Nour.type.mono)
            }
        }
    }
}

/** The picture of an artist, or else a cover of theirs, or a plain moon. */
@Composable
private fun Portrait(artist: HeardGroup, model: LibraryViewModel, size: Covers.Size, modifier: Modifier) {
    val covers = if (artist.group.art == null) rememberCovers(model, Scope.In(GroupKind.ARTIST, artist.group.key)) else null
    val art = artist.group.art ?: covers?.firstOrNull()
    MoonDisc(art, size, modifier, if (art == null) 0.5f else null)
}

/** The most heard artist, and the next four on their orbits. */
@Composable
private fun TopArtist(orbit: Orbit, show: Show, words: Words, model: LibraryViewModel) {
    val artists = orbit.report.artists
    val top = artists[0]
    Scene({
        val line = Nour.colors.line
        BoxWithConstraints(Modifier.aspectRatio(1f), Alignment.Center) {
            val side = maxWidth
            fun path(rank: Int) = 0.245f + 0.072f * (rank - 1)
            Spacer(Modifier.fillMaxSize().drawBehind {
                for (rank in 1 until minOf(5, artists.size)) drawArc(
                    line, -90f, 360 * show.progress(0.5f + 0.2f * rank, 1.4f), false, Offset(center.x - size.width * path(rank), center.y - size.width * path(rank)),
                    Size(2 * size.width * path(rank), 2 * size.width * path(rank)), style = Stroke(1.dp.toPx()),
                )
            })
            Portrait(top, model, Covers.Size.FULL, Modifier.size(side * 0.36f).comes(show, 0.1f, Arrivals.Wax, 1.2f))
            for (rank in 1 until minOf(5, artists.size)) {
                Portrait(artists[rank], model, Covers.Size.SMALL, Modifier.size(side * (0.135f - 0.012f * rank)).graphicsLayer {
                    // They come from far away and slow down, those farther out more slowly, as planets do.
                    val come = show.progress(0.4f + 0.25f * rank, 1.8f)
                    val angle = rank * 2.4f - 0.9f - (2.6f - 0.4f * rank) * exp(-show.time / 4)
                    val r = side.toPx() * (path(rank) + 0.3f * (1 - come))
                    translationX = cos(angle) * r
                    translationY = sin(angle) * r
                    alpha = come
                })
            }
        }
    }) {
        Note(stringResource(R.string.chapter_artist), Modifier.comes(show, 0.7f))
        Big(top.group.name.orEmpty(), Modifier.comes(show, 0.9f))
        Note(stringResource(R.string.day_and_plays, words.duration(top.heardMs), pluralStringResource(R.plurals.plays, top.times, words.number(top.times))), Modifier.comes(show, 1.2f))
        FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(2.dp)) {
            for (rank in 1 until minOf(5, artists.size)) Row(Modifier.comes(show, 1.2f + 0.25f * rank), Arrangement.spacedBy(6.dp)) {
                Text(words.number(rank + 1), Modifier.alignByBaseline(), Nour.type.mono, Nour.colors.muted)
                Text(artists[rank].group.name.orEmpty(), Modifier.alignByBaseline(), Nour.type.small)
            }
        }
    }
}

/** The months stand in a circle like the hours of a clock. One after the other shows its song. */
@Composable
private fun SongOfMonths(orbit: Orbit, show: Show, story: Story, words: Words) {
    val last = orbit.months.indexOfLast { it != null }
    var chosen by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(chosen) { story.points = chosen != null }
    val first = orbit.months.indexOfFirst { it != null }
    val runs by remember(show) { derivedStateOf { (first + ((show.time - 1.6f) / 0.62f).toInt().coerceAtLeast(0)).coerceAtMost(last) } }
    val at = chosen ?: runs
    val colors = Nour.colors
    Scene({
        // The year runs from left to right in every language, and so does this circle.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(Modifier.aspectRatio(1f), Alignment.Center) {
                val side = maxWidth
                orbit.months.forEachIndexed { i, heard ->
                    val angle = ((i + 0.5f) / 12 * 2 * PI).toFloat()
                    val near by animateFloatAsState(if (i == at) 1f else 0f, Nour.settle(320), label = "near")
                    val month = words.month(orbit.period.first.plusMonths(i.toLong()))
                    val said = stringResource(R.string.value_of, month, heard?.song?.title ?: stringResource(R.string.orbit_no_song))
                    val disc = side * 0.165f + 12.dp
                    Box(Modifier.size(maxOf(disc, 46.dp)).graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        val come = show.progress(0.1f + 0.09f * i, 0.9f)
                        val r = side.toPx() * 0.41f * (0.4f + 0.6f * come)
                        translationX = sin(angle) * r
                        translationY = -cos(angle) * r
                        scaleX = (0.84f + 0.16f * near) * (0.5f + 0.5f * come)
                        scaleY = scaleX
                        alpha = come * (0.5f + 0.5f * near)
                    }.clip(CircleShape).clickable(heard != null, role = Role.RadioButton) { chosen = if (chosen == i) null else i }.semantics { contentDescription = said; selected = i == at }, Alignment.Center) {
                        Box(Modifier.size(disc).drawBehind { if (near > 0f) drawCircle(colors.accent, size.minDimension / 2 - 2.dp.toPx(), alpha = near, style = Stroke(2.dp.toPx())) }.padding(6.dp)) {
                            if (heard != null) MoonDisc(heard.song.art, Covers.Size.SMALL, Modifier.fillMaxSize(), if (heard.song.art == null) 0.5f else null)
                            else Spacer(Modifier.fillMaxSize().drawBehind { drawCircle(colors.line, size.minDimension / 2 - 1.dp.toPx(), style = Stroke(1.dp.toPx())) })
                        }
                    }
                }
                val song = orbit.months[at]?.song
                AnimatedContent(at to song, Modifier.width(side * 0.56f), { fadeIn(Nour.settle(260)) togetherWith fadeOut(Nour.settle(120)) }, Alignment.Center, label = "month") { (month, song) ->
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                        Text(words.month(orbit.period.first.plusMonths(month.toLong())), style = Nour.type.small, color = colors.muted)
                        if (song != null) {
                            BasicText(song.title, style = Nour.type.display.copy(color = colors.text, fontSize = 24.sp, lineHeight = 28.sp, textAlign = TextAlign.Center), maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(song.artist ?: stringResource(R.string.unknown_artist), style = Nour.type.small, color = colors.muted)
                        }
                    }
                }
            }
        }
    }) { Big(stringResource(R.string.chapter_months), Modifier.comes(show, 0.8f)) }
}

/** The genres are as large as the time spent with them. */
@Composable
private fun Sound(orbit: Orbit, show: Show, words: Words) {
    val genres = orbit.report.genres.filter { it.group.name != null }.take(5)
    val most = genres.firstOrNull()?.heardMs?.coerceAtLeast(1) ?: 1
    val mood = orbit.report.mood
    val usual = orbit.report.usualEnergy
    Listed(R.string.chapter_sound, show, if (mood == null || usual == null) null else { { Box(Modifier.padding(top = 20.dp).comes(show, 0.8f + 0.28f * genres.size)) { MoodScale(mood, usual) } } }) { high ->
        genres.forEachIndexed { i, genre ->
            // Small screens get smaller names.
            val size = ((16 + 28 * sqrt(genre.heardMs.toFloat() / most)) * (high / 58.dp).coerceIn(0.6f, 1f)).sp
            Row(Modifier.fillMaxWidth().comes(show, 0.6f + 0.28f * i, Arrivals.Side, 1.1f).semantics(true) { }.padding(horizontal = 20.dp, vertical = 2.dp), Arrangement.spacedBy(12.dp)) {
                BasicText(
                    genre.group.name.orEmpty(), Modifier.weight(1f).alignByBaseline(), Nour.type.display.copy(color = Nour.colors.text, fontSize = size, lineHeight = size * 1.16f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(16.sp, size, 1.sp),
                )
                Text(words.duration(genre.heardMs), Modifier.alignByBaseline(), Nour.type.mono, Nour.colors.muted)
            }
        }
    }
}

/** A clock of the whole day, with midnight at the top. */
@Composable
private fun DayAndNight(orbit: Orbit, show: Show, story: Story, words: Words) {
    var chosen by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(chosen) { story.points = chosen != null }
    val times = orbit.report.byHour
    val best = remember(times) { times.indices.maxBy { times[it] + times[(it + 1) % 24] + times[(it + 2) % 24] } }
    val at = chosen ?: remember(times) { times.indices.maxBy { times[it] } }
    val said = stringResource(R.string.value_of)
    Scene({ BoxWithConstraints(contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        val roomy = side > 230.dp
        Corona(
            times, remember(words, roomy) { List(4) { it / 4f to words.hour(it * 6) }.filterIndexed { i, _ -> roomy || i % 2 == 0 } }, "", if (chosen != null || show.reached(2.2f)) at else null, { (show.time / 2.4f).coerceAtMost(1f) }, Modifier,
            remember(times, words) { times.mapIndexed { i, ms -> String.format(words.locale, said, words.hour(i), words.duration(ms, true)) } }, { chosen = it },
        ) {
            Column(Modifier.width(if (roomy) side * RIM - 92.dp else side * RIM * 0.8f).comes(show, 1.6f), horizontalAlignment = Alignment.CenterHorizontally) {
                Rolling(words.duration(times[at]), Nour.type.display.copy(fontSize = 44.sp, lineHeight = 50.sp), Modifier.fits(), spoken = words.duration(times[at], true))
                Text(words.hour(at), Modifier.fits(), color = Nour.colors.muted)
            }
        }
    } }) {
        Big(stringResource(R.string.mostly_between, words.hour(best), words.hour(best + 3)), Modifier.comes(show, 1f), 26.sp)
        orbit.longest?.let { Note(stringResource(R.string.orbit_longest_day, words.day(LocalDate.ofEpochDay(it.day)), words.duration(it.heardMs)), Modifier.comes(show, 1.8f)) }
        if (orbit.row.longest > 1) Note(pluralStringResource(R.plurals.orbit_row, orbit.row.longest, words.number(orbit.row.longest)), Modifier.comes(show, 2.3f))
    }
}

/** The moon at [phase]. It waxes, or wanes, until it is there. */
@Composable
internal fun PhaseMoon(phase: Float, grown: () -> Float, modifier: Modifier = Modifier) {
    val picture = rememberMoon()
    val color = Nour.colors.shadow
    Spacer(modifier.drawWithCache {
        val night = Night(color)
        val middle = Offset(size.width / 2, size.height / 2)
        onDrawBehind { if (picture != null) moonlight(picture, middle, size.minDimension / 2, night, if (phase <= 0.5f) phase * grown() else 1 - (1 - phase) * grown()) }
    })
}

@Composable
private fun OwnMoon(orbit: Orbit, show: Show, words: Words) = Scene({
    PhaseMoon(orbit.phase, { show.glide(0.4f, 2.6f) }, Modifier.fillMaxSize(0.76f))
}) {
    Note(stringResource(R.string.chapter_moon), Modifier.comes(show, 1.4f))
    Big(stringResource(moonName(orbit.phase)), Modifier.comes(show, 1.6f), 38.sp)
    MoonNotes(orbit, words, Modifier.comes(show, 2.3f), Modifier.comes(show, 3f))
}

/** Why the moon looks as it does. */
@Composable
internal fun MoonNotes(orbit: Orbit, words: Words, first: Modifier = Modifier, second: Modifier = Modifier) {
    Note(stringResource(R.string.moon_light, percent(orbit.daylight, words), words.hour(6), words.hour(18)), first)
    Note(stringResource(if (orbit.favorites < 0.5f) R.string.moon_grows else R.string.moon_shrinks, percent(orbit.favorites, words)), second)
}
