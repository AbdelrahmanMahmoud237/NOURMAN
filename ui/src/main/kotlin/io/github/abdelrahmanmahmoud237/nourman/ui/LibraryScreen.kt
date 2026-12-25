// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import io.github.abdelrahmanmahmoud237.nourman.library.AudioFormats
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.ScanState
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Wordmark
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import kotlinx.coroutines.launch

internal val Columns = 2..5
private val MainTabs = listOf(Tab.SONGS, Tab.ALBUMS, Tab.ARTISTS, Tab.FOLDERS)

/** The library. Leaves room at the bottom for the closed player. */
@Composable
fun LibraryScreen(model: LibraryViewModel, connection: PlayerConnection, player: PlayerState, onOpenLyrics: () -> Unit) {
    val ui by model.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun withSongs(selectedOnly: Boolean, action: (List<Song>) -> PlayerAction) {
        scope.launch {
            val songs = model.currentSongs().filter { !selectedOnly || it.id in ui.selected }
            if (songs.isNotEmpty()) connection.send(action(songs))
            if (selectedOnly) model.send(LibraryAction.ClearSelection)
        }
    }
    BackHandler(ui.back() != null) { model.send(LibraryAction.Back) }
    Column(Modifier.fillMaxSize().nightSky(fogTop = (-120).dp, fog = 0.16f).statusBarsPadding().sidesPadding()) {
        if (ui.panel == Panel.SEARCH) SearchScreen(
            model, ui, player, Modifier.weight(1f).fillMaxWidth(),
            onPlay = { songs, index -> connection.send(PlayerAction.PlaySongs(songs, index)) },
            onQueue = { song, next -> connection.send(PlayerAction.QueueSongs(listOf(song), next)) },
            onLine = { lines, index ->
                val line = lines[index]
                // The song that plays already only jumps, and its queue stays.
                if (line.song.id == player.current?.songId && line.startMs != null) { connection.send(PlayerAction.SeekTo(line.startMs!!)); connection.play() }
                else connection.send(PlayerAction.PlaySongs(lines.map { it.song }, index, line.startMs ?: 0))
                onOpenLyrics()
            },
        )
        else if (ui.panel != null) Panels(model, ui, connection, Modifier.weight(1f))
        else {
            if (ui.selected.isNotEmpty()) SelectionBar(ui, model::send) { next ->
                withSongs(true) { if (next == null) PlayerAction.PlaySongs(it) else PlayerAction.QueueSongs(it, next) }
            } else TopBar(ui, model::send)
            if (ui.filtering) FilterBar(ui, model::send)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                // A new list starts at its top instead of where the last one was scrolled to.
                key(ui.tab, ui.opened?.key) {
                    if (ui.songs == null) Groups(model, ui, player) else Songs(
                        model, ui, player,
                        onPlay = { song ->
                            withSongs(false) { list -> PlayerAction.PlaySongs(list, list.indexOfFirst { it.id == song.id }.coerceAtLeast(0)) }
                        },
                        onQueue = { song, next -> connection.send(PlayerAction.QueueSongs(listOf(song), next)) },
                        onPlayAll = { shuffle -> withSongs(false) { if (shuffle) PlayerAction.ShuffleSongs(it) else PlayerAction.PlaySongs(it) } },
                    )
                }
            }
        }
        if (player.count > 0) Spacer(Modifier.height(MiniHeight))
        Navigation(ui, model::send)
    }
}

@Composable
private fun TopBar(ui: LibraryUi, send: (LibraryAction) -> Unit) {
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (ui.opened != null) {
            IconButton(Icons.Back, stringResource(R.string.back)) { send(LibraryAction.Back) }
            Text(stringResource(ui.tab.label), Modifier.weight(1f), Nour.type.small, Nour.colors.muted)
        } else Wordmark(stringResource(R.string.brand_gray), stringResource(R.string.brand_white), Modifier.weight(1f).padding(start = 16.dp))
        IconButton(Icons.Search, stringResource(R.string.search)) { send(LibraryAction.Show(Panel.SEARCH)) }
        IconButton(Icons.More, stringResource(R.string.sources)) { send(LibraryAction.Show(Panel.SOURCES)) }
    }
}

