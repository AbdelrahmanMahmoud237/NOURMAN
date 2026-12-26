// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.res.Resources
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Mix
import io.github.abdelrahmanmahmoud237.nourman.library.MixKind
import io.github.abdelrahmanmahmoud237.nourman.library.Recent
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.library.Tonight
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Directed
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Night
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.PlayPause
import io.github.abdelrahmanmahmoud237.nourman.theme.SignButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.moonlight
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberMoon
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

/** How far the covers of the mix reach up over the moon. */
private val Overlap = 22.dp
private val MoonTop = 6.dp
private val MoonSide = 12.dp

/** The first page: a mix for tonight by the light of the moon, and the ways back to what was heard before. */
@Composable
internal fun HomePage(desk: Desk, ui: LibraryUi, visible: Boolean, list: LazyListState) {
    val home = desk.model.home
    val words = rememberWords()
    val (night, isEvening) = rememberNight()
    val today = rememberToday()
    val sky = remember(night) { Dial.of(Home.sky(night)) }
    val scope = rememberCoroutineScope()
    val dial = remember(sky) { Dial(scope, sky, home.turned.value) }
    LaunchedEffect(dial) { snapshotFlow { if (dial.isTurned) dial.at else null }.collect { home.turned.value = it } }

    val tonight = rememberLive(visible, night, home.knownTonight) { home.tonight(night) }
    val season = inReview(today)
    val week = remember(today, words) { Period.of(Stretch.WEEK, today, weekStart(words.locale)) }
    val heard = rememberLive(visible, week to season, home.knownHeard) { home.heard(week, season) }
    val recents = rememberLive(visible, Unit, home.knownRecents) { home.recents }
    val mixes = rememberLive(visible, night, home.knownMixes) { home.mixes(night) }
    val vibes = rememberLive(visible, Unit, home.knownVibes) { home.vibes }
    val albums = rememberLive(visible, Unit, home.knownAlbums) { home.albums }
    if (visible) ReportDrawnWhen { tonight != null }
    val hasMusic = tonight?.songs?.isNotEmpty() == true
    val entrance = rememberEntrance(visible && tonight != null && hasCome())
    // The rest comes at once, so that nothing on the page is pushed down by what is found later.
    val isWhole = heard != null && recents != null && mixes != null && vibes != null && albums != null
    val below = rememberEntrance(visible && hasMusic && isWhole && hasCome())
    val grown = rememberGrowth(visible && tonight != null && hasCome(), 1500)
    val moonrise = LocalMoonrise.current
    // When the first songs are found, the mix comes in by itself.
    val text = key(hasMusic) { rememberEntrance(visible && tonight != null && hasCome()) { moonrise?.isOnText == true } }
    val arc = rememberEntrance(visible && hasMusic && hasCome()) { moonrise?.isOnCovers == true }
    val title = stringResource(if (isEvening) R.string.home_tonight else R.string.home_today)
    val diameter = moonSize()
    if (moonrise != null) {
        val waits = visible && !list.canScrollBackward
        SideEffect { moonrise.expect(waits) }
    }
    if (tonight == null) return Spacer(Modifier.fillMaxSize())

    LazyColumn(Modifier.moonshine(dial, grown, list, diameter).fillMaxSize(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
        item("tonight") { Hero(desk, ui, title, dial, tonight, diameter, grown, list, entrance, text, arc, words) }
        if (!isWhole || !hasMusic) return@LazyColumn
        if (season != null) heard.year?.let { item("review") { Review(season, it, today, words, Modifier.arrives(below, 0, Arrivals.Rise)) { desk.openOrbit(season) } } }
        if (!recents.isNullOrEmpty()) item("recents") {
            Heading(R.string.jump_back_in, modifier = Modifier.arrives(below, 0, Arrivals.Rise))
            Recents(desk, ui, recents, below)
        }
        val posters = mixes.orEmpty().map { mix -> Poster(mix.kind.name + mix.name, mix.scope, { mix.title() }, { mix.detail() }) { desk.send(LibraryAction.OpenMix(mix)) } } +
            vibes.orEmpty().map { vibe ->
                Poster("vibe ${vibe.key}", Scope.In(GroupKind.VIBE, vibe.key), { vibe.name.orEmpty() }, { pluralStringResource(R.plurals.songs, vibe.songs, vibe.songs) }) { desk.send(LibraryAction.OpenGroup(GroupKind.VIBE, vibe)) }
            }
        if (posters.isNotEmpty()) item("mixes") {
            Heading(R.string.mixes, R.string.all_vibes.takeIf { Tab.VIBES !in ui.bar }, { desk.send(LibraryAction.OpenTab(Tab.VIBES)) }, Modifier.arrives(below, 2, Arrivals.Rise))
            Posters(desk, posters, below)
        }
        heard.week?.let { item("week") { Week(week, it, today, words, below) { desk.send(LibraryAction.OpenTab(Tab.LISTENING)) } } }
        if (!albums.isNullOrEmpty()) item("albums") {
            Heading(R.string.tab_recent, R.string.all_recent, { desk.send(LibraryAction.OpenTab(Tab.RECENT)) }, Modifier.arrives(below, 6, Arrivals.Rise))
            Shelf(albums.map { album ->
                exhibit(ui, album, album.name ?: stringResource(R.string.unknown_album), album.detail ?: stringResource(R.string.various_artists)) { desk.send(LibraryAction.OpenGroup(GroupKind.ALBUM, it)) }
            }, below, 4)
        }
    }
}

/** The day whose night it is or will be next, and whether it is evening already. */
@Composable
private fun rememberNight(): Pair<LocalDate, Boolean> {
    fun now() = Home.night(LocalDateTime.now())
    var night by remember { mutableStateOf(now()) }
    LaunchedEffect(night) {
        delay(Duration.between(LocalDateTime.now(), Home.change(night)).toMillis().coerceAtLeast(0) + 500)
        night = now()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { night = now() }
    return night
}

@Composable
private fun moonSize(): Dp {
    val window = LocalWindowInfo.current.containerSize
    val wide = isWide()
    return with(LocalDensity.current) { (if (wide) window.height * 0.5f else minOf(window.width * 0.62f, window.height * 0.33f)).toDp() }
}

/** The moon of tonight with its mix, or with what is missing for one. */
@Composable
private fun Hero(
    desk: Desk, ui: LibraryUi, title: String, dial: Dial, tonight: Tonight, diameter: Dp, grown: () -> Float, list: LazyListState,
    entrance: Entrance, text: Entrance, arc: Entrance, words: Words,
) {
    val wide = isWide()
    // On its way the moon passes over the text. The covers come after it, because they will lie on its edge.
    val height = if (LocalMoonrise.current?.isUp == true) 1f else 0f
    val large = LocalDensity.current.fontScale > 1.3f
    val hasMusic = tonight.songs.isNotEmpty()
    // The moon stays where it is while the page goes up, and falls back into the dark before the text reaches it.
    val moon = @Composable { modifier: Modifier ->
        TurningMoon(dial, tonight.byMoon, grown, words, modifier.graphicsLayer {
            alpha = list.up(this)
            if (alpha > 0f) translationY = list.firstVisibleItemScrollOffset.toFloat()
            (0.9f + 0.1f * alpha).let { scaleX = it; scaleY = it }
        }.size(diameter))
    }
    val called by remember(dial) { derivedStateOf { moonName(Dial.phase(dial.at)) } }
    val name = @Composable {
        Column(Modifier.padding(horizontal = 20.dp)) {
            ListName(title, null, entrance)
            Text(
                stringResource(called), Modifier.widthIn(max = if (wide || large) Dp.Unspecified else 104.dp).arrives(entrance, 2, Arrivals.Rise),
                Nour.type.small, Nour.colors.muted, 2,
            )
        }
    }
    val rest = @Composable {
        if (hasMusic) Arc(tonight.songs, arc, Modifier.zIndex(2 * height).padding(horizontal = 20.dp)) { desk.send(LibraryAction.OpenMix(tonight.mix)) }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp), Arrangement.spacedBy(12.dp)) {
            if (!ui.hasPermission && ui.shown == ui.bar.first()) PermissionRequest(desk.model, Modifier.arrives(text, 3, Arrivals.Rise))
            ScanStatus(desk.model)
            if (!hasMusic) Empty(desk.model, ui, Modifier.arrives(text, 4, Arrivals.Rise)) else {
                Why(desk, dial, tonight, words, Modifier.arrives(text, 4, Arrivals.Rise))
                Row(Modifier.arrives(text, 5, Arrivals.Rise), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    if (tonight.byMoon) Turns(dial, Modifier.weight(1f)) else Facts(songsAndTime(tonight.songs.size, tonight.songs.sumOf { it.durationMs }), Modifier.weight(1f))
                    SignButton(stringResource(R.string.play_tonight), size = 56.dp, frame = Nour.colors.accent, onClick = { desk.playMix(tonight.songs) }) { PlayPause(false, Nour.colors.accent, 26.dp) }
                }
            }
        }
    }
    if (wide) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        moon(Modifier.zIndex(height).padding(start = MoonSide, top = MoonTop))
        Column(Modifier.weight(1f)) {
            name()
            Spacer(Modifier.height(8.dp))
            rest()
        }
    } else Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Box(Modifier.zIndex(height).fillMaxWidth().height(MoonTop + diameter - if (large || !hasMusic) 0.dp else Overlap)) {
            if (!large) name()
            Box(Modifier.align(Alignment.TopEnd).wrapContentSize(Alignment.TopEnd, true)) { moon(Modifier.padding(top = MoonTop, end = MoonSide)) }
        }
        if (large) name()
        rest()
    }
}

