// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrival
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import io.github.abdelrahmanmahmoud237.nourman.theme.PlayPause
import io.github.abdelrahmanmahmoud237.nourman.theme.SignButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.Wordmark
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.dissolve

internal val BarHeight = 60.dp

/** The look of a page of the library, in the light of its cover. */
@Composable
internal fun PageTheme(ui: LibraryUi, content: @Composable () -> Unit) {
    val appearance = LocalAppearance.current
    val pages = ui.pages
    val own = if (appearance == null || pages.isEmpty()) null else rememberTheme(appearance, pages).value
    val tone = rememberTone(ui.opened?.art)
    val look = own?.look ?: Nour.look
    NourTheme(remember(look, tone) { look.under(tone) }, own?.type ?: Nour.type, if (own == null) Nour.picture else own.picture, content)
}

/** How far the first thing in a list has left the screen, from 0 to 1. Read it while drawing. */
internal fun LazyListState.gone(): Float =
    if (firstVisibleItemIndex > 0) 1f else layoutInfo.visibleItemsInfo.firstOrNull()?.let { (firstVisibleItemScrollOffset / (it.size * 0.8f).coerceAtLeast(1f)).coerceAtMost(1f) } ?: 0f

internal fun LazyGridState.gone(): Float =
    if (firstVisibleItemIndex > 0) 1f else layoutInfo.visibleItemsInfo.firstOrNull()?.let { (firstVisibleItemScrollOffset / (it.size.height * 0.8f).coerceAtLeast(1f)).coerceAtMost(1f) } ?: 0f

/**
 * The bar at the top of a page. While the large title of the page leaves the screen, [gone] goes from 0 to 1, and the title comes
 * up in the bar. Pages without a way [onBack] show the name of the app before.
 */
@Composable
internal fun TopBar(title: String, gone: () -> Float, onBack: (() -> Unit)?, solid: Boolean = false, actions: @Composable RowScope.() -> Unit) {
    val shine = LocalShine.current
    val sides = WindowInsets.safeDrawing
    fun change() = ((gone() - 0.65f) / 0.35f).coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().drawBehind {
        val draw = shine.draw ?: return@drawBehind
        fun light(left: Float, right: Float, bottom: Float) { if (right > left) clipRect(left, 0f, right, bottom) { translate(top = size.height) { draw(shine.strength()) } } }
        light(0f, size.width, size.height)
        // Beside the page it also falls on the strip of the camera, all the way down.
        light(-sides.getLeft(this, layoutDirection).toFloat(), 0f, 100 * size.height)
        light(size.width, size.width + sides.getRight(this, layoutDirection), 100 * size.height)
    }.barGround(solid, ::change).statusBarsPadding().height(BarHeight).padding(horizontal = 4.dp)) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(Icons.Back, stringResource(R.string.back), onClick = onBack)
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds(), Alignment.CenterStart) {
                if (onBack == null) Wordmark(
                    stringResource(R.string.brand_gray), stringResource(R.string.brand_white),
                    Modifier.padding(start = 16.dp).graphicsLayer { translationY = -size.height * 1.6f * change(); alpha = 1 - change() },
                )
                // The title in the list is the heading. This one is only there once the other can no longer be found.
                val there by remember(gone) { derivedStateOf { change() > 0.5f } }
                Text(
                    title, Modifier.padding(start = if (onBack == null) 16.dp else 4.dp, end = 8.dp).graphicsLayer { translationY = size.height * 1.6f * (1 - change()); alpha = change() }
                        .then(if (there) Modifier.semantics { heading() } else Modifier.clearAndSetSemantics {}), Nour.type.large,
                )
            }
            actions()
        }
    }
}

/** The ground of a bar and the line below it. They go on beside the page, up to the edge of a turned screen. */
@Composable
internal fun Modifier.barGround(solid: Boolean = true, there: () -> Float = { 1f }): Modifier {
    val colors = Nour.colors
    val sides = WindowInsets.safeDrawing
    return drawBehind {
        val alpha = there()
        if (alpha <= 0f) return@drawBehind
        val left = -sides.getLeft(this, layoutDirection).toFloat()
        val width = size.width - left + sides.getRight(this, layoutDirection)
        val line = 1.dp.toPx()
        if (solid) drawRect(colors.raised, Offset(left, 0f), Size(width, size.height), alpha)
        drawRect(colors.line, Offset(left, size.height - line), Size(width, line), alpha)
    }
}