@Composable
private fun FilterBar(ui: LibraryUi, send: (LibraryAction) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        // Kept here as well: the field must show each letter at once, not after a trip through the model.
        var text by remember(ui.tab, ui.opened?.key) { mutableStateOf(ui.filter.text) }
        val hint = stringResource(R.string.filter_hint)
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        BasicTextField(
            text, { text = it; send(LibraryAction.SetFilter(ui.filter.copy(text = it))) },
            Modifier.weight(1f).focusRequester(focus).lineBelow(Nour.colors.muted).heightIn(min = 48.dp).semantics { contentDescription = hint },
            textStyle = Nour.type.body.copy(color = Nour.colors.text), singleLine = true, cursorBrush = SolidColor(Nour.colors.accent),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(hint, color = Nour.colors.muted)
                    field()
                }
            },
        )
        TextButton(stringResource(R.string.lossless_only), active = ui.filter.losslessOnly) {
            send(LibraryAction.SetFilter(ui.filter.copy(losslessOnly = !ui.filter.losslessOnly)))
        }
    }
}

/** The large title of a list with its number of entries. It scrolls away with the list. */
@Composable
private fun Title(model: LibraryViewModel, ui: LibraryUi, count: Int, onPlayAll: ((shuffle: Boolean) -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
        if (!ui.hasPermission) PermissionRequest(model)
        ScanStatus(model)
        val group = ui.opened
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (group?.art != null) Box(Modifier.padding(end = 16.dp).size(104.dp)) { Cover(group.art, Covers.Size.SMALL) }
            Column(Modifier.weight(1f)) {
                Text(
                    if (group == null) stringResource(ui.tab.label) else group.name ?: stringResource(ui.tab.kind!!.unknown),
                    Modifier.semantics { heading() }, if (group == null) Nour.type.display else Nour.type.display.copy(fontSize = Nour.type.display.fontSize * 0.66f, lineHeight = Nour.type.display.lineHeight * 0.7f),
                    lines = if (group == null) 1 else 3,
                )
                if (group != null && ui.tab.kind == GroupKind.ALBUM)
                    Text(group.detail ?: stringResource(R.string.various_artists), Modifier.padding(top = 4.dp), color = Nour.colors.muted)
            }
            Text("$count", Modifier.padding(start = 12.dp), Nour.type.mono, Nour.colors.muted)
            IconButton(
                Icons.Filter, stringResource(R.string.filter), tint = if (ui.filtering) Nour.colors.accent else Nour.colors.text,
                state = stringResource(if (ui.filtering) R.string.on else R.string.off),
            ) { model.send(LibraryAction.ToggleFilter) }
            IconButton(Icons.Sort, stringResource(R.string.sort)) { model.send(LibraryAction.Show(Panel.SORT)) }
        }
        if (group != null && onPlayAll != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(stringResource(R.string.play), icon = Icons.Play) { onPlayAll(false) }
            TextButton(stringResource(R.string.shuffle), icon = Icons.Shuffle) { onPlayAll(true) }
        }
    }
}

@Composable
private fun Songs(
    model: LibraryViewModel, ui: LibraryUi, player: PlayerState, onPlay: (Song) -> Unit, onQueue: (Song, next: Boolean) -> Unit,
    onPlayAll: (shuffle: Boolean) -> Unit,
) {
    val songs = model.songs.collectAsLazyPagingItems()
    val nextLabel = stringResource(R.string.play_next)
    val lastLabel = stringResource(R.string.add_to_queue)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.ime.asPaddingValues()) {
        item(contentType = "title") { Title(model, ui, songs.itemCount, onPlayAll) }
        if (songs.isEmpty()) item { Empty(model, ui) }
        items(songs.itemCount, songs.itemKey { it.id }, { "song" }) { index ->
            val song = songs[index] ?: return@items Spacer(Modifier.fillMaxWidth().height(60.dp).lineBelow())
            val next = remember(song, nextLabel) { RowAction(nextLabel, Icons.PlayNext) { onQueue(song, true) } }
            val last = remember(song, lastLabel) { RowAction(lastLabel, Icons.AddToQueue) { onQueue(song, false) } }
            SwipeRow(next, last) {
                SongRow(
                    song, song.id == player.current?.songId, player.isPlaying, song.id in ui.selected,
                    Modifier.rowActions(next, last), onLongClick = { model.send(LibraryAction.ToggleSelected(song.id)) },
                ) { if (ui.selected.isEmpty()) onPlay(song) else model.send(LibraryAction.ToggleSelected(song.id)) }
            }
        }
    }
}