/** How much of the moon can still be seen when the page goes up, from 1 to 0. */
private fun LazyListState.up(density: Density): Float {
    if (firstVisibleItemIndex > 0) return 0f
    val near = (1 - firstVisibleItemScrollOffset / with(density) { 120.dp.toPx() }).coerceAtLeast(0f)
    return near * near
}

/** The light around the moon, and the [stars], which can only be seen while the moon is dark. */
internal class Moonshine(stars: List<Offset>, val middle: Offset, private val radius: Float, private val color: Color) {
    private val glow = Brush.radialGradient(
        0f to color.copy(alpha = 0.34f), 0.5f to color.copy(alpha = 0.13f), 0.75f to color.copy(alpha = 0.035f), 1f to Color.Transparent, center = middle, radius = REACH * radius,
    )
    private val small: List<Offset>
    private val bright: List<Offset>

    init {
        val random = Random(3)
        stars.partition { random.nextFloat() < 0.8f }.let { small = it.first; bright = it.second }
    }

    fun DrawScope.glow(strength: Float) = drawCircle(glow, REACH * radius, middle, strength)

    fun DrawScope.stars(strength: Float) {
        if (strength < 0.02f) return
        drawPoints(small, PointMode.Points, color, 1.2.dp.toPx(), StrokeCap.Round, alpha = 0.5f * strength)
        drawPoints(bright, PointMode.Points, color, 2.dp.toPx(), StrokeCap.Round, alpha = 0.9f * strength)
    }