/**
 * Light from a page that also falls behind the bar above it. The page sets [draw]. It gets the [strength], which says how much of
 * the page is there, and draws as on the page itself.
 */
@Stable
internal class Shine(val strength: () -> Float = { 1f }) {
    var draw by mutableStateOf<(DrawScope.(strength: Float) -> Unit)?>(null)
}

internal val LocalShine = staticCompositionLocalOf { Shine() }

/** Everything [content] adds to the list comes in with [entrance], one after the other. */
internal fun LazyListScope.arriving(entrance: Entrance, how: Arrival = Arrivals.Swing, content: LazyListScope.() -> Unit) {
    val list = this
    var place = 0
    object : LazyListScope by list {
        override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
            val at = place++
            list.item(key, contentType) { Column(Modifier.arrives(entrance, at, how)) { this@item.content() } }
        }

        override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) {
            val from = place
            place += count
            list.items(count, key, contentType) { i -> Column(Modifier.arrives(entrance, from + i, how)) { this@items.itemContent(i) } }
        }
    }.content()
}

/** Whether a sheet has come so far that what is on it may come in. */
@Composable
internal fun SheetState.hasCome(): Boolean {
    val come by remember(this) { derivedStateOf { fraction > 0.3f } }
    return come
}

/** A bar with two faces, which rolls over to show the other one. */
@Composable
internal fun Prism(turned: Boolean, front: @Composable () -> Unit, back: @Composable () -> Unit) {
    val turn by animateFloatAsState(if (turned) 1f else 0f, Nour.settle(360), label = "prism")
    val showsFront by remember { derivedStateOf { turn < 1f } }
    val showsBack by remember { derivedStateOf { turn > 0f } }
    @Composable
    fun Face(angle: () -> Float, content: @Composable () -> Unit) = Box(Modifier.graphicsLayer {
        val at = angle()
        if (at == 0f) return@graphicsLayer
        cameraDistance = 480.dp.toPx() / 72
        transformOrigin = TransformOrigin(0.5f, if (at > 0) 1f else 0f)
        rotationX = 90 * at
        translationY = -size.height * at
        alpha = 1 - at * at
    }) { content() }
    Box {
        if (showsFront) Face({ turn }, front)
        if (showsBack) Face({ turn - 1 }, back)
    }
}

/** Something about a list, such as its year or length, side by side with other facts. */
@Composable
internal fun Facts(facts: List<String>, modifier: Modifier = Modifier) = FlowRow(modifier, Arrangement.spacedBy(16.dp), Arrangement.spacedBy(2.dp)) {
    for (fact in facts) Text(fact, style = Nour.type.mono, color = Nour.colors.muted)
}

/** Filter and sort on one side, shuffle and play on the other. With more [tools] than usual they stand closer, so that all fit on a small phone. */
@Composable
internal fun PlayRow(onPlay: (shuffle: Boolean) -> Unit, modifier: Modifier = Modifier, crowded: Boolean = false, tools: @Composable RowScope.() -> Unit) = Row(
    modifier.fillMaxWidth().padding(start = 8.dp, end = if (crowded) 16.dp else 20.dp), verticalAlignment = Alignment.CenterVertically,
) {
    tools()
    Spacer(Modifier.weight(1f))
    IconButton(Icons.Shuffle, stringResource(R.string.shuffle), if (crowded) Modifier else Modifier.padding(end = 8.dp), size = if (crowded) 48.dp else 56.dp) { onPlay(true) }
    SignButton(stringResource(R.string.play), size = 56.dp, frame = Nour.colors.accent, onClick = { onPlay(false) }) { PlayPause(false, Nour.colors.accent, 26.dp) }
}

/** The name of a list in large letters, coming up from behind the line below it. Its number of entries stands beside it like an exponent. */
@Composable
internal fun ListName(name: String, count: Int?, entrance: Entrance, modifier: Modifier = Modifier) = Row(modifier.clipToBounds(), Arrangement.spacedBy(8.dp)) {
    val display = Nour.type.display
    BasicText(
        name, Modifier.weight(1f, false).arrives(entrance, 0, Arrivals.Moonrise).semantics { heading() }, display.copy(Nour.colors.text), maxLines = 1,
        overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(16.sp, display.fontSize, 1.sp),
    )
    if (count != null) Text("$count", Modifier.padding(top = 5.dp).arrives(entrance, 3, Arrivals.Rise), Nour.type.mono, Nour.colors.muted)
}

