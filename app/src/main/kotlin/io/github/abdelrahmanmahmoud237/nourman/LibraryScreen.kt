// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import io.github.abdelrahmanmahmoud237.nourman.library.AudioFormats
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.GroupSort
import io.github.abdelrahmanmahmoud237.nourman.library.Order
import io.github.abdelrahmanmahmoud237.nourman.library.Problem
import io.github.abdelrahmanmahmoud237.nourman.library.ScanState
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort
import kotlinx.coroutines.launch

/** Plain library screen. It has the full behavior; Phase 3 gives it the design. */
@Composable
fun LibraryScreen(model: LibraryViewModel, connection: PlayerConnection, onOpenQueue: () -> Unit) {
    val ui by model.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun withSongs(selectedOnly: Boolean, action: (List<Song>) -> PlayerAction) {
        scope.launch {
            val songs = model.currentSongs().filter { !selectedOnly || it.id in ui.selected }
            if (songs.isNotEmpty()) connection.send(action(songs))
            if (selectedOnly) model.send(LibraryAction.ClearSelection)
        }
    }
    BackHandler(ui.panel != null || ui.selected.isNotEmpty() || ui.opened != null) { model.send(LibraryAction.Back) }
    Column(Modifier.fillMaxSize().background(Surface).safeDrawingPadding()) {
        when {
            ui.panel == Panel.SORT -> SortPanel(model, ui, Modifier.weight(1f))
            ui.panel == Panel.SOURCES -> SourcesPanel(model, ui, Modifier.weight(1f))
            else -> {
                Header(ui, model::send)
                if (!ui.hasPermission) PermissionRequest(model)
                ScanStatus(model)
                if (ui.selected.isNotEmpty()) SelectionBar(ui.selected.size, model::send) { next ->
                    withSongs(true) { if (next == null) PlayerAction.PlaySongs(it) else PlayerAction.QueueSongs(it, next) }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    // A new list starts at its top instead of where the last one was scrolled to.
                    key(ui.tab, ui.opened?.key) {
                        if (ui.songs == null) Groups(model, ui) else Songs(model, ui) { song ->
                            withSongs(false) { list -> PlayerAction.PlaySongs(list, list.indexOfFirst { it.id == song.id }.coerceAtLeast(0)) }
                        }
                    }
                }
            }
        }
        NowPlayingBar(connection, onOpenQueue)
    }
}

@Composable
private fun Header(ui: LibraryUi, send: (LibraryAction) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Wordmark()
        TextButton(stringResource(R.string.sources)) { send(LibraryAction.Show(Panel.SOURCES)) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(4.dp)) {
        Tab.entries.forEach { tab -> TextButton(stringResource(tab.label), active = tab == ui.tab) { send(LibraryAction.OpenTab(tab)) } }
    }
    ui.opened?.let { group ->
        Row(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            TextButton(stringResource(ui.tab.label)) { send(LibraryAction.Back) }
            Line(group.name ?: stringResource(ui.tab.kind!!.unknown), Body)
        }
    }
    Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        // Kept here as well: the field must show each letter at once, not after a trip through the model.
        var text by remember(ui.tab, ui.opened?.key) { mutableStateOf(ui.filter.text) }
        val hint = stringResource(R.string.filter_hint)
        BasicTextField(
            text, { text = it; send(LibraryAction.SetFilter(ui.filter.copy(text = it))) },
            Modifier.weight(1f).border(1.dp, Line).heightIn(min = 48.dp).padding(horizontal = 10.dp).semantics { contentDescription = hint },
            textStyle = Body, singleLine = true, cursorBrush = SolidColor(Color.White),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Line(hint, Small)
                    field()
                }
            },
        )
        TextButton(stringResource(R.string.lossless_only), active = ui.filter.losslessOnly) {
            send(LibraryAction.SetFilter(ui.filter.copy(losslessOnly = !ui.filter.losslessOnly)))
        }
        TextButton(stringResource(R.string.sort)) { send(LibraryAction.Show(Panel.SORT)) }
    }
}

@Composable
private fun Songs(model: LibraryViewModel, ui: LibraryUi, onPlay: (Song) -> Unit) {
    val songs = model.songs.collectAsLazyPagingItems()
    if (songs.isEmpty()) return Empty(model, ui)
    LazyColumn(Modifier.fillMaxSize()) {
        items(songs.itemCount, songs.itemKey { it.id }) { index ->
            val song = songs[index]
            if (song == null) Row(title = "", detail = "", end = "") {}
            else Row(
                title = song.title,
                detail = listOfNotNull(song.artist ?: stringResource(R.string.unknown_artist), song.album).joinToString("  /  "),
                end = time(song.durationMs),
                tag = AudioFormats.label(song.codec),
                selected = song.id in ui.selected,
                onLongClick = { model.send(LibraryAction.ToggleSelected(song.id)) },
            ) { if (ui.selected.isEmpty()) onPlay(song) else model.send(LibraryAction.ToggleSelected(song.id)) }
        }
    }
}

