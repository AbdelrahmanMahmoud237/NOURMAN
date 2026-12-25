// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Moon
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Palette
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives

/** Pictures of different albums in [scope]. Null until they are known. */
@Composable
internal fun rememberCovers(model: LibraryViewModel, scope: Scope): List<String>? {
    val covers by remember(scope) { model.covers(scope) }.collectAsStateWithLifecycle(model.knownCovers(scope))
    return covers
}

/** The color of the light [art] gives, or null while it is not known and for gray covers. */
@Composable
internal fun rememberTone(art: String?): Int? {
    val covers = LocalCovers.current
    val tone by produceState(art?.let(covers::knownTone), art) { value = art?.let { covers.tone(it) } }
    return tone
}

/** Draws the moon that stands for a day. */
internal fun dayMoon(size: Size, phase: Float, colors: Palette): DrawScope.() -> Unit {
    val r = size.minDimension / 2
    val middle = Offset(size.width / 2, size.height / 2)
    // A ball in the light, not a flat disc.
    val light = Brush.radialGradient(listOf(lerp(colors.raised, colors.text, 0.86f), lerp(colors.raised, colors.text, 0.4f)), middle + Offset(0.3f * r, -0.34f * r), 1.6f * r)
    val path = Path().also { Moon.outline(it, middle, r, phase) }
    return {
        drawCircle(colors.raised, r)
        drawPath(path, light)
        drawCircle(colors.line, r - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
    }
}

/**
 * A picture as a moon. [phase] says how much of it is lit, as [Moon.phase] does; without one all of it is. The edge between light
 * and shadow is soft, and the lit rim is thin and bright.
 */
@Composable
internal fun MoonDisc(art: String?, size: Covers.Size, modifier: Modifier = Modifier, phase: Float? = null) {
    val colors = Nour.colors
    // Without a picture it is a moon like those that stand for days.
    if (art == null && phase != null) return Spacer(modifier.drawWithCache { onDrawBehind(dayMoon(this.size, phase, colors)) })
    Box(modifier.drawWithCache {
        val middle = Offset(this.size.width / 2, this.size.height / 2)
        val r = this.size.minDimension / 2
        val disc = Path().apply { addOval(Rect(middle, r)) }
        // Several shadows, each a little smaller than the one before, make one soft edge.
        val shadows = if (phase == null) emptyList() else List(SOFT) { i ->
            val lit = Path().also { Moon.outline(it, middle, r + 1, (phase - 0.035f + 0.07f * i / (SOFT - 1)).coerceIn(0.02f, 0.5f)) }
            Path().apply { op(disc, lit, PathOperation.Difference) }
        }
        onDrawWithContent {
            drawContent()
            for (shadow in shadows) drawPath(shadow, colors.shadow, 0.24f)
            if (phase != null) drawArc(
                Color.White, -78f, 156f, false, middle - Offset(r - 0.6.dp.toPx(), r - 0.6.dp.toPx()), Size(2 * r - 1.2.dp.toPx(), 2 * r - 1.2.dp.toPx()),
                0.42f, Stroke(1.2.dp.toPx()),
            )
        }
    }.clip(CircleShape)) { Cover(art, size) }
}

private const val SOFT = 7

/** How wide each sleeve is, as parts of the whole. They get narrower like a moon that wanes. */
private val Widths = listOf(0.56f, 0.23f, 0.13f, 0.08f)

/**
 * The covers of a playlist over the whole width: the first is seen whole, of the others ever less. At the start they come out from
 * behind the first one.
 */
@Composable
internal fun Sleeves(arts: List<String>, entrance: Entrance, modifier: Modifier = Modifier, first: Covers.Size = Covers.Size.FULL) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
    for (i in Widths.indices) {
        val art = arts.getOrNull(i)
        if (art == null && (i > 0 || arts.isNotEmpty())) { Spacer(Modifier.weight(Widths[i])); continue }
        Box(Modifier.zIndex(-i.toFloat()).weight(Widths[i]).fillMaxHeight().comesOut(entrance, i)) { Cover(art, if (i == 0) first else Covers.Size.SMALL) }
    }
}

