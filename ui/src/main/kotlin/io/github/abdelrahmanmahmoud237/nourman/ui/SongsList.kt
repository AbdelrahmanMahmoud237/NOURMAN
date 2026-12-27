// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import io.github.abdelrahmanmahmoud237.nourman.library.AudioFormats
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Order
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.ScanState
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The rows of a list. The model keeps them under [key], so they are there at once when the list comes back. */
@Composable
internal fun <T : Any> rememberRows(model: LibraryViewModel, key: Any, rows: () -> Flow<PagingData<T>>): LazyPagingItems<T> {
    val flow = remember(model, key) { rows() }
    DisposableEffect(model, key) {
        model.hold(key)
        onDispose { model.release(key) }
    }
    return flow.collectAsLazyPagingItems()
}

internal val LazyPagingItems<*>.isLoaded get() = itemCount > 0 || loadState.refresh is LoadState.NotLoading
internal fun LazyPagingItems<*>.isEmpty() = itemCount == 0 && loadState.refresh is LoadState.NotLoading

/**
 * Songs below a [head] and what comes [after] it. In a folder there are folders and playlists above them, and in a playlist's own
 * order songs can be moved.
 */
@Composable
internal fun Songs(
    desk: Desk, ui: LibraryUi, player: PlayerState, visible: Boolean, list: LazyListState, after: (@Composable (Entrance) -> Unit)? = null,
    head: @Composable (count: Int?, entrance: Entrance) -> Unit,
) {
    val model = desk.model
    val of = ui.songs ?: return
    val start = remember { list.firstVisibleItemIndex }
    val songs = rememberRows(model, ui.list to of) { model.songs(ui.list, of, start) }
    if (visible) ReportDrawnWhen { songs.isLoaded } // the start counts until the list is there
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val orders by remember(of) { model.ordersOf(of) }.collectAsStateWithLifecycle(emptyList())
    val folder = ui.place?.takeIf { it.kind == PlaylistKind.FOLDER }
    val inside = remember(playlists, folder?.id, ui.filter) {
        if (folder == null || ui.filter.losslessOnly) emptyList()
        else playlists.orEmpty().filter { it.parentId == folder.id && it.name.contains(ui.filter.text.trim(), ignoreCase = true) }
    }
    val entrance = rememberEntrance(visible && songs.isLoaded && hasCome())
    // A list that was scrolled would forget where it was if it were built before its rows are known.
    if (start > 0 && !songs.isLoaded) return
    val reorder = remember { Reorder(list) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var opened by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(reorder.held) { if (reorder.held) reorder.scrollAtEdges() }
    val movable = ui.place != null && ui.place?.kind != PlaylistKind.SMART && orders == listOf(Order(SongSort.POSITION)) &&
        ui.filter.text.isBlank() && !ui.filter.losslessOnly && ui.selected.isEmpty()
    val isEmpty = songs.isEmpty() && inside.isEmpty() && (folder == null || playlists != null)
    val first = 1 + inside.size + (if (after != null) 1 else 0) + if (isEmpty) 1 else 0
    reorder.rows = first until first + songs.itemCount
    val actions = rememberSongActions(desk::act)
    val album = ui.opened?.takeIf { ui.kind == GroupKind.ALBUM }
    val artist = ui.opened?.takeIf { ui.kind == GroupKind.ARTIST }

    /** Which song is shown at [position] while one is being dragged. Once the list has the new order itself, it is just that. */
    fun source(position: Int): Int {
        if (reorder.key == null || songs.at(reorder.target - first)?.key == reorder.key) return position
        return (reorder.source(first + position) - first).coerceIn(0, songs.itemCount - 1)
    }
    suspend fun move(key: Long, from: Int, to: Int) {
        val at = to - first
        val after = if (at == 0) null else songs.at(if (to > from) at else at - 1)?.entry ?: return
        model.send(LibraryAction.MoveEntry(key, after))
        withTimeoutOrNull(2000) { snapshotFlow { songs.at(at)?.key }.first { it == key } }
    }

    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = WindowInsets.ime.asPaddingValues()) {
        item(contentType = "head") { head(songs.itemCount.takeIf { songs.isLoaded }, entrance) }
        if (after != null) item(contentType = "after") { after(entrance) }
        items(inside.size, { "playlist ${inside[it].id}" }, { "playlist" }) { PlaylistRow(desk, ui, inside[it], entrance, 3 + it) }
        if (isEmpty) item { Empty(model, ui) }
        items(songs.itemCount, { songs.at(source(it))?.key ?: "none $it" }, { "song" }) { position ->
            val index = source(position)
            val song = songs[index] ?: return@items Spacer(Modifier.fillMaxWidth().height(Nour.row).lineBelow())
            val own = remember(song, actions) { actions.of(song) }
            val now by rememberUpdatedState(index)
            val dragged = reorder.key == song.key
            // The song before the one above, and the song below, are what this one comes to follow.
            val up = if (!movable || index == 0) null else RowAction(stringResource(R.string.move_up), Icons.Up) {
                if (now < 2 || songs.at(now - 2) != null) model.send(LibraryAction.MoveEntry(song.entry, if (now < 2) null else songs.at(now - 2)?.entry))
            }
            val down = if (!movable || index == songs.itemCount - 1) null else RowAction(stringResource(R.string.move_down), Icons.Down) {
                songs.at(now + 1)?.let { model.send(LibraryAction.MoveEntry(song.entry, it.entry)) }
            }
            val remove = if (!movable) null else RowAction(stringResource(R.string.remove), Icons.Remove) {
                model.send(LibraryAction.RemoveEntries(setOf(song.entry)))
            }
            Column(
                if (dragged) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.shift() }.background(Nour.colors.raised)
                else if (movable) Modifier.animateItem(fadeInSpec = null, placementSpec = Nour.settle(), fadeOutSpec = null) else Modifier.arrives(entrance, 3 + position, Arrivals.Swing),
            ) {
                SwipeRow(own.toEnd, own.toStart) {
                    SongRow(
                        song, song.id == player.current?.songId, player.isPlaying, song.key in ui.selected, album != null,
                        if (album != null) album.detail == null || song.artist != album.detail else artist == null || song.artist != artist.name,
                        Modifier.rowActions(*own.all, up, down, remove), onLongClick = { model.send(LibraryAction.ToggleSelected(song.key)) },
                        handle = if (!movable) null else {
                            {
                                val label = stringResource(R.string.move_entry, song.title)
                                val place by rememberUpdatedState(first + position)
                                fun drop() { scope.launch { reorder.drop { from, to -> move(song.key, from, to) } } }
                                Box(
                                    Modifier.pointerInput(song.key) {
                                        detectDragGestures(
                                            onDragStart = {
                                                opened = null
                                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                                reorder.start(place, song.key)
                                            },
                                            onDragEnd = ::drop, onDragCancel = ::drop,
                                        ) { change, delta -> change.consume(); reorder.drag(delta.y) }
                                    }.size(48.dp).clickable { opened = if (opened == song.key) null else song.key }.semantics { contentDescription = label },
                                    Alignment.Center,
                                ) { Icon(Icons.Handle, Nour.colors.muted) }
                            }
                        },
                    ) { if (ui.selected.isEmpty() && !ui.picking) desk.play(song) else model.send(LibraryAction.ToggleSelected(song.key)) }
                }
                // The same things as buttons, for those who cannot drag.
                if (movable && opened == song.key) Row(
                    Modifier.fillMaxWidth().background(Nour.colors.raised).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp),
                ) { listOfNotNull(up, down, remove).forEach { TextButton(it.label, icon = it.icon, onClick = it.run) } }
            }
        }
    }
}