@Composable
private fun Groups(model: LibraryViewModel, ui: LibraryUi) {
    val groups = model.groups.collectAsLazyPagingItems()
    if (groups.isEmpty()) return Empty(model, ui)
    val kind = ui.tab.kind ?: return
    LazyColumn(Modifier.fillMaxSize()) {
        items(groups.itemCount, groups.itemKey { it.key }) { index ->
            val group = groups[index]
            val count = pluralStringResource(R.plurals.songs, group?.songs ?: 0, group?.songs ?: 0)
            if (group == null) Row(title = "", detail = "", end = "") {}
            else Row(
                title = group.name ?: stringResource(kind.unknown),
                detail = if (kind == GroupKind.ALBUM) "${group.detail ?: stringResource(R.string.various_artists)}  /  $count" else count,
                end = time(group.durationMs),
            ) { model.send(LibraryAction.OpenGroup(group)) }
        }
    }
}

private fun LazyPagingItems<*>.isEmpty() = itemCount == 0 && loadState.refresh is LoadState.NotLoading

@Composable
private fun Row(
    title: String, detail: String, end: String, tag: String = "", selected: Boolean = false,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val select = stringResource(R.string.select)
    Row(
        Modifier.fillMaxWidth().background(if (selected) Line else Surface)
            .combinedClickable(onLongClickLabel = select.takeIf { onLongClick != null }, onLongClick = onLongClick, onClick = onClick)
            .semantics { if (selected) this.selected = true }
            .heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Line(title)
            Line(detail, Small)
        }
        Column(horizontalAlignment = Alignment.End) {
            Line(end, Mono)
            if (tag.isNotEmpty()) Line(tag, Mono.copy(color = Muted))
        }
    }
}

@Composable
private fun Empty(model: LibraryViewModel, ui: LibraryUi) {
    val scan by model.scan.collectAsStateWithLifecycle()
    val text = when {
        ui.filter.text.isNotEmpty() || ui.filter.losslessOnly -> R.string.nothing_matches
        scan is ScanState.Running || !ui.hasPermission || (scan as? ScanState.Idle)?.last == null -> return
        ui.tab == Tab.MOST_PLAYED -> R.string.nothing_played
        else -> R.string.nothing_found
    }
    BasicText(stringResource(text), Modifier.padding(12.dp), style = Body)
}

@Composable
private fun ScanStatus(model: LibraryViewModel) {
    val scan by model.scan.collectAsStateWithLifecycle()
    val text = when (val s = scan) {
        is ScanState.Running -> if (s.total > 0) stringResource(R.string.scanning, s.done, s.total) else return
        is ScanState.Idle -> if (s.failed) stringResource(R.string.scan_failed) else return
    }
    BasicText(text, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = Mono.copy(color = Muted))
}

@Composable
private fun PermissionRequest(model: LibraryViewModel) {
    val activity = LocalActivity.current
    var refused by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        // Android stops asking after two refusals. Then only the settings can help.
        refused = !granted && activity?.shouldShowRequestPermissionRationale(model.permission) == false
        model.send(LibraryAction.PermissionChanged)
    }
    Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().border(1.dp, Line).padding(12.dp), Arrangement.spacedBy(12.dp)) {
        BasicText(stringResource(R.string.permission_needed), style = Body)
        if (!refused) TextButton(stringResource(R.string.allow_access)) { request.launch(model.permission) }
        else TextButton(stringResource(R.string.open_settings)) {
            activity?.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
        }
    }
}

/** [queue] gets null to play now, true for next and false for last. */
@Composable
private fun SelectionBar(count: Int, send: (LibraryAction) -> Unit, queue: (next: Boolean?) -> Unit) {
    Row(
        Modifier.background(Raised).horizontalScroll(rememberScrollState()).padding(12.dp), Arrangement.spacedBy(4.dp),
        Alignment.CenterVertically,
    ) {
        Line(pluralStringResource(R.plurals.selected, count, count), Mono, Modifier.padding(end = 8.dp))
        TextButton(stringResource(R.string.play)) { queue(null) }
        TextButton(stringResource(R.string.play_next)) { queue(true) }
        TextButton(stringResource(R.string.add_to_queue)) { queue(false) }
        TextButton(stringResource(R.string.select_all)) { send(LibraryAction.SelectAll) }
        TextButton(stringResource(R.string.clear_selection)) { send(LibraryAction.ClearSelection) }
    }
}