/** How high the pictures at the top of pages are, including the part under the clock. */
@Composable
private fun stageHeight(part: Float): Dp {
    val screen = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { minOf(screen.width * part, screen.height * 0.46f).toDp() } + WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
}

/** On a turned phone the picture lies beside the text. */
@Composable
internal fun isWide() = LocalWindowInfo.current.containerSize.let { it.width > it.height }

/**
 * Shades the picture at the top of a page. While the picture is on its way to the page, it takes the shade along. The [foot] is for a
 * title that stands on it. A [bare] picture has no shade.
 */
@Composable
private fun Modifier.veiled(foot: Boolean = true, bare: Boolean = false): Modifier {
    val surface = Nour.colors.surface
    val flights = LocalFlights.current
    val page = LocalPage.current
    val high = with(LocalDensity.current) { (if (foot) 132.dp else 96.dp).toPx() }
    fun veil(place: Rect) = if (bare) null else Veil(place, surface, high, foot)
    return onPlaced { place ->
        val whole = page.coordinates?.takeIf { it.isAttached } ?: return@onPlaced
        flights.shade(page.name, veil(Rect(whole.localPositionOf(place), place.size.toSize())))
    }.drawWithCache {
        val veil = veil(Rect(Offset.Zero, size))
        onDrawWithContent {
            drawContent()
            if (veil != null && !flights.isAway(page.name)) with(veil) { draw(0f) }
        }
    }
}

/**
 * The top of an opened page: [picture] over the whole width, and the name rising over its lower edge as over a horizon. It moves
 * slower than the list below it. [rest] stands under the edge. On a turned phone both stand beside the picture, which needs no shade
 * at all there if it leaves the corners free ([bare]).
 */
@Composable
internal fun PageHead(
    name: String, list: LazyListState, entrance: Entrance, part: Float, picture: @Composable BoxScope.() -> Unit, bare: Boolean = false, rest: @Composable ColumnScope.() -> Unit,
) {
    val height = stageHeight(part)
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BarHeight
    val drift = Modifier.graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset * 0.38f else 0f }
    /** [top] is where the name begins on the screen while nothing is scrolled. It dissolves before it gets under the button in the bar. */
    @Composable
    fun Name(modifier: Modifier, top: Density.(high: Float) -> Float) {
        val display = Nour.type.display
        Text(name, modifier.drawWithContent {
            val under = bar.toPx() - top(size.height) + if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset else 0
            if (under <= 0) drawContent() else dissolve(0f, size.height, under - 20.dp.toPx(), under)
        }.arrives(entrance, 1, Arrivals.Moonrise).semantics { heading() }, display.copy(
            fontSize = display.fontSize * if (name.length > 34) 0.62f else if (name.length > 18) 0.76f else 1f,
            lineHeight = display.lineHeight * if (name.length > 34) 0.66f else if (name.length > 18) 0.8f else 1f,
        ), lines = 3)
    }
    if (isWide()) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Box(Modifier.size(height).clipToBounds().veiled(foot = false, bare)) { Box(Modifier.fillMaxSize().then(drift), content = picture) }
        Column(Modifier.weight(1f).statusBarsPadding().padding(top = BarHeight), Arrangement.spacedBy(8.dp)) {
            Box(Modifier.padding(horizontal = 20.dp).clipToBounds()) { Name(Modifier) { bar.toPx() } }
            rest()
        }
    } else Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(height).clipToBounds().lineUnder()) {
            Box(Modifier.fillMaxSize().then(drift).veiled(), content = picture)
            Name(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 6.dp)) { high -> (height - 6.dp).toPx() - high }
        }
        rest()
    }
}

@Composable
private fun Modifier.lineUnder(): Modifier {
    val line = Nour.colors.line
    return drawWithCache { onDrawWithContent { drawContent(); drawRect(line, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) } }
}