@Composable
private fun SongRow(
    song: Song, current: Boolean, playing: Boolean, selected: Boolean, modifier: Modifier, onLongClick: () -> Unit, onClick: () -> Unit,
) {
    val colors = Nour.colors
    val nowPlaying = stringResource(if (playing) R.string.now_playing else R.string.paused)
    Row(
        modifier.fillMaxWidth().then(if (selected) Modifier.background(colors.line) else Modifier)
            .combinedClickable(onLongClickLabel = stringResource(R.string.select), onLongClick = onLongClick, onClick = onClick)
            .semantics { if (selected) this.selected = true; if (current) stateDescription = nowPlaying }
            .lineBelow().heightIn(min = 60.dp).padding(horizontal = 20.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (current) colors.accent else colors.text)
            val artist = song.artist ?: stringResource(R.string.unknown_artist)
            Text(if (song.album == null) artist else "$artist, ${song.album}", style = Nour.type.small, color = colors.muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(time(song.durationMs), style = Nour.type.mono)
            Text(remember(song.codec) { AudioFormats.label(song.codec) }, style = Nour.type.mono, color = colors.muted)
        }
    }
}

@Composable
private fun Groups(model: LibraryViewModel, ui: LibraryUi, player: PlayerState) {
    val groups = model.groups.collectAsLazyPagingItems()
    val kind = ui.tab.kind ?: return
    if (kind == GroupKind.ALBUM) return Albums(model, ui, groups, player)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.ime.asPaddingValues()) {
        item(contentType = "title") { Title(model, ui, groups.itemCount) }
        if (groups.isEmpty()) item { Empty(model, ui) }
        items(groups.itemCount, groups.itemKey { it.key }, { "group" }) { index ->
            val group = groups[index] ?: return@items Spacer(Modifier.fillMaxWidth().height(60.dp).lineBelow())
            Row(
                Modifier.fillMaxWidth().clickable { model.send(LibraryAction.OpenGroup(group)) }.lineBelow().heightIn(min = 60.dp)
                    .padding(horizontal = 20.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(group.name ?: stringResource(kind.unknown))
                    Text(pluralStringResource(R.plurals.songs, group.songs, group.songs), style = Nour.type.small, color = Nour.colors.muted)
                }
                Text(time(group.durationMs), style = Nour.type.mono, color = Nour.colors.muted)
            }
        }
    }
}

@Composable
private fun Albums(model: LibraryViewModel, ui: LibraryUi, groups: LazyPagingItems<Group>, player: PlayerState) {
    val saved by model.columns.collectAsStateWithLifecycle()
    // Kept here as well, because saving takes longer than the fingers wait.
    var columns by remember(saved) { mutableStateOf(saved) }
    val songId = player.current?.songId
    val playing by remember(songId) { songId?.let(model::details) ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsStateWithLifecycle(null)
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        Modifier.fillMaxSize().pinchesColumns(columns, Columns) { columns = it; model.send(LibraryAction.SetColumns(it)) },
        contentPadding = WindowInsets.ime.asPaddingValues(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "title") { Title(model, ui, groups.itemCount) }
        if (groups.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Empty(model, ui) }
        items(groups.itemCount, groups.itemKey { it.key }, contentType = { "album" }) { index ->
            val group = groups[index]
            AlbumCell(
                group, current = group != null && group.key == playing?.albumId?.toString(), Modifier.animateItem(null, Nour.settle(), null),
            ) { if (group != null) model.send(LibraryAction.OpenGroup(group)) }
        }
    }
}

