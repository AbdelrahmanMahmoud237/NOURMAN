// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.itemKey
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Playlist
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.flowOf

/** How many covers may stand in a row. */
internal val Columns = 2..5

/** A line that opens something. [picture] is at its start, what [end] draws at its end. */
@Composable
internal fun EntryRow(
    title: String, detail: String?, modifier: Modifier = Modifier, picture: @Composable () -> Unit = {}, onLongClick: RowAction? = null,
    end: @Composable RowScope.() -> Unit = {}, onClick: () -> Unit,
) = Row(
    modifier.fillMaxWidth().combinedClickable(onLongClickLabel = onLongClick?.label, onLongClick = onLongClick?.run, onClick = onClick)
        .lineBelow().heightIn(min = Nour.row + 4.dp).padding(horizontal = 20.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    picture()
    Column(Modifier.weight(1f)) {
        Text(title)
        if (detail != null) Text(detail, style = Nour.type.small, color = Nour.colors.muted)
    }
    end()
}

/** Artists, genres, folders, years and vibes. */
@Composable
internal fun Groups(desk: Desk, ui: LibraryUi, kind: GroupKind, visible: Boolean, list: LazyListState) {
    val start = remember { list.firstVisibleItemIndex }
    val groups = rememberRows(desk.model, ui.list to kind) { desk.model.groups(ui.list, kind, start) }
    if (visible) ReportDrawnWhen { groups.isLoaded }
    val entrance = rememberEntrance(visible && groups.isLoaded && hasCome())
    if (start > 0 && !groups.isLoaded) return
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = WindowInsets.ime.asPaddingValues()) {
        item(contentType = "head") {
            Column {
                GroupsHead(desk, ui, groups.itemCount.takeIf { groups.isLoaded }, entrance)
                if (kind == GroupKind.VIBE) VibeTools(desk.model)
            }
        }
        if (groups.isEmpty()) item { Empty(desk.model, ui) }
        items(groups.itemCount, groups.itemKey { it.key }, { "group" }) { index ->
            val group = groups[index] ?: return@items Spacer(Modifier.fillMaxWidth().height(Nour.row + 4.dp).lineBelow())
            GroupRow(desk, ui, kind, group, entrance, 3 + index)
        }
    }
}

/** Artists are moons, everything else that holds many albums shows some of their covers. */
@Composable
private fun GroupRow(desk: Desk, ui: LibraryUi, kind: GroupKind, group: Group, entrance: Entrance, place: Int) {
    val people = kind == GroupKind.ARTIST || kind == GroupKind.ALBUM_ARTIST
    val departure = rememberDeparture(ui.next(Place.OfGroup(kind, group)))
    val arts = if (group.art != null) listOf(group.art!!) else rememberCovers(desk.model, Scope.In(kind, group.key))
    EntryRow(
        group.name ?: stringResource(kind.unknown), pluralStringResource(R.plurals.songs, group.songs, group.songs),
        Modifier.arrives(entrance, place, if (people) Arrivals.Rise else Arrivals.Side),
        {
            if (people) MoonDisc(arts?.firstOrNull(), Covers.Size.TINY, with(departure) { Modifier.starts() }.size(Nour.row - 10.dp).arrives(entrance, place + 1, Arrivals.Wax))
            else SmallSleeves(arts, Nour.row - 14.dp) { Icon(kind.icon, Nour.colors.muted) }
        },
        end = {
            Text(time(group.durationMs), style = Nour.type.mono, color = Nour.colors.muted)
            if (kind == GroupKind.VIBE && group.key.isNotEmpty()) EditVibe(desk.model, group.key)
        },
    ) {
        if (people) departure.leave(arts?.firstOrNull(), true)
        desk.send(LibraryAction.OpenGroup(kind, group))
    }
}

internal val GroupKind.icon get() = when (this) {
    GroupKind.FOLDER -> Icons.Folder; GroupKind.VIBE -> Icons.Vibe; GroupKind.YEAR -> Icons.Clock; GroupKind.ARTIST, GroupKind.ALBUM_ARTIST -> Icons.Artist
    GroupKind.ALBUM -> Icons.Album; GroupKind.GENRE -> Icons.Song
}

@Composable
private fun GroupsHead(desk: Desk, ui: LibraryUi, count: Int?, entrance: Entrance) = ListHead(desk, ui, stringResource(ui.shown!!.label), count, entrance) {
    if (count == null || count > 0 || ui.filtering) Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterButton(ui, desk::send)
        SortButton(desk::send)
        if (ui.filtering && count != null) Text("$count", Modifier.padding(horizontal = 8.dp), Nour.type.mono, Nour.colors.muted)
    }
}

