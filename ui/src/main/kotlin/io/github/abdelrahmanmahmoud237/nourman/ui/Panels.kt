// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.BrokenFile
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.GroupSort
import io.github.abdelrahmanmahmoud237.nourman.library.Order
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Problem
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.ScanState
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow

/** Sorting, music folders and the other lists. They take the place of the list. */
@Composable
internal fun Panels(model: LibraryViewModel, ui: LibraryUi, connection: PlayerConnection, modifier: Modifier, onOpenSound: () -> Unit, onDesign: () -> Unit) {
    val songOrders by model.songOrders.collectAsStateWithLifecycle()
    val groupOrders by model.groupOrders.collectAsStateWithLifecycle()
    val columns by model.columns.collectAsStateWithLifecycle()
    val broken by model.broken.collectAsState(emptyList())
    val waiting by model.imports.collectAsState(emptyList())
    val open by model.importCount.collectAsState(0)
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val vibes by model.vibes.collectAsState(emptyList())
    val list = rememberLazyListState()
    val others = LocalCustom.current.tabs.shown - ui.bar.toSet()
    LazyColumn(modifier.fillMaxWidth(), list, contentPadding = WindowInsets.ime.asPaddingValues()) {
        when (ui.panel) {
            Panel.SORT -> {
                heading(model, R.string.sort, R.string.sort_help)
                if (ui.songs != null) items(if (ui.place != null) SongSort.entries else Rules.SORTS) { by -> SortRow(by.label, songOrders, by) { model.send(LibraryAction.SortSongs(by)) } }
                else items(GroupSort.entries) { by -> SortRow(by.label, groupOrders, by) { model.send(LibraryAction.SortGroups(by)) } }
                if (ui.songs == null && ui.tab.kind == GroupKind.ALBUM) item { ColumnChoice(columns) { model.send(LibraryAction.SetColumns(it)) } }
            }
            Panel.SOURCES -> {
                heading(model, R.string.sources, R.string.sources_help)
                item { SourceButtons(model, connection) }
                items(ui.folders) { tree ->
                    Row(Modifier.fillMaxWidth().lineBelow().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Text(DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { "/" }, Modifier.weight(1f))
                        TextButton(stringResource(R.string.remove)) { model.send(LibraryAction.RemoveFolder(tree)) }
                    }
                }
                broken(broken)
            }
            Panel.MORE -> {
                heading(model, R.string.more, null)
                items(listOf(R.string.sound_and_sleep to onOpenSound, R.string.customize to onDesign)) { (label, open) ->
                    Row(
                        Modifier.fillMaxWidth().clickable(onClick = open).lineBelow().heightIn(min = Nour.row).padding(horizontal = 20.dp),
                        Arrangement.SpaceBetween, Alignment.CenterVertically,
                    ) {
                        Text(stringResource(label))
                        Icon(Icons.Forward, Nour.colors.muted)
                    }
                }
                items(others) { tab ->
                    Row(
                        Modifier.fillMaxWidth().clickable { model.send(LibraryAction.OpenTab(tab)) }.lineBelow().heightIn(min = Nour.row).padding(horizontal = 20.dp),
                        Arrangement.SpaceBetween, Alignment.CenterVertically,
                    ) {
                        Text(stringResource(tab.label), color = if (tab == ui.tab) Nour.colors.accent else Nour.colors.text)
                        Icon(Icons.Forward, Nour.colors.muted)
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { model.send(LibraryAction.Show(Panel.LYRICS)) }.lineBelow().heightIn(min = Nour.row).padding(horizontal = 20.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.import_lyrics), Modifier.weight(1f))
                        if (open > 0) Text(pluralStringResource(R.plurals.import_open, open, open), style = Nour.type.small, color = Nour.colors.muted)
                        Icon(Icons.Forward, Nour.colors.muted)
                    }
                }
            }
            Panel.LYRICS -> {
                heading(model, R.string.import_lyrics, R.string.import_lyrics_help)
                lyricsImport(model, waiting, list)
            }
            Panel.ADD_TO -> { heading(model, R.string.add_to_playlist, null); addTo(model, ui, playlists.orEmpty()) }
            Panel.NAME -> ui.draft?.let {
                heading(model, if (it.kind == PlaylistKind.FOLDER) R.string.new_folder else R.string.new_playlist, null)
                item { DraftName(it, model::send) }
            }
            Panel.RULES -> ui.draft?.let { if (it.vibe) heading(model, R.string.vibe, R.string.vibe_help) else heading(model, R.string.smart_playlist, R.string.smart_help); rules(model, it) }
            Panel.OPTIONS -> ui.options?.let { heading(model, it.name, null); options(model, it, playlists.orEmpty()) }
            Panel.VIBES -> {
                heading(model, R.string.vibes_of_song, null)
                vibesOf(model, ui.adding, vibes)
            }
            Panel.MISSING -> {
                heading(model, R.string.missing_songs, R.string.missing_help)
                items((ui.notice as? ListNotice.Imported)?.playlist?.missing.orEmpty()) {
                    Text(it, Modifier.fillMaxWidth().lineBelow().padding(horizontal = 20.dp, vertical = 12.dp), Nour.type.small, lines = 3)
                }
            }
            Panel.SEARCH, null -> Unit
        }
    }
}