/** Covers touch each other, separated by hairlines only. */
@Composable
private fun AlbumCell(group: Group?, current: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = Nour.colors
    Column(
        modifier.clickable(onClick = onClick).drawWithContent {
            drawContent()
            val w = 1.dp.toPx()
            drawRect(colors.line, Offset(0f, 0f), Size(size.width, w))
            drawRect(colors.line, Offset(size.width - w, 0f), Size(w, size.height))
        },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) { Cover(group?.art, Covers.Size.SMALL) }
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

private fun LazyPagingItems<*>.isEmpty() = itemCount == 0 && loadState.refresh is LoadState.NotLoading

@Composable
private fun Empty(model: LibraryViewModel, ui: LibraryUi) {
    val scan by model.scan.collectAsStateWithLifecycle()
    val text = when {
        ui.filter.text.isNotEmpty() || ui.filter.losslessOnly -> R.string.nothing_matches
        ui.tab == Tab.FAVORITES -> R.string.nothing_favorite
        scan is ScanState.Running || !ui.hasPermission || (scan as? ScanState.Idle)?.last == null -> return
        ui.tab == Tab.MOST_PLAYED -> R.string.nothing_played
        else -> R.string.nothing_found
    }
    BasicText(stringResource(text), Modifier.padding(horizontal = 20.dp), Nour.type.body.copy(color = Nour.colors.muted))
}

/** [queue] gets null to play now, true for next and false for last. */
@Composable
private fun SelectionBar(ui: LibraryUi, send: (LibraryAction) -> Unit, queue: (next: Boolean?) -> Unit) {
    val count = ui.selected.size
    Row(
        Modifier.fillMaxWidth().background(Nour.colors.raised).lineBelow().height(60.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Icons.Close, stringResource(R.string.clear_selection)) { send(LibraryAction.ClearSelection) }
        val spoken = pluralStringResource(R.plurals.selected, count, count)
        Text("$count", Modifier.weight(1f).semantics { contentDescription = spoken }, Nour.type.mono)
        IconButton(Icons.Play, stringResource(R.string.play)) { queue(null) }
        IconButton(Icons.PlayNext, stringResource(R.string.play_next)) { queue(true) }
        IconButton(Icons.AddToQueue, stringResource(R.string.add_to_queue)) { queue(false) }
        IconButton(Icons.Heart, stringResource(R.string.add_to_favorites)) {
            send(LibraryAction.SetFavorite(ui.selected, true))
            send(LibraryAction.ClearSelection)
        }
        IconButton(Icons.SelectAll, stringResource(R.string.select_all)) { send(LibraryAction.SelectAll) }
    }
}

@Composable
private fun Navigation(ui: LibraryUi, send: (LibraryAction) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Nour.colors.raised).lineAbove().navigationBarsPadding().height(NavHeight)) {
        MainTabs.forEach { tab ->
            NavTab(stringResource(tab.label), ui.tab == tab && ui.panel != Panel.MORE && ui.panel != Panel.LYRICS, Modifier.weight(1f)) { send(LibraryAction.OpenTab(tab)) }
        }
        NavTab(stringResource(R.string.more), ui.panel == Panel.MORE || ui.panel == Panel.LYRICS || ui.tab !in MainTabs, Modifier.weight(1f)) {
            send(LibraryAction.Show(if (ui.panel == Panel.MORE) null else Panel.MORE))
        }
    }
}

@Composable
private fun NavTab(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.fillMaxHeight().clickable(role = Role.Tab, onClick = onClick).semantics { selected = active }, Alignment.Center,
) {
    Text(
        label, style = Nour.type.small.copy(fontWeight = FontWeight(if (active) 600 else 400)),
        color = if (active) Nour.colors.text else Nour.colors.muted,
    )
}

/** The lists that have no place of their own at the bottom. */
internal val OtherTabs = Tab.entries - MainTabs.toSet()