/** Looks without loading, and without failing when the list just became shorter. */
private fun LazyPagingItems<Song>.at(index: Int): Song? = if (index in 0 until itemCount) peek(index) else null

/** The top of a main list: its name, what the app is doing, and what can be done with all of it. */
@Composable
internal fun ListHead(desk: Desk, ui: LibraryUi, name: String, count: Int?, entrance: Entrance, tools: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
    val row = isWide() && !ui.filtering
    if (!ui.filtering && !row) ListName(name, count, entrance, Modifier.padding(horizontal = 20.dp))
    if (!ui.hasPermission && ui.shown == ui.bar.first()) PermissionRequest(desk.model, Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
    ScanStatus(desk.model, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    // There is little height on a turned phone, but enough width for both.
    if (row) Row(verticalAlignment = Alignment.CenterVertically) {
        ListName(name, count, entrance, Modifier.weight(1f).padding(start = 20.dp, end = 12.dp))
        Box(Modifier.weight(1f).arrives(entrance, 2, Arrivals.Rise), Alignment.CenterEnd) { tools() }
    } else Box(Modifier.arrives(entrance, 2, Arrivals.Rise)) { tools() }
}

@Composable
internal fun SongsTitle(desk: Desk, ui: LibraryUi, name: String, count: Int?, entrance: Entrance) = ListHead(desk, ui, name, count, entrance) {
    if (count == null || count > 0 || ui.filtering) PlayRow(desk::playAll) {
        FilterButton(ui, desk::send)
        SortButton(desk::send)
        if (ui.filtering && count != null) Text("$count", Modifier.padding(horizontal = 8.dp), Nour.type.mono, Nour.colors.muted)
    }
}

/** The columns with technical data, at the end of a row. */
internal val Numbers = setOf(Column.TIME, Column.FORMAT, Column.PLAYS, Column.TEMPO, Column.ENERGY)

/**
 * A row does not repeat what its page says about all songs: [ofAlbum] shows the place on the album instead of the same cover in each
 * row, and there is no artist unless it is a [guest], somebody else than the page is about.
 */
@Composable
internal fun SongRow(
    song: Song, current: Boolean, playing: Boolean, selected: Boolean, ofAlbum: Boolean, guest: Boolean, modifier: Modifier, onLongClick: () -> Unit,
    handle: (@Composable () -> Unit)? = null, onClick: () -> Unit,
) {
    val colors = Nour.colors
    val columns = LocalCustom.current.columns.shown
    val nowPlaying = stringResource(if (playing) R.string.now_playing else R.string.paused)
    Row(
        modifier.fillMaxWidth().then(if (selected) Modifier.background(colors.line) else Modifier)
            .combinedClickable(onLongClickLabel = stringResource(R.string.select), onLongClick = onLongClick, onClick = onClick)
            .semantics { if (selected) this.selected = true; if (current) stateDescription = nowPlaying }
            .lineBelow().heightIn(min = Nour.row).padding(start = 20.dp, end = if (handle == null) 20.dp else 4.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        // In an album the number takes the place of the cover. The song that plays, and one without a number, has the cover as a small moon.
        val moon = ofAlbum && Column.COVER in columns && (current || song.track == null)
        for (column in columns) when (column) {
            Column.COVER -> if (!ofAlbum) Box(Modifier.size(Nour.row - 14.dp).eclipsed(current)) { Cover(song.art, Covers.Size.TINY) }
                else if (moon) MoonDisc(song.art, Covers.Size.TINY, Modifier.size(28.dp).clip(CircleShape).eclipsed(current))
                else if (Column.NUMBER !in columns) Number(song)
            Column.NUMBER -> if (!moon) Number(song)
            else -> Unit
        }
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (current) colors.accent else colors.text)
            val artist = song.artist ?: stringResource(R.string.unknown_artist)
            val names = columns.mapNotNull { if (it == Column.ARTIST && guest) artist else if (it == Column.ALBUM && !ofAlbum) song.album else null }
            if (names.isNotEmpty()) Text(names.joinToString(), style = Nour.type.small, color = colors.muted)
        }
        val numbers = columns.filter { it in Numbers }
        if (numbers.isNotEmpty()) Column(horizontalAlignment = Alignment.End) {
            numbers.forEachIndexed { i, column ->
                val text = when (column) {
                    Column.TIME -> time(song.durationMs)
                    Column.PLAYS -> stringResource(R.string.times, song.plays)
                    Column.TEMPO -> song.tempo?.let { stringResource(R.string.about_bpm, it) } ?: "–"
                    Column.ENERGY -> song.energy?.let { stringResource(R.string.about_100, it, 100) } ?: "–"
                    else -> remember(song.codec) { AudioFormats.label(song.codec) }
                }
                Text(text, style = Nour.type.mono, color = if (i == 0) colors.text else colors.muted)
            }
        }
        handle?.invoke()
    }
}

@Composable
private fun Number(song: Song) = Text(song.track?.toString().orEmpty(), Modifier.widthIn(min = 28.dp), Nour.type.mono, Nour.colors.muted)

@Composable
internal fun Empty(model: LibraryViewModel, ui: LibraryUi, modifier: Modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
    val scan by model.scan.collectAsStateWithLifecycle()
    val text = when {
        ui.filter.text.isNotEmpty() || ui.filter.losslessOnly -> R.string.nothing_matches
        ui.shown == Tab.FAVORITES -> R.string.nothing_favorite
        ui.place?.kind == PlaylistKind.SMART -> R.string.nothing_fits
        ui.place != null -> R.string.playlist_empty
        ui.shown == Tab.PLAYLISTS -> R.string.no_playlists
        ui.shown == Tab.MOST_PLAYED || ui.shown == Tab.RECENTLY_PLAYED -> R.string.nothing_played
        ui.kind == GroupKind.VIBE || ui.shown == Tab.VIBES -> R.string.vibe_empty
        !ui.hasPermission -> return
        // Whether there are songs on the device is only known after looking.
        else -> when (val now = scan) {
            is ScanState.Running -> if (now.total > 0) return else R.string.looking
            is ScanState.Idle -> if (now.failed) return else if (now.last == null) R.string.looking else R.string.nothing_found
        }
    }
    Column(modifier, Arrangement.spacedBy(12.dp)) {
        BasicText(stringResource(text), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Nour.type.body.copy(color = Nour.colors.muted))
        // Android does not list all formats and folders.
        if (text == R.string.nothing_found) TextButton(stringResource(R.string.sources)) { model.send(LibraryAction.OpenScreen(Screen.SOURCES)) }
    }
}

/** What can be done with the song of a row. All of it is offered to screen readers, whatever the swipes do. */
internal class SongActions(val all: Array<RowAction>, val toEnd: RowAction?, val toStart: RowAction?)

internal class SongActionMaker(private val labels: Map<GestureAction, String>, private val toEnd: GestureAction, private val toStart: GestureAction, private val run: (Song, GestureAction) -> Unit) {
    fun of(song: Song): SongActions {
        val made = labels.mapValues { (action, label) -> RowAction(label, action.icon) { run(song, action) } }
        return SongActions(made.values.toTypedArray(), made[toEnd], made[toStart])
    }
}

@Composable
internal fun rememberSongActions(run: (Song, GestureAction) -> Unit): SongActionMaker {
    val custom = LocalCustom.current
    val latest by rememberUpdatedState(run)
    val labels = (Gesture.ROW_TO_END.choices - GestureAction.NONE).associateWith { stringResource(it.label) }
    return remember(custom.gestures, labels) {
        SongActionMaker(labels, custom.action(Gesture.ROW_TO_END), custom.action(Gesture.ROW_TO_START)) { song, action -> latest(song, action) }
    }
}