private fun LazyListScope.heading(model: LibraryViewModel, title: Any, help: Int?) = item {
    IconButton(Icons.Back, stringResource(R.string.back), Modifier.padding(4.dp)) { model.send(LibraryAction.Back) }
    Text(if (title is Int) stringResource(title) else "$title", Modifier.padding(horizontal = 20.dp).semantics { heading() }, Nour.type.display)
    if (help != null) Help(stringResource(help), Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp))
    Text("", Modifier.padding(bottom = 4.dp), Nour.type.small)
}

@Composable
internal fun Help(text: String, modifier: Modifier = Modifier) = BasicText(text, modifier, Nour.type.small.copy(color = Nour.colors.muted))

@Composable
private fun <T> SortRow(label: Int, orders: List<Order<T>>, by: T, onClick: () -> Unit) {
    val level = orders.indexOfFirst { it.by == by }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).lineBelow().heightIn(min = 52.dp).padding(horizontal = 20.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically,
    ) {
        Text(stringResource(label), color = if (level < 0) Nour.colors.muted else Nour.colors.text)
        if (level >= 0) Text(
            stringResource(if (orders[level].descending) R.string.descending else R.string.ascending, level + 1), style = Nour.type.mono,
            color = if (level == 0) Nour.colors.accent else Nour.colors.muted,
        )
    }
}

/** The same as pinching the grid. */
@Composable
private fun ColumnChoice(columns: Int, onChange: (Int) -> Unit) {
    Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 24.dp, bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.covers_per_row), Modifier.weight(1f))
            IconButton(Icons.Remove, stringResource(R.string.fewer), enabled = columns > Columns.first) { onChange(columns - 1) }
            Text("$columns", Modifier.padding(horizontal = 8.dp), Nour.type.mono, Nour.colors.accent)
            IconButton(Icons.Add, stringResource(R.string.more_covers), enabled = columns < Columns.last) { onChange(columns + 1) }
        }
        Help(stringResource(R.string.covers_per_row_help))
    }
}

@Composable
private fun SourceButtons(model: LibraryViewModel, connection: PlayerConnection) {
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { it?.let { tree -> model.send(LibraryAction.AddFolder(tree)) } }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) connection.send(PlayerAction.AddFiles(it)) }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(stringResource(R.string.add_folder), icon = Icons.Add) { folder.launch(null) }
            TextButton(stringResource(R.string.scan_now)) { model.send(LibraryAction.Rescan) }
            // Many formats here have no registered MIME type, so the picker cannot filter by audio.
            TextButton(stringResource(R.string.play_files), icon = Icons.Play) { files.launch(arrayOf("*/*")) }
        }
        ScanStatus(model)
    }
}

private fun LazyListScope.broken(files: List<BrokenFile>) {
    if (files.isNotEmpty()) item {
        Text(stringResource(R.string.broken_files), Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp).semantics { heading() }, Nour.type.large)
    }
    items(files) { file ->
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
            Text("${file.folder}/${file.name}", style = Nour.type.mono, lines = 2)
            Help(stringResource(if (file.problem == Problem.DRM) R.string.problem_drm else R.string.problem_unreadable))
        }
    }
}

@Composable
internal fun ScanStatus(model: LibraryViewModel) {
    val scan by model.scan.collectAsStateWithLifecycle()
    val text = when (val s = scan) {
        is ScanState.Running -> if (s.total > 0) stringResource(R.string.scanning, s.done, s.total) else return
        is ScanState.Idle -> if (s.failed) stringResource(R.string.scan_failed) else return
    }
    BasicText(text, style = Nour.type.mono.copy(color = Nour.colors.muted))
}

@Composable
internal fun PermissionRequest(model: LibraryViewModel) {
    val activity = LocalActivity.current
    var refused by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        // Android stops asking after two refusals. Then only the settings can help.
        refused = !granted && activity?.shouldShowRequestPermissionRationale(model.permission) == false
        model.send(LibraryAction.PermissionChanged)
    }
    Column(
        Modifier.fillMaxWidth().padding(end = 16.dp).border(1.dp, Nour.colors.line, Nour.shape).padding(16.dp), Arrangement.spacedBy(12.dp),
    ) {
        BasicText(stringResource(R.string.permission_needed), style = Nour.type.body.copy(color = Nour.colors.text))
        if (!refused) TextButton(stringResource(R.string.allow_access)) { request.launch(model.permission) }
        else TextButton(stringResource(R.string.open_settings)) {
            activity?.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
        }
    }
}
