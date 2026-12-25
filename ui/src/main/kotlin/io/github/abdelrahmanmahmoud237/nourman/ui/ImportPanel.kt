// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.ImportState
import io.github.abdelrahmanmahmoud237.nourman.library.ImportedLyrics
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import kotlinx.coroutines.delay

/** Imports lyrics files and asks about those that could belong to more than one song, or to none. */
internal fun LazyListScope.lyricsImport(model: LibraryViewModel, waiting: List<ImportedLyrics>, list: LazyListState) {
    item { ImportButtons(model, waiting.size) }
    if (waiting.isNotEmpty()) item {
        Text(stringResource(R.string.which_song), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp).semantics { heading() }, Nour.type.large)
    }
    items(waiting, { it.id }) { file -> Waiting(model, file, list, Modifier.animateItem(null, Nour.settle(), null)) }
    if (waiting.size > 1) item {
        TextButton(pluralStringResource(R.plurals.discard_files, waiting.size, waiting.size), Modifier.padding(20.dp)) { model.send(LibraryAction.DiscardImports) }
    }
}

@Composable
private fun ImportButtons(model: LibraryViewModel, waiting: Int) {
    val state by model.importState.collectAsStateWithLifecycle()
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { it?.let { tree -> model.send(LibraryAction.ImportLyricsFolder(tree)) } }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) model.send(LibraryAction.ImportLyrics(it)) }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        when (val now = state) {
            is ImportState.Running -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Text(stringResource(R.string.scanning, now.done, now.total), style = Nour.type.mono, color = Nour.colors.muted) }
                TextButton(stringResource(R.string.cancel)) { model.send(LibraryAction.CancelImport) }
            }
            is ImportState.Idle -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(stringResource(R.string.import_folder), icon = Icons.Add) { folder.launch(null) }
                    TextButton(stringResource(R.string.import_files), icon = Icons.Add) { files.launch(arrayOf("*/*")) }
                }
                now.added?.let { added ->
                    val parts = listOfNotNull(
                        pluralStringResource(R.plurals.import_added, added, added),
                        waiting.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.import_uncertain, it, it) },
                        now.unreadable.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.import_unreadable, it, it) },
                    )
                    BasicText(parts.joinToString(" "), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Nour.type.body.copy(color = Nour.colors.text))
                }
            }
        }
    }
}

@Composable
private fun Waiting(model: LibraryViewModel, file: ImportedLyrics, list: LazyListState, modifier: Modifier) {
    var searching by rememberSaveable(file.id) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().lineAbove().padding(top = 14.dp, bottom = 14.dp)) {
        Text(file.name, Modifier.padding(horizontal = 20.dp), Nour.type.mono, lines = 2)
        BasicText(file.firstLines, Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 8.dp), Nour.type.small.copy(color = Nour.colors.muted), maxLines = 2)
        if (searching) {
            // To the top, so that the keyboard leaves room for the results.
            LaunchedEffect(Unit) { list.layoutInfo.visibleItemsInfo.find { it.key == file.id }?.let { if (Nour.calm) list.scrollToItem(it.index) else list.animateScrollToItem(it.index) } }
            var text by rememberSaveable(file.id) { mutableStateOf("") }
            var found by remember { mutableStateOf(emptyList<Song>()) }
            LaunchedEffect(text) { if (text.isNotEmpty()) delay(120); found = model.findSongs(text) }
            SearchField(text, stringResource(R.string.find_song), Modifier.padding(horizontal = 20.dp)) { text = it }
            found.forEach { SongChoice(it) { model.send(LibraryAction.DecideImport(file.id, it.id)) } }
        } else file.songs.forEach { SongChoice(it) { model.send(LibraryAction.DecideImport(file.id, it.id)) } }
        FlowRow(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            if (!searching) TextButton(stringResource(R.string.another_song), icon = Icons.Search) { searching = true }
            TextButton(stringResource(R.string.do_not_use)) { model.send(LibraryAction.DecideImport(file.id, null)) }
        }
    }
}

@Composable
private fun SongChoice(song: Song, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.use_for_song), onClick = onClick).lineBelow().heightIn(min = 56.dp).padding(horizontal = 20.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(song.title)
        Text(listOfNotNull(song.artist ?: stringResource(R.string.unknown_artist), song.album).joinToString(", "), style = Nour.type.small, color = Nour.colors.muted)
    }
    Text(time(song.durationMs), style = Nour.type.mono, color = Nour.colors.muted)
    Icon(Icons.Add, Nour.colors.muted)
}