@Composable
private fun SortPanel(model: LibraryViewModel, ui: LibraryUi, modifier: Modifier) {
    val songOrders by model.songOrders.collectAsStateWithLifecycle()
    val groupOrders by model.groupOrders.collectAsStateWithLifecycle()
    LazyColumn(modifier.fillMaxWidth().padding(12.dp)) {
        item {
            TextButton(stringResource(R.string.library)) { model.send(LibraryAction.Back) }
            BasicText(stringResource(R.string.sort_help), Modifier.padding(vertical = 12.dp), style = Small)
        }
        if (ui.songs != null) items(SongSort.entries) { by -> SortRow(by.label, songOrders, by) { model.send(LibraryAction.SortSongs(by)) } }
        else items(GroupSort.entries) { by -> SortRow(by.label, groupOrders, by) { model.send(LibraryAction.SortGroups(by)) } }
    }
}

@Composable
private fun <T> SortRow(label: Int, orders: List<Order<T>>, by: T, onClick: () -> Unit) {
    val level = orders.indexOfFirst { it.by == by }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically,
    ) {
        Line(stringResource(label), if (level < 0) Body.copy(color = Muted) else Body)
        if (level >= 0) Line(stringResource(if (orders[level].descending) R.string.descending else R.string.ascending, level + 1), Mono)
    }
}

@Composable
private fun SourcesPanel(model: LibraryViewModel, ui: LibraryUi, modifier: Modifier) {
    val broken by model.broken.collectAsState(emptyList())
    val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { it?.let { tree -> model.send(LibraryAction.AddFolder(tree)) } }
    LazyColumn(modifier.fillMaxWidth().padding(12.dp)) {
        item {
            TextButton(stringResource(R.string.library)) { model.send(LibraryAction.Back) }
            BasicText(stringResource(R.string.sources_help), Modifier.padding(vertical = 12.dp), style = Small)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(stringResource(R.string.add_folder)) { picker.launch(null) }
                TextButton(stringResource(R.string.scan_now)) { model.send(LibraryAction.Rescan) }
            }
            ScanStatus(model)
        }
        items(ui.folders) { tree ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Line(DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { "/" }, Body, Modifier.weight(1f))
                TextButton(stringResource(R.string.remove)) { model.send(LibraryAction.RemoveFolder(tree)) }
            }
        }
        if (broken.isNotEmpty()) item { BasicText(stringResource(R.string.broken_files), Modifier.padding(top = 24.dp), style = Body) }
        items(broken) { file ->
            Column(Modifier.padding(top = 12.dp)) {
                Line("${file.folder}/${file.name}", Mono)
                BasicText(stringResource(if (file.problem == Problem.DRM) R.string.problem_drm else R.string.problem_unreadable), style = Small)
            }
        }
    }
}

@Composable
private fun NowPlayingBar(connection: PlayerConnection, onOpen: () -> Unit) {
    val state by connection.state.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().background(Raised).padding(12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            state.title?.let { Line(it) }
            (state.error?.let { stringResource(R.string.playback_failed, it) } ?: state.artist)?.let { Line(it, Small) }
        }
        if (state.count > 0) TextButton(stringResource(if (state.showPlay) R.string.play else R.string.pause)) {
            connection.send(PlayerAction.PlayPause)
        }
        TextButton(stringResource(R.string.queue), onClick = onOpen)
    }
}

private val Tab.label get() = when (this) {
    Tab.SONGS -> R.string.tab_songs
    Tab.ALBUMS -> R.string.tab_albums
    Tab.ARTISTS -> R.string.tab_artists
    Tab.ALBUM_ARTISTS -> R.string.tab_album_artists
    Tab.GENRES -> R.string.tab_genres
    Tab.FOLDERS -> R.string.tab_folders
    Tab.YEARS -> R.string.tab_years
    Tab.RECENT -> R.string.tab_recent
    Tab.MOST_PLAYED -> R.string.tab_most_played
}

private val GroupKind.unknown get() = when (this) {
    GroupKind.ALBUM -> R.string.unknown_album
    GroupKind.ARTIST, GroupKind.ALBUM_ARTIST -> R.string.unknown_artist
    GroupKind.GENRE -> R.string.unknown_genre
    GroupKind.YEAR -> R.string.unknown_year
    GroupKind.FOLDER -> R.string.unknown_file
}

private val SongSort.label get() = when (this) {
    SongSort.TITLE -> R.string.sort_title
    SongSort.ARTIST -> R.string.sort_artist
    SongSort.ALBUM -> R.string.sort_album
    SongSort.TRACK_NUMBER -> R.string.sort_track_number
    SongSort.YEAR -> R.string.sort_year
    SongSort.DURATION -> R.string.sort_duration
    SongSort.FORMAT -> R.string.sort_format
    SongSort.FILE_NAME -> R.string.sort_file_name
    SongSort.ADDED -> R.string.sort_added
    SongSort.PLAYS -> R.string.sort_plays
}

private val GroupSort.label get() = when (this) {
    GroupSort.NAME -> R.string.sort_name
    GroupSort.SONGS -> R.string.sort_songs
    GroupSort.DURATION -> R.string.sort_duration
    GroupSort.YEAR -> R.string.sort_year
    GroupSort.ADDED -> R.string.sort_added
}
