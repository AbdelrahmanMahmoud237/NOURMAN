// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import io.github.abdelrahmanmahmoud237.nourman.library.AudioFormats
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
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
private val Numbers = setOf(Column.TIME, Column.FORMAT, Column.PLAYS, Column.TEMPO, Column.ENERGY)


/** The library. Leaves room at the bottom for the closed player. */
@Composable
fun LibraryScreen(model: LibraryViewModel, connection: PlayerConnection, player: PlayerState, onOpenSound: () -> Unit, onDesign: (Target) -> Unit, onOpenLyrics: () -> Unit) {
    val ui by model.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun withSongs(selectedOnly: Boolean, action: (List<Song>) -> PlayerAction) {
        scope.launch {
            val songs = model.currentSongs().filter { !selectedOnly || it.key in ui.selected }
            if (songs.isNotEmpty()) connection.send(action(songs))
            if (selectedOnly) model.send(LibraryAction.ClearSelection)
        }
    }
    /** What a swipe over a row, or its action, does with a song. */
    fun act(song: Song, action: GestureAction) = when (action) {
        GestureAction.PLAY_NEXT -> connection.send(PlayerAction.QueueSongs(listOf(song), true))
        GestureAction.ADD_TO_QUEUE -> connection.send(PlayerAction.QueueSongs(listOf(song), false))
        GestureAction.FAVORITE -> model.send(LibraryAction.SetFavorite(setOf(song.id), !song.favorite))
        GestureAction.ADD_TO_PLAYLIST -> model.send(LibraryAction.AddSong(song.id))
        GestureAction.VIBES -> model.send(LibraryAction.ShowVibes(listOf(song.id)))
        else -> Unit
    }
    BackHandler(ui.back() != null) { model.send(LibraryAction.Back) }
    Column(Modifier.fillMaxSize().nightSky(fogTop = (-120).dp, fog = 0.16f).statusBarsPadding().sidesPadding()) {
        if (ui.panel == Panel.SEARCH) SearchScreen(
            model, ui, player, Modifier.weight(1f).fillMaxWidth(),
            onPlay = { songs, index -> connection.send(PlayerAction.PlaySongs(songs, index)) },
            onAction = ::act,
            onLine = { lines, index ->
                val line = lines[index]
                // The song that plays already only jumps, and its queue stays.
                if (line.song.id == player.current?.songId && line.startMs != null) { connection.send(PlayerAction.SeekTo(line.startMs!!)); connection.play() }
                else connection.send(PlayerAction.PlaySongs(lines.map { it.song }, index, line.startMs ?: 0))
                onOpenLyrics()
            },
        )
        else if (ui.panel != null) Panels(model, ui, connection, Modifier.weight(1f), onOpenSound) { onDesign(Target()) }
        else {
            if (ui.selected.isNotEmpty()) SelectionBar(ui, model::send) { next ->
                withSongs(true) { if (next == null) PlayerAction.PlaySongs(it) else PlayerAction.QueueSongs(it, next) }
            } else TopBar(ui, model::send) { onDesign(Target(ui.pages, ui.place?.name ?: ui.opened?.name)) }
            if (ui.filtering) FilterBar(ui, model::send)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                // A new list starts at its top instead of where the last one was scrolled to.
                key(ui.tab, ui.opened?.key, ui.place?.id) {
                    if (ui.songs == null && ui.tab != Tab.PLAYLISTS) Groups(model, ui, player) else Songs(
                        model, ui, player,
                        onPlay = { song ->
                            withSongs(false) { list -> PlayerAction.PlaySongs(list, list.indexOfFirst { it.key == song.key }.coerceAtLeast(0)) }
                        },
                        onAction = ::act,
                        onPlayAll = { shuffle ->
                            fun play(songs: List<Song>) = if (shuffle) PlayerAction.ShuffleSongs(songs) else PlayerAction.PlaySongs(songs)
                            val folder = ui.place?.takeIf { it.kind == PlaylistKind.FOLDER }
                            // A folder plays with everything in the folders and playlists inside of it.
                            if (folder == null) withSongs(false, ::play)
                            else scope.launch { model.playlistSongs(folder.id).let { if (it.isNotEmpty()) connection.send(play(it)) } }
                        },
                    )
                }
            }
        }
        Notices(ui, model::send)
        if (player.count > 0) Spacer(Modifier.height(MiniHeight))
        Navigation(ui, model::send)
    }
}