/** The top of an album. */
@Composable
internal fun AlbumHead(desk: Desk, group: Group, list: LazyListState, entrance: Entrance, buttons: @Composable () -> Unit) {
    val facts by remember(group.key) { desk.model.albumFacts(group.key) }.collectAsStateWithLifecycle(null)
    PageHead(group.name ?: stringResource(R.string.unknown_album), list, entrance, 0.86f, { Cover(group.art, Covers.Size.FULL, Modifier.lands()) }) {
        val artist = facts?.artist
        Text(
            group.detail ?: stringResource(R.string.various_artists),
            (if (artist == null) Modifier else Modifier.clickable { desk.send(LibraryAction.OpenArtist(artist)) }).heightIn(min = 48.dp).wrapContentHeight()
                .padding(horizontal = 20.dp).arrives(entrance, 2, Arrivals.Rise), Nour.type.large,
        )
        Facts(listOfNotNull(facts?.year?.toString()) + songsAndTime(group.songs, group.durationMs), Modifier.padding(horizontal = 20.dp).arrives(entrance, 3, Arrivals.Rise))
        buttons()
    }
}

@Composable
internal fun songsAndTime(songs: Int, durationMs: Long) = listOf(pluralStringResource(R.plurals.songs, songs, songs), time(durationMs))

/** The top of an artist's page: a large moon, lit as far as the artist's songs have been heard. */
@Composable
internal fun ArtistHead(desk: Desk, ui: LibraryUi, group: Group, list: LazyListState, entrance: Entrance, buttons: @Composable () -> Unit) {
    val scope = Scope.In(ui.kind ?: GroupKind.ARTIST, group.key)
    val arts = rememberCovers(desk.model, scope)
    val heard by remember(scope) { desk.model.heard(scope) }.collectAsStateWithLifecycle(null)
    PageHead(group.name ?: stringResource(R.string.unknown_artist), list, entrance, 0.8f, {
        val share = (heard ?: 0).toFloat() / group.songs.coerceAtLeast(1)
        val phase by animateFloatAsState(0.2f + 0.3f * share.coerceIn(0f, 1f), Nour.settle(900), label = "phase")
        // It reaches over the edge of the screen. On a turned phone there is none beside it, so it stays whole.
        val wide = isWide()
        MoonDisc(
            group.art ?: arts?.firstOrNull(), Covers.Size.FULL,
            Modifier.align(Alignment.CenterEnd).offset(x = if (wide) 0.dp else 28.dp).fillMaxHeight(if (wide) 0.78f else 0.92f).square().lands(), phase,
        )
    }, bare = true) {
        Facts(songsAndTime(group.songs, group.durationMs) + listOfNotNull(heard?.let { stringResource(R.string.heard_of, it) }), Modifier.padding(horizontal = 20.dp).arrives(entrance, 2, Arrivals.Rise))
        buttons()
    }
}

/** The albums of an artist, above the songs. */
@Composable
internal fun ArtistAlbums(desk: Desk, ui: LibraryUi, group: Group, entrance: Entrance) {
    val scope = Scope.In(ui.kind ?: GroupKind.ARTIST, group.key)
    val albums by remember(scope) { desk.model.albums(scope) }.collectAsStateWithLifecycle(emptyList())
    val named = albums.filter { it.key.isNotEmpty() }
    if (named.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.tab_albums), Modifier.padding(start = 20.dp, top = 8.dp).semantics { heading() }, Nour.type.large)
        Shelf(named.map { album ->
            exhibit(ui, album, album.name.orEmpty(), pluralStringResource(R.plurals.songs, album.songs, album.songs)) { desk.send(LibraryAction.OpenGroup(GroupKind.ALBUM, it)) }
        }, entrance, 4)
        Text(stringResource(R.string.tab_songs), Modifier.padding(start = 20.dp, top = 16.dp).semantics { heading() }, Nour.type.large)
    }
}

/** As wide as it is high. */
private fun Modifier.square() = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints.fixed(constraints.maxHeight, constraints.maxHeight))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** The top of everything that is made of many albums: playlists, genres, years, folders and vibes. */
@Composable
internal fun SleevesHead(
    desk: Desk, name: String, scope: Scope, facts: List<String>, list: LazyListState, entrance: Entrance, art: String? = null, buttons: @Composable () -> Unit,
) {
    val arts = rememberCovers(desk.model, scope)
    val shown = listOfNotNull(art) + arts.orEmpty()
    PageHead(name, list, entrance, if (arts != null && shown.isEmpty()) 0.34f else 0.62f, {
        if (shown.isNotEmpty()) Sleeves(shown.distinct().take(4), entrance, Modifier.fillMaxHeight()) else if (arts != null && isWide()) Cover(null, Covers.Size.SMALL)
    }) {
        if (facts.isNotEmpty()) Facts(facts, Modifier.padding(horizontal = 20.dp).arrives(entrance, 2, Arrivals.Rise))
        buttons()
    }
}
