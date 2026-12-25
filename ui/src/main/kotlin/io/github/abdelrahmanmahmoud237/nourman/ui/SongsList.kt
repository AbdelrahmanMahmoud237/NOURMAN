// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import io.github.abdelrahmanmahmoud237.nourman.library.Order
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Songs under a title. In the playlists there may be folders and playlists above them, and in a playlist's own order songs can be moved. */
@Composable
internal fun Songs(
    model: LibraryViewModel, ui: LibraryUi, player: PlayerState, onPlay: (Song) -> Unit, onAction: (Song, GestureAction) -> Unit,
    onPlayAll: (shuffle: Boolean) -> Unit,
) {
    val songs = model.songs.collectAsLazyPagingItems()
    ReportDrawnWhen { songs.loadState.refresh is LoadState.NotLoading } // the start counts until the list is there
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val orders by model.songOrders.collectAsStateWithLifecycle()
    val inside = remember(playlists, ui.tab, ui.place?.id, ui.filter) {
        if (ui.tab != Tab.PLAYLISTS || ui.filter.losslessOnly) emptyList()
        else playlists.orEmpty().filter { it.parentId == ui.place?.id && it.name.contains(ui.filter.text.trim(), ignoreCase = true) }
    }
    val list = rememberLazyListState()
    val reorder = remember { Reorder(list) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var opened by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(reorder.held) { if (reorder.held) reorder.scrollAtEdges() }
    val movable = ui.place != null && ui.place?.kind != PlaylistKind.SMART && orders == listOf(Order(SongSort.POSITION)) &&
        ui.filter.text.isBlank() && !ui.filter.losslessOnly && ui.selected.isEmpty()
    val isEmpty = songs.isEmpty() && inside.isEmpty() && (ui.tab != Tab.PLAYLISTS || playlists != null)
    val first = 1 + inside.size + if (isEmpty) 1 else 0
    reorder.rows = first until first + songs.itemCount
    val actions = rememberSongActions(onAction)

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
        item(contentType = "title") { Title(model, ui, if (ui.songs == null) inside.size else songs.itemCount, onPlayAll) }
        items(inside, { "playlist ${it.id}" }, { "playlist" }) { PlaylistRow(it, model::send) }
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
                else if (movable) Modifier.animateItem(fadeInSpec = null, placementSpec = Nour.settle(), fadeOutSpec = null) else Modifier,
            ) {
                SwipeRow(own.toEnd, own.toStart) {
                    SongRow(
                        song, song.id == player.current?.songId, player.isPlaying, song.key in ui.selected,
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
                    ) { if (ui.selected.isEmpty()) onPlay(song) else model.send(LibraryAction.ToggleSelected(song.key)) }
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