/** Covers beside each other without gaps, in as many columns as the user wants. */
@Composable
internal fun Albums(desk: Desk, ui: LibraryUi, player: PlayerState, visible: Boolean, onScroll: (() -> Float) -> Unit) {
    val model = desk.model
    val grid = rememberLazyGridState()
    LaunchedEffect(grid) { onScroll { grid.gone() } }
    Rewinds(ui, visible) { grid.animateScrollToItem(0) }
    val start = remember { grid.firstVisibleItemIndex }
    val groups = rememberRows(model, ui.list to GroupKind.ALBUM) { model.groups(ui.list, GroupKind.ALBUM, start) }
    if (visible) ReportDrawnWhen { groups.isLoaded }
    val entrance = rememberEntrance(visible && groups.isLoaded && hasCome())
    val saved by model.columns.collectAsStateWithLifecycle()
    // Kept here as well, because saving takes longer than the fingers wait.
    var columns by remember(saved) { mutableIntStateOf(saved) }
    val songId = player.current?.songId
    val playing by remember(songId) { songId?.let(model::details) ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    if (start > 0 && !groups.isLoaded) return
    // Covers are as large on a turned phone as on an upright one.
    val window = LocalWindowInfo.current.containerSize
    val across = if (window.width > window.height) (columns * window.width.toFloat() / window.height).roundToInt() else columns
    val size = if (window.width / across <= Covers.TINY_PIXELS * 6 / 5) Covers.Size.TINY else Covers.Size.SMALL
    LazyVerticalGrid(
        GridCells.Fixed(across),
        Modifier.fillMaxSize().then(
            if (LocalCustom.current.action(Gesture.GRID_PINCH) == GestureAction.NONE) Modifier
            else Modifier.pinchesColumns(columns, Columns) { columns = it; model.send(LibraryAction.SetColumns(it)) },
        ),
        grid, contentPadding = WindowInsets.ime.asPaddingValues(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "head") { GroupsHead(desk, ui, groups.itemCount.takeIf { groups.isLoaded }, entrance) }
        if (groups.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Empty(model, ui) }
        items(groups.itemCount, groups.itemKey { it.key }, contentType = { "album" }) { index ->
            val group = groups[index]
            val departure = rememberDeparture(group?.let { ui.next(Place.OfGroup(GroupKind.ALBUM, it)) }.orEmpty())
            AlbumCell(
                group, size, current = group != null && group.key == playing?.albumId?.toString(), with(departure) { Modifier.starts() },
                // The covers come in along a diagonal.
                Modifier.animateItem(null, Nour.settle(), null).arrives(entrance, 2 + index % across + 2 * (index / across), Arrivals.Turn),
            ) { if (group != null) { departure.leave(group.art); desk.send(LibraryAction.OpenGroup(GroupKind.ALBUM, group)) } }
        }
    }
}

/** Covers touch each other, separated by hairlines only. The one that plays is in eclipse. */
@Composable
private fun AlbumCell(group: Group?, fine: Covers.Size, current: Boolean, cover: Modifier, modifier: Modifier, onClick: () -> Unit) {
    val colors = Nour.colors
    Column(
        modifier.clickable(onClick = onClick).drawWithContent {
            drawContent()
            val w = 1.dp.toPx()
            drawRect(colors.line, Offset(0f, 0f), Size(size.width, w))
            drawRect(colors.line, Offset(size.width - w, 0f), Size(w, size.height))
        },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).then(cover).eclipsed(current)) { Cover(group?.art, fine) }
        Column(Modifier.padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 12.dp)) {
            Text(
                if (group == null) "" else group.name ?: stringResource(R.string.unknown_album),
                style = Nour.type.small.copy(fontWeight = FontWeight(500)), color = if (current) colors.accent else colors.text,
            )
            Text(
                if (group == null) "" else group.detail ?: stringResource(R.string.various_artists), style = Nour.type.small, color = colors.muted,
            )
        }
    }
}

/** The playlists and folders that are in no folder. */
@Composable
internal fun Playlists(desk: Desk, ui: LibraryUi, visible: Boolean, list: LazyListState) {
    val all by desk.model.playlists.collectAsStateWithLifecycle()
    if (visible) ReportDrawnWhen { all != null }
    val entrance = rememberEntrance(visible && all != null && hasCome())
    val shown = remember(all, ui.filter) { all?.filter { it.parentId == null && it.name.contains(ui.filter.text.trim(), ignoreCase = true) } }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = WindowInsets.ime.asPaddingValues()) {
        item(contentType = "head") {
            ListHead(desk, ui, stringResource(R.string.tab_playlists), shown?.size, entrance) {
                Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    TextButton(stringResource(R.string.new_here), icon = Icons.Add) { desk.send(LibraryAction.Show(Panel.NEW)) }
                    if (!shown.isNullOrEmpty() || ui.filtering) FilterButton(ui, desk::send)
                }
            }
        }
        if (shown == null) return@LazyColumn
        if (shown.isEmpty()) item { Empty(desk.model, ui) }
        items(shown.size, { shown[it].id }, { "playlist" }) { PlaylistRow(desk, ui, shown[it], entrance, 3 + it) }
    }
}

@Composable
internal fun PlaylistRow(desk: Desk, ui: LibraryUi, playlist: Playlist, entrance: Entrance, place: Int) {
    val options = RowAction(stringResource(R.string.playlist_options), Icons.More) { desk.send(LibraryAction.ShowOptions(playlist)) }
    EntryRow(
        playlist.name,
        when (playlist.kind) {
            PlaylistKind.FOLDER -> stringResource(R.string.folder)
            PlaylistKind.SMART -> stringResource(R.string.smart_playlist)
            PlaylistKind.SONGS -> pluralStringResource(R.plurals.songs, playlist.songs, playlist.songs)
        },
        Modifier.rowActions(options).arrives(entrance, place, Arrivals.Side),
        {
            if (playlist.kind == PlaylistKind.FOLDER) Row {
                Box(Modifier.size(Nour.row - 14.dp).background(Nour.colors.raised), Alignment.Center) { Icon(Icons.Folder, Nour.colors.muted) }
                Spacer(Modifier.width(20.dp))
            }
            else SmallSleeves(rememberCovers(desk.model, playlist.scope), Nour.row - 14.dp) { Icon(playlist.kind.icon, Nour.colors.muted) }
        },
        options, { if (playlist.durationMs > 0) Text(time(playlist.durationMs), style = Nour.type.mono, color = Nour.colors.muted) },
    ) { desk.send(LibraryAction.OpenPlaylist(playlist)) }
}