@Composable
private fun TopBar(ui: LibraryUi, send: (LibraryAction) -> Unit, onDesign: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (ui.opened != null || ui.place != null) {
            IconButton(Icons.Back, stringResource(R.string.back)) { send(LibraryAction.Back) }
            Text(ui.trail.getOrNull(ui.trail.size - 2)?.name ?: stringResource(ui.tab.label), Modifier.weight(1f), Nour.type.small, Nour.colors.muted)
        } else Wordmark(stringResource(R.string.brand_gray), stringResource(R.string.brand_white), Modifier.weight(1f).padding(start = 16.dp))
        if (ui.pages.isNotEmpty()) IconButton(Icons.Appearance, stringResource(R.string.look_of_page), onClick = onDesign)
        IconButton(Icons.Search, stringResource(R.string.search)) { send(LibraryAction.Show(Panel.SEARCH)) }
        IconButton(Icons.More, stringResource(R.string.sources)) { send(LibraryAction.Show(Panel.SOURCES)) }
    }
}

@Composable
private fun FilterBar(ui: LibraryUi, send: (LibraryAction) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        // Kept here as well: the field must show each letter at once, not after a trip through the model.
        var text by remember(ui.tab, ui.opened?.key, ui.place?.id) { mutableStateOf(ui.filter.text) }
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
internal fun Title(model: LibraryViewModel, ui: LibraryUi, count: Int, onPlayAll: ((shuffle: Boolean) -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
        if (!ui.hasPermission) PermissionRequest(model)
        ScanStatus(model)
        val group = ui.opened
        val inside = group != null || ui.place != null
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (group?.art != null) Box(Modifier.padding(end = 16.dp).size(104.dp)) { Cover(group.art, Covers.Size.SMALL) }
            Column(Modifier.weight(1f)) {
                val display = Nour.type.display
                if (inside) Text(
                    if (group == null) ui.place?.name.orEmpty() else group.name ?: stringResource(ui.tab.kind!!.unknown),
                    Modifier.semantics { heading() }, display.copy(fontSize = display.fontSize * 0.66f, lineHeight = display.lineHeight * 0.7f), lines = 3,
                ) else BasicText(
                    stringResource(ui.tab.label), Modifier.semantics { heading() }, display.copy(Nour.colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(16.sp, display.fontSize, 1.sp),
                )
                if (group != null && ui.tab.kind == GroupKind.ALBUM)
                    Text(group.detail ?: stringResource(R.string.various_artists), Modifier.padding(top = 4.dp), color = Nour.colors.muted)
            }
            Text("$count", Modifier.padding(start = 12.dp), Nour.type.mono, Nour.colors.muted)
            IconButton(
                Icons.Filter, stringResource(R.string.filter), tint = if (ui.filtering) Nour.colors.accent else Nour.colors.text,
                state = stringResource(if (ui.filtering) R.string.on else R.string.off),
            ) { model.send(LibraryAction.ToggleFilter) }
            // A smart playlist has its order in its rules, and playlists themselves are in the order of their names.
            if (ui.place != null || ui.tab != Tab.PLAYLISTS) {
                if (ui.place?.kind != PlaylistKind.SMART) IconButton(Icons.Sort, stringResource(R.string.sort)) { model.send(LibraryAction.Show(Panel.SORT)) }
            }
        }
        if (inside && onPlayAll != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(stringResource(R.string.play), icon = Icons.Play) { onPlayAll(false) }
            TextButton(stringResource(R.string.shuffle), icon = Icons.Shuffle) { onPlayAll(true) }
            if (ui.tab == Tab.VIBES && group?.key?.isNotEmpty() == true) EditVibe(model, group.key)
            ui.place?.let { place -> IconButton(Icons.More, stringResource(R.string.playlist_options)) { model.send(LibraryAction.ShowOptions(place)) } }
        }
        if (ui.tab == Tab.PLAYLISTS && (ui.place == null || ui.place?.kind == PlaylistKind.FOLDER)) NewPlaylists(ui, model::send)
        if (ui.tab == Tab.VIBES && group == null) VibeTools(model)
    }
}

@Composable
internal fun SongRow(
    song: Song, current: Boolean, playing: Boolean, selected: Boolean, modifier: Modifier, onLongClick: () -> Unit,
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
        for (column in columns) when (column) {
            Column.COVER -> Box(Modifier.size(Nour.row - 16.dp)) { Cover(song.art, Covers.Size.SMALL) }
            Column.NUMBER -> Text(song.track?.toString().orEmpty(), Modifier.widthIn(min = 24.dp), Nour.type.mono, colors.muted)
            else -> Unit
        }
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (current) colors.accent else colors.text)
            val artist = song.artist ?: stringResource(R.string.unknown_artist)
            val names = columns.mapNotNull { if (it == Column.ARTIST) artist else if (it == Column.ALBUM) song.album else null }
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
private fun Groups(model: LibraryViewModel, ui: LibraryUi, player: PlayerState) {
    val groups = model.groups.collectAsLazyPagingItems()
    ReportDrawnWhen { groups.loadState.refresh is LoadState.NotLoading }
    val kind = ui.tab.kind ?: return
    if (kind == GroupKind.ALBUM) return Albums(model, ui, groups, player)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.ime.asPaddingValues()) {
        item(contentType = "title") { Title(model, ui, groups.itemCount) }
        if (groups.isEmpty()) item { Empty(model, ui) }
        items(groups.itemCount, groups.itemKey { it.key }, { "group" }) { index ->
            val group = groups[index] ?: return@items Spacer(Modifier.fillMaxWidth().height(Nour.row).lineBelow())
            Row(
                Modifier.fillMaxWidth().clickable { model.send(LibraryAction.OpenGroup(group)) }.lineBelow().heightIn(min = Nour.row)
                    .padding(start = 20.dp, end = if (kind == GroupKind.VIBE) 4.dp else 20.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                if (group.art != null) Box(Modifier.size(Nour.row - 16.dp)) { Cover(group.art, Covers.Size.SMALL) }
                Column(Modifier.weight(1f)) {
                    Text(group.name ?: stringResource(kind.unknown))
                    Text(pluralStringResource(R.plurals.songs, group.songs, group.songs), style = Nour.type.small, color = Nour.colors.muted)
                }
                Text(time(group.durationMs), style = Nour.type.mono, color = Nour.colors.muted)
                if (kind == GroupKind.VIBE) { if (group.key.isNotEmpty()) EditVibe(model, group.key) else Spacer(Modifier.width(48.dp)) }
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
        Modifier.fillMaxSize().then(
            if (LocalCustom.current.action(Gesture.GRID_PINCH) == GestureAction.NONE) Modifier
            else Modifier.pinchesColumns(columns, Columns) { columns = it; model.send(LibraryAction.SetColumns(it)) },
        ),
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

internal fun LazyPagingItems<*>.isEmpty() = itemCount == 0 && loadState.refresh is LoadState.NotLoading

@Composable
internal fun Empty(model: LibraryViewModel, ui: LibraryUi) {
    val scan by model.scan.collectAsStateWithLifecycle()
    val text = when {
        ui.filter.text.isNotEmpty() || ui.filter.losslessOnly -> R.string.nothing_matches
        ui.tab == Tab.FAVORITES -> R.string.nothing_favorite
        scan is ScanState.Running || !ui.hasPermission || (scan as? ScanState.Idle)?.last == null -> return
        ui.tab == Tab.MOST_PLAYED -> R.string.nothing_played
        ui.tab == Tab.VIBES -> R.string.vibe_empty
        ui.place?.kind == PlaylistKind.SMART -> R.string.nothing_fits
        ui.place != null -> R.string.playlist_empty
        ui.tab == Tab.PLAYLISTS -> R.string.no_playlists
        else -> R.string.nothing_found
    }
    BasicText(stringResource(text), Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }, Nour.type.body.copy(color = Nour.colors.muted))
}

/** [queue] gets null to play now, true for next and false for last. */
@Composable
private fun SelectionBar(ui: LibraryUi, send: (LibraryAction) -> Unit, queue: (next: Boolean?) -> Unit) {
    val count = ui.selected.size
    Row(
        Modifier.fillMaxWidth().background(Nour.colors.raised).lineBelow().height(60.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Icons.Close, stringResource(R.string.clear_selection), Modifier.weight(1f)) { send(LibraryAction.ClearSelection) }
        val spoken = pluralStringResource(R.plurals.selected, count, count)
        Box(Modifier.weight(1f)) { Text("$count", Modifier.semantics { contentDescription = spoken }, Nour.type.mono) }
        IconButton(Icons.Play, stringResource(R.string.play), Modifier.weight(1f)) { queue(null) }
        IconButton(Icons.PlayNext, stringResource(R.string.play_next), Modifier.weight(1f)) { queue(true) }
        IconButton(Icons.AddToQueue, stringResource(R.string.add_to_queue), Modifier.weight(1f)) { queue(false) }
        IconButton(Icons.Playlist, stringResource(R.string.add_to_playlist), Modifier.weight(1f)) { send(LibraryAction.AddSelected) }
        if (ui.place != null && ui.place?.kind != PlaylistKind.SMART)
            IconButton(Icons.Remove, stringResource(R.string.remove_from_playlist), Modifier.weight(1f)) { send(LibraryAction.RemoveEntries(ui.selected)) }
        IconButton(Icons.SelectAll, stringResource(R.string.select_all), Modifier.weight(1f)) { send(LibraryAction.SelectAll) }
    }
}

@Composable
private fun Navigation(ui: LibraryUi, send: (LibraryAction) -> Unit) {
    val raised = Nour.colors.raised
    // On a turned phone the bar goes on under the keys at the side.
    Row(Modifier.fillMaxWidth().drawBehind { drawRect(raised, Offset(-size.width, 0f), Size(3 * size.width, size.height)) }.lineAbove().navigationBarsPadding().height(NavHeight)) {
        // All names get smaller together until the longest one fits.
        val names = ui.bar.map { stringResource(it.label) } + stringResource(R.string.more)
        val style = Nour.type.small.copy(fontWeight = FontWeight(600))
        val measurer = rememberTextMeasurer()
        val room = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width / names.size - 4.dp.toPx() }
        val fit = remember(names, style, room, measurer) { (room / names.maxOf { measurer.measure(it, style, maxLines = 1).size.width }).coerceIn(0.5f, 1f) }
        ui.bar.forEach { tab ->
            NavTab(stringResource(tab.label), fit, ui.tab == tab && ui.panel != Panel.MORE && ui.panel != Panel.LYRICS, Modifier.weight(1f)) { send(LibraryAction.OpenTab(tab)) }
        }
        NavTab(stringResource(R.string.more), fit, ui.panel == Panel.MORE || ui.panel == Panel.LYRICS || ui.tab !in ui.bar, Modifier.weight(1f)) {
            send(LibraryAction.Show(if (ui.panel == Panel.MORE) null else Panel.MORE))
        }
    }
}

@Composable
private fun NavTab(label: String, fit: Float, active: Boolean, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.fillMaxHeight().clickable(role = Role.Tab, onClick = onClick).semantics { selected = active }, Alignment.Center,
) {
    Text(
        label, style = Nour.type.small.copy(fontSize = Nour.type.small.fontSize * fit, fontWeight = FontWeight(if (active) 600 else 400)),
        color = if (active) Nour.colors.text else Nour.colors.muted,
    )
}