    companion object {
        private const val REACH = 2.1f

        /** [count] places in the sky, always the same ones, where [free] leaves room for them. */
        fun stars(count: Int, width: Float, height: Float, free: (Offset) -> Boolean): List<Offset> {
            val random = Random(7)
            return List(count) { Offset(random.nextFloat() * width, random.nextFloat() * height) }.filter(free)
        }
    }
}

/** Draws the [Moonshine] behind the list, and also behind the bar above it. */
@Composable
private fun Modifier.moonshine(dial: Dial, grown: () -> Float, list: LazyListState, diameter: Dp): Modifier {
    if (Nour.calm) return this
    val color = lerp(Nour.colors.text, Nour.colors.fog, 0.4f)
    val density = LocalDensity.current
    val atStart = isWide() == (LocalLayoutDirection.current == LayoutDirection.Ltr)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val moonshine = remember(size, color, density, diameter, atStart) {
        with(density) {
            val x = MoonSide.toPx() + diameter.toPx() / 2
            val middle = Offset(if (atStart) x else size.width - x, MoonTop.toPx() + diameter.toPx() / 2)
            val radius = diameter.toPx() / 2
            // Around the moon, but not where the name of the page stands.
            val side = if (middle.x > size.width / 2) 1 else -1
            Moonshine(Moonshine.stars(90, size.width.toFloat(), 2.35f * radius) { (it - middle).getDistance() > radius * 1.06f && (it.x - middle.x) * side > -radius * 1.05f }, middle, radius, color)
        }
    }
    val moonrise = LocalMoonrise.current
    val draw: DrawScope.(Float, Boolean) -> Unit = remember(moonshine, moonrise, dial, grown, list) {
        { strength, stars ->
            val up = strength * list.up(this)
            if (up > 0f) {
                val light = Dial.light(dial.at) * grown()
                with(moonshine) {
                    if (moonrise == null) glow(up * (0.25f + 0.75f * light)) else with(moonrise) { along(moonshine.middle) { glow(it * up * (0.25f + 0.75f * light)) } }
                    if (stars) stars(up * grown() * (1 - 1.15f * light))
                }
            }
        }
    }
    val shine = LocalShine.current
    DisposableEffect(shine, draw) {
        shine.draw = { draw(it, false) }
        onDispose { shine.draw = null }
    }
    return onSizeChanged { size = it }.drawBehind { draw(1f, true) }
}