/** Slides out from behind what lies before it. */
@Composable
private fun Modifier.comesOut(entrance: Entrance, place: Int): Modifier = if (place == 0 || entrance.over) this else layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        // Placed relative to where the line begins, so it works in both directions.
        placeable.placeRelative(-((1 - entrance.progress(3 * place)) * (placeable.width + 24.dp.toPx())).toInt(), 0)
    }
}

/** The same for the row of a list: one whole cover and the edges of up to three more. */
@Composable
internal fun SmallSleeves(arts: List<String>?, size: Dp, empty: @Composable () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
    if (arts != null && arts.isEmpty()) Box(Modifier.size(size).background(Nour.colors.raised), Alignment.Center) { empty() }
    else Box(Modifier.size(size)) { if (arts != null) Cover(arts[0], Covers.Size.SMALL) }
    for ((i, width) in listOf(9.dp, 5.dp, 3.dp).withIndex()) Box(Modifier.width(width).height(size)) { arts?.getOrNull(i + 1)?.let { Cover(it, Covers.Size.SMALL) } }
}

/** A cover that opens a page and flies there. */
@Stable
internal class Departure(private val flights: Flights, private val covers: Covers, private val to: String) {
    private var place: LayoutCoordinates? = null
    @Composable
    fun Modifier.starts(): Modifier = departs(to) { place = it }
    fun leave(art: String?, round: Boolean = false) = flights.depart(to, art, art?.let { covers.cached(it, Covers.Size.SMALL) }, place, round)
}

@Composable
internal fun rememberDeparture(to: String): Departure {
    val flights = LocalFlights.current
    val covers = LocalCovers.current
    return remember(flights, covers, to) { Departure(flights, covers, to) }
}

/** Turns the thing at [index] of a row towards the middle of the screen, the more the farther it is away, like records in a box. */
@Composable
internal fun Modifier.leans(row: LazyListState, index: Int): Modifier {
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    return graphicsLayer {
        val info = row.layoutInfo
        val item = info.visibleItemsInfo.find { it.index == index } ?: return@graphicsLayer
        val half = (info.viewportEndOffset - info.viewportStartOffset) / 2f
        val away = ((item.offset + item.size / 2f - half - info.viewportStartOffset) / half).coerceIn(-1.3f, 1.3f)
        cameraDistance = 560.dp.toPx() / 72
        rotationY = -17f * away * side
        scaleX = 1 - 0.05f * away * away
        scaleY = scaleX
    }
}

/** Something with a square picture and up to two lines of text on a [Shelf]. */
internal class Exhibit(val key: String, val art: String?, val title: String, val detail: String, val round: Boolean = false, val to: String? = null, val phase: Float? = null, val onClick: () -> Unit)

/** Things side by side that can be leafed through. */
@Composable
internal fun Shelf(things: List<Exhibit>, entrance: Entrance, place: Int, width: Dp = 128.dp) {
    val row = rememberLazyListState()
    LazyRow(Modifier.fillMaxWidth(), row, PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(things.size, { things[it].key }) { index ->
            val thing = things[index]
            val departure = thing.to?.let { rememberDeparture(it) }
            Column(Modifier.width(width).arrives(entrance, place + index, Arrivals.Turn).clickable { departure?.leave(thing.art, thing.round); thing.onClick() }) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).leans(row, index).then(departure?.run { Modifier.starts() } ?: Modifier)) {
                    if (thing.round) MoonDisc(thing.art, Covers.Size.SMALL, Modifier.fillMaxSize(), thing.phase) else Cover(thing.art, Covers.Size.SMALL)
                }
                Text(thing.title, Modifier.padding(top = 8.dp), Nour.type.small)
                Text(thing.detail, Modifier.padding(bottom = 4.dp), Nour.type.small, Nour.colors.muted)
            }
        }
    }
}

/** An album to be put on a shelf of the page [ui]. */
internal fun exhibit(ui: LibraryUi, album: Group, name: String, detail: String, open: (Group) -> Unit) =
    Exhibit(album.key, album.art, name, detail, to = ui.next(Place.OfGroup(GroupKind.ALBUM, album))) { open(album) }
