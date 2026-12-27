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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.BrokenFile
import io.github.abdelrahmanmahmoud237.nourman.library.Problem
import io.github.abdelrahmanmahmoud237.nourman.library.ScanState
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Glyph
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance

/** A page that is no list of music, with its name in large letters above what [content] adds. */
@Composable
internal fun PlainPage(desk: Desk, ui: LibraryUi, title: Int, help: Int? = null, list: LazyListState = rememberLazyListState(), content: LazyListScope.(Entrance) -> Unit) {
    val entrance = rememberEntrance(hasCome())
    Page(desk, ui, stringResource(title), list::gone, false, { desk.send(LibraryAction.Back) }) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = WindowInsets.ime.asPaddingValues()) {
            item {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
                    ListName(stringResource(title), null, entrance)
                    if (help != null) Help(stringResource(help), Modifier.arrives(entrance, 1, Arrivals.Rise))
                }
            }
            content(entrance)
        }
    }
}

/** The lists that are not in the bar, and everything that is no music. */
@Composable
internal fun MorePage(desk: Desk, ui: LibraryUi) {
    val open by desk.model.importCount.collectAsState(0)
    val others = LocalCustom.current.tabs.shown - ui.bar.toSet()
    val whole = AppFile.isWhole(LocalContext.current)
    PlainPage(desk, ui, R.string.more) { entrance ->
        items(others.size, { others[it].name }) { MoreRow(others[it].icon, stringResource(others[it].label), entrance, 1 + it) { desk.send(LibraryAction.OpenTab(others[it])) } }
        item { Text("", Modifier.padding(top = 8.dp)) }
        item { MoreRow(Icons.Sound, stringResource(R.string.sound_and_sleep), entrance, 2 + others.size, onClick = desk.openSound) }
        item { MoreRow(Icons.Outputs, stringResource(R.string.outputs), entrance, 3 + others.size, onClick = desk.openOutputs) }
        desk.openNear?.let { open -> item { MoreRow(Icons.Near, stringResource(R.string.near), entrance, 4 + others.size) { open(null) } } }
        item { MoreRow(Icons.Appearance, stringResource(R.string.customize), entrance, 5 + others.size) { desk.openDesign(Target()) } }
        if (desk.model.widgets != null) item { MoreRow(Icons.Home, stringResource(R.string.widgets), entrance, 6 + others.size) { desk.send(LibraryAction.OpenScreen(Screen.WIDGETS)) } }
        item { MoreRow(Icons.Folder, stringResource(R.string.sources), entrance, 7 + others.size) { desk.send(LibraryAction.OpenScreen(Screen.SOURCES)) } }
        item {
            MoreRow(
                Icons.Lyrics, stringResource(R.string.import_lyrics), entrance, 8 + others.size, if (open > 0) pluralStringResource(R.plurals.import_open, open, open) else null,
            ) { desk.send(LibraryAction.OpenScreen(Screen.LYRICS)) }
        }
        if (whole) item { MoreRow(Icons.Share, stringResource(R.string.send_app), entrance, 9 + others.size) { desk.send(LibraryAction.OpenScreen(Screen.SEND)) } }
    }
}

@Composable
private fun MoreRow(icon: Glyph, label: String, entrance: Entrance, place: Int, detail: String? = null, onClick: () -> Unit) = EntryRow(
    label, detail, Modifier.arrives(entrance, place, Arrivals.Side), { Box(Modifier.size(28.dp), Alignment.Center) { Icon(icon, Nour.colors.muted) } },
    end = { Icon(Icons.Forward, Nour.colors.muted, 18.dp) }, onClick = onClick,
)

/** Where music is looked for, and what could not be read. */
@Composable
internal fun SourcesPage(desk: Desk, ui: LibraryUi) {
    val broken by desk.model.broken.collectAsState(emptyList())
    PlainPage(desk, ui, R.string.sources, R.string.sources_help) {
        item { SourceButtons(desk.model, desk.connection) }
        items(ui.folders) { tree ->
            Row(Modifier.fillMaxWidth().lineBelow().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { "/" }, Modifier.weight(1f))
                TextButton(stringResource(R.string.remove)) { desk.send(LibraryAction.RemoveFolder(tree)) }
            }
        }
        broken(broken)
    }
}

/** Lyrics files, and those that could belong to more than one song. */
@Composable
internal fun ImportPage(desk: Desk, ui: LibraryUi) {
    val waiting by desk.model.imports.collectAsState(emptyList())
    val list = rememberLazyListState()
    PlainPage(desk, ui, R.string.import_lyrics, R.string.import_lyrics_help, list) { lyricsImport(desk.model, waiting, list) }
}

/** What an imported playlist named, but the library does not have. */
@Composable
internal fun MissingPage(desk: Desk, ui: LibraryUi) = PlainPage(desk, ui, R.string.missing_songs, R.string.missing_help) {
    items((ui.notice as? ListNotice.Imported)?.playlist?.missing.orEmpty()) {
        Text(it, Modifier.fillMaxWidth().lineBelow().padding(horizontal = 20.dp, vertical = 12.dp), Nour.type.small, lines = 3)
    }
}

@Composable
internal fun Help(text: String, modifier: Modifier = Modifier) = BasicText(text, modifier, Nour.type.small.copy(color = Nour.colors.muted))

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
        Text(stringResource(R.string.broken_files), Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp).semantics { heading() }, Nour.type.large, lines = 2)
    }
    items(files) { file ->
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
            Text("${file.folder}/${file.name}", style = Nour.type.mono, lines = 2)
            Help(stringResource(if (file.problem == Problem.DRM) R.string.problem_drm else R.string.problem_unreadable))
        }
    }
}

@Composable
internal fun ScanStatus(model: LibraryViewModel, modifier: Modifier = Modifier) {
    val scan by model.scan.collectAsStateWithLifecycle()
    val text = when (val s = scan) {
        is ScanState.Running -> if (s.total > 0) stringResource(R.string.scanning, s.done, s.total) else return
        is ScanState.Idle -> if (s.failed) stringResource(R.string.scan_failed) else return
    }
    BasicText(text, modifier, Nour.type.mono.copy(color = Nour.colors.muted))
}

@Composable
internal fun PermissionRequest(model: LibraryViewModel, modifier: Modifier = Modifier) {
    val activity = LocalActivity.current
    var refused by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        // Android stops asking after two refusals. Then only the settings can help.
        refused = !granted && activity?.shouldShowRequestPermissionRationale(model.permission) == false
        model.send(LibraryAction.PermissionChanged)
    }
    Column(modifier.fillMaxWidth().border(1.dp, Nour.colors.line, Nour.shape).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        BasicText(stringResource(R.string.permission_needed), style = Nour.type.body.copy(color = Nour.colors.text))
        if (!refused) TextButton(stringResource(R.string.allow_access)) { request.launch(model.permission) }
        else TextButton(stringResource(R.string.open_settings)) {
            activity?.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
        }
    }
}