/** The moon. If it [turns], the edge of its light can be pulled over it. */
@Composable
private fun TurningMoon(dial: Dial, turns: Boolean, grown: () -> Float, words: Words, modifier: Modifier) {
    val picture = rememberMoon()
    val moonrise = LocalMoonrise.current
    val isThere = picture != null
    if (moonrise?.isUp == true) LaunchedEffect(isThere) { if (isThere) moonrise.rise() }
    val color = Nour.colors.shadow
    val rim = Nour.colors.accent
    val haptics = LocalHapticFeedback.current
    var width by remember { mutableIntStateOf(1) }
    val percent by remember(dial) { derivedStateOf { (Dial.light(dial.at) * 100).roundToInt() } }
    val label = stringResource(R.string.moon_of_mix)
    val state = stringResource(R.string.moon_lit, percent(percent / 100f, words))
    // A quarter can be felt.
    if (turns) LaunchedEffect(dial) { snapshotFlow { if (dial.isTurned) (dial.at * 2).toInt() else -1 }.drop(1).collect { if (it >= 0) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
    Spacer(
        modifier.then(if (moonrise == null) Modifier else with(moonrise) { Modifier.rises() }).onSizeChanged { width = it.width.coerceAtLeast(1) }.then(
            if (!turns) Modifier.semantics { contentDescription = state } else Modifier.draggable(
                rememberDraggableState { dial.drag(it / width) }, Orientation.Horizontal, startDragImmediately = false, onDragStarted = { dial.hold() }, onDragStopped = { dial.release(it / width) },
            ).semantics {
                contentDescription = label
                stateDescription = state
                progressBarRangeInfo = ProgressBarRangeInfo(Dial.light(dial.at), 0f..1f)
                setProgress { dial.turn(it.coerceIn(0f, 1f)); true }
            },
        ).drawWithCache {
            val night = Night(color)
            val middle = Offset(size.width / 2, size.height / 2)
            val radius = size.minDimension / 2
            onDrawBehind {
                if (picture == null) return@onDrawBehind
                val at = dial.at
                // At the start the light comes over the disc, or what is not lit goes dark.
                moonlight(picture, middle, radius, night, Dial.phase(if (moonrise?.cameFull == true) 1 + (at - 1) * grown() else if (at <= 1) at * grown() else 2 - (2 - at) * grown()))
                if (moonrise != null) with(moonrise) { eclipse(middle, radius, rim) }
            }
        },
    )
}

/** Three phases to choose from, for those who do not turn the moon itself. */
@Composable
private fun Turns(dial: Dial, modifier: Modifier) {
    val near by remember(dial) { derivedStateOf { if (!dial.isTurned) -1 else if (Dial.light(dial.at) < 0.01f) 0 else if (Dial.light(dial.at) > 0.99f) 1 else 2 } }
    FlowRow(modifier, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        Choice(stringResource(R.string.turn_quiet), near == 0) { dial.turn(0f) }
        Choice(stringResource(R.string.turn_back), near == -1) { dial.turnBack() }
        Choice(stringResource(R.string.turn_lively), near == 1) { dial.turn(1f) }
    }
}

/** Why the mix is as it is. */
@Composable
private fun Why(desk: Desk, dial: Dial, tonight: Tonight, words: Words, modifier: Modifier) {
    if (!tonight.byMoon) return Column(modifier, Arrangement.spacedBy(12.dp)) {
        Text(stringResource(if (tonight.allHeard) R.string.mix_of_few else R.string.mix_by_lot), style = Nour.type.body, lines = 6)
        if (!tonight.allHeard) Hearing(desk.model)
    }
    val percent by remember(dial) { derivedStateOf { (Dial.light(dial.at) * 100).roundToInt() } }
    val mood = when (percent) {
        in 0..19 -> R.string.mix_quietest
        in 20..39 -> R.string.mix_calm
        in 40..59 -> R.string.mix_medium
        in 60..79 -> R.string.mix_lively
        else -> R.string.mix_liveliest
    }
    Column(modifier, Arrangement.spacedBy(4.dp)) {
        Text(stringResource(if (dial.isTurned) R.string.moon_turned else R.string.moon_tonight, percent(percent / 100f, words)) + " " + stringResource(mood), style = Nour.type.body, lines = 5)
        Facts(songsAndTime(tonight.songs.size, tonight.songs.sumOf { it.durationMs }))
    }
}

/** Covers of the mix on the way the moon takes: up to the middle and down again. When the mix changes, they turn over one by one. */
@Composable
private fun Arc(songs: List<Song>, entrance: Entrance, modifier: Modifier, onOpen: () -> Unit) {
    val shown = remember(songs) { songs.distinctBy { it.art ?: it.id }.let { all -> if (all.size <= ARC) all else List(ARC) { all[it * (all.size - 1) / (ARC - 1)] } } }
    val label = pluralStringResource(R.plurals.open_tonight, songs.size, songs.size)
    val line = Nour.colors.shadow
    Layout(
        { shown.forEachIndexed { i, song -> Box(Modifier.arrives(entrance, 2 + i, Arrivals.Rise)) { Turned(song.art, i, Modifier.border(1.dp, line)) } } },
        modifier.fillMaxWidth().clickable(onClickLabel = null, role = Role.Button, onClick = onOpen).semantics { contentDescription = label },
    ) { children, constraints ->
        val side = 56.dp.roundToPx()
        val rise = 14.dp.roundToPx()
        val width = constraints.maxWidth
        val places = children.map { it.measure(Constraints.fixed(side, side)) }
        layout(width, side + rise) {
            val step = if (places.size < 2) 0f else ((width - side) / (places.size - 1f)).coerceAtMost(side + 10.dp.toPx())
            places.forEachIndexed { i, one -> one.placeRelative((i * step).roundToInt(), (rise * (1 - sin(PI * (i + 0.5) / places.size))).roundToInt()) }
        }
    }
}

private const val ARC = 7

/** A cover that turns over when it becomes another one. */
@Composable
private fun Turned(art: String?, place: Int, modifier: Modifier) {
    var shown by remember { mutableStateOf(art) }
    val turn = remember { Animatable(0f) }
    LaunchedEffect(art) {
        if (!Nour.calm && art != shown) {
            delay(28L * place)
            turn.animateTo(90f, tween(110, easing = LinearEasing))
            shown = art
            turn.snapTo(-90f)
        }
        shown = art
        turn.animateTo(0f, Nour.settle(260))
    }
    Box(modifier.graphicsLayer { rotationY = turn.value; cameraDistance = 260.dp.toPx() / 72 }) { Cover(shown, Covers.Size.TINY) }
}

/** The list of the app that this is, or null if it is a group or a playlist. */
internal val Recent.tab: Tab? get() = if (group == null && playlist == null) Tab.entries.find { it.scope == scope } ?: Tab.SONGS else null

internal val Recent.isPeople get() = (scope as? Scope.In)?.kind.let { it == GroupKind.ARTIST || it == GroupKind.ALBUM_ARTIST }

internal fun Recent.name(resources: Resources): String =
    tab?.let { resources.getString(it.label) } ?: playlist?.name ?: group?.name ?: resources.getString(((scope as? Scope.In)?.kind ?: GroupKind.ALBUM).unknown)

/** What was played from last, two beside each other. */
@Composable
private fun Recents(desk: Desk, ui: LibraryUi, recents: List<Recent>, entrance: Entrance) {
    val columns = minOf(recents.size, if (LocalDensity.current.fontScale > 1.3f) 1 else if (isWide()) 3 else 2)
    val line = Nour.colors.line
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).arrives(entrance, 1, Arrivals.Rise).border(1.dp, line)) {
        recents.chunked(columns).forEachIndexed { y, row ->
            if (y > 0) Spacer(Modifier.fillMaxWidth().height(1.dp).background(line))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).arrives(entrance, 1 + y, Arrivals.Swing)) {
                for (x in 0 until columns) {
                    if (x > 0) Spacer(Modifier.width(1.dp).fillMaxHeight().background(line))
                    row.getOrNull(x)?.let { RecentTile(desk, ui, it, Modifier.weight(1f)) } ?: Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun RecentTile(desk: Desk, ui: LibraryUi, recent: Recent, modifier: Modifier) {
    val kind = (recent.scope as? Scope.In)?.kind
    val group = recent.group
    val playlist = recent.playlist
    val tab = recent.tab
    val people = recent.isPeople
    val arts = if (tab != null) emptyList() else if (group?.art != null) listOf(group.art!!) else rememberCovers(desk.model, recent.scope)
    val departure = rememberDeparture(if (group != null && kind != null) ui.next(Place.OfGroup(kind, group)) else "")
    Row(
        modifier.fillMaxHeight().clickable {
            if (group != null && kind != null) {
                if (people || kind == GroupKind.ALBUM) departure.leave(arts?.firstOrNull(), people)
                desk.send(LibraryAction.OpenGroup(kind, group))
            } else if (playlist != null) desk.send(LibraryAction.OpenPlaylist(playlist)) else if (tab != null) desk.send(LibraryAction.OpenTab(tab))
        }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val cover = with(departure) { Modifier.starts() }.size(56.dp)
        if (people) MoonDisc(arts?.firstOrNull(), Covers.Size.TINY, cover.padding(5.dp))
        else if (arts?.isEmpty() == true) Box(Modifier.size(56.dp).background(Nour.colors.raised), Alignment.Center) { Icon(tab?.icon ?: playlist?.kind?.icon ?: kind?.icon ?: Icons.Playlist, Nour.colors.muted) }
        else Box(cover) { if (arts != null) Cover(arts[0], Covers.Size.TINY) }
        Text(recent.name(LocalResources.current), Modifier.weight(1f).padding(start = 10.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), Nour.type.small.copy(fontWeight = FontWeight(500)), lines = 2)
    }
}

/** A list of the app on a [Posters] shelf. */
private class Poster(val key: String, val scope: Scope, val title: @Composable () -> String, val detail: @Composable () -> String, val onClick: () -> Unit)

/** Lists that the app put together, with the covers they are made of. */
@Composable
private fun Posters(desk: Desk, posters: List<Poster>, entrance: Entrance) {
    val row = rememberLazyListState()
    LazyRow(Modifier.fillMaxWidth(), row, PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(posters.size, { posters[it].key }) { index ->
            val poster = posters[index]
            val arts = rememberCovers(desk.model, poster.scope)
            Column(Modifier.width(168.dp).arrives(entrance, 3 + index, Arrivals.Turn).clickable(onClick = poster.onClick)) {
                Box(Modifier.fillMaxWidth().height(94.dp).leans(row, index)) { Sleeves(arts.orEmpty(), Entrance.Done, Modifier.fillMaxHeight(), Covers.Size.SMALL) }
                Text(poster.title(), Modifier.padding(top = 8.dp), Nour.type.small.copy(fontWeight = FontWeight(500)))
                Text(poster.detail(), Modifier.padding(bottom = 4.dp), Nour.type.small, Nour.colors.muted, if (LocalDensity.current.fontScale > 1.3f) 4 else 2)
            }
        }
    }
}

/** The days of this week as moons. All of it leads to the page about listening. */
@Composable
private fun Week(period: Period, overview: Overview, today: LocalDate, words: Words, entrance: Entrance, onClick: () -> Unit) {
    val times = remember(overview, period) { overview.times(period) }
    val most = times.max().coerceAtLeast(1)
    val spoken = words.duration(overview.totals.heardMs, true)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(bottom = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().arrives(entrance, 5, Arrivals.Rise).padding(start = 20.dp, end = 23.dp, top = 24.dp).heightIn(min = 48.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.this_week), Modifier.weight(1f).semantics { heading() }, Nour.type.large)
            Text(words.duration(overview.totals.heardMs), Modifier.semantics { contentDescription = spoken }, Nour.type.mono)
            Icon(Icons.Forward, Nour.colors.text, 18.dp)
        }
        // Time runs from left to right in every language.
        Directed(LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).clearAndSetSemantics { }) {
                times.forEachIndexed { i, ms ->
                    val day = period.day(i)
                    Column(Modifier.weight(1f).arrives(entrance, 6 + i, Arrivals.Wax).padding(vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                        MoonDisc(null, Covers.Size.SMALL, Modifier.size(30.dp).graphicsLayer { alpha = if (day > today) 0.35f else 1f }, Dial.phase(ms.toFloat() / most))
                        Text(day.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, words.locale), style = Tiny, color = if (day == today) Nour.colors.accent else Nour.colors.muted)
                    }
                }
            }
        }
    }
}

/** Whose review people look at on this day: at the end of a year that one, and in January still the last one. */
internal fun inReview(today: LocalDate): Int? = when (today.monthValue) { 12 -> today.year; 1 -> today.year - 1; else -> null }

/** The way to the review of the [year], in the weeks in which it matters. */
@Composable
private fun Review(year: Int, overview: Overview, today: LocalDate, words: Words, modifier: Modifier, onClick: () -> Unit) {
    val period = Period.of(year)
    Row(
        modifier.fillMaxWidth().padding(top = 20.dp).clickable(onClick = onClick).lineAbove().lineBelow().padding(horizontal = 20.dp, vertical = 14.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            BasicText(orbitName(words.year(period.first)), style = Nour.type.large.copy(color = Nour.colors.text))
            Text(stringResource(if (period.isOver(today)) R.string.orbit_heard else R.string.orbit_heard_so_far, words.duration(overview.totals.heardMs)), style = Nour.type.small, color = Nour.colors.muted, lines = 2)
        }
        Halo(remember(overview, year) { overview.times(period) }, Modifier.size(84.dp))
    }
}

@Composable
internal fun Mix.title(): String = when (kind) {
    MixKind.TONIGHT, MixKind.LOT -> stringResource(R.string.mix_tonight)
    MixKind.ON_REPEAT -> stringResource(R.string.mix_on_repeat)
    MixKind.REDISCOVER -> stringResource(R.string.mix_rediscover)
    MixKind.YEAR_AGO -> stringResource(R.string.mix_year_ago)
    MixKind.GENRE -> stringResource(R.string.mix_genre, name.orEmpty())
    MixKind.FAVORITES -> stringResource(R.string.mix_favorites)
    MixKind.UNHEARD -> stringResource(R.string.mix_unheard)
    MixKind.SIMILAR -> stringResource(R.string.mix_similar, name.orEmpty())
}

/** What the songs of a mix have in common. */
@Composable
internal fun Mix.detail(): String = stringResource(
    when (kind) {
        MixKind.TONIGHT -> R.string.mix_tonight_help
        MixKind.LOT -> R.string.mix_lot_help
        MixKind.ON_REPEAT -> R.string.mix_on_repeat_help
        MixKind.REDISCOVER -> R.string.mix_rediscover_help
        MixKind.YEAR_AGO -> R.string.mix_year_ago_help
        MixKind.GENRE -> R.string.mix_genre_help
        MixKind.FAVORITES -> R.string.mix_favorites_help
        MixKind.UNHEARD -> R.string.mix_unheard_help
        MixKind.SIMILAR -> R.string.mix_similar_help
    },
)
