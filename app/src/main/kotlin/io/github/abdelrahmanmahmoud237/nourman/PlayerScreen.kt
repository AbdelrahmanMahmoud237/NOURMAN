// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

// Plain screen for the queue. The designed player replaces it in Phase 3.
@Composable
fun PlayerScreen(connection: PlayerConnection, onClose: () -> Unit) {
    val state by connection.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) {
        if (it.isNotEmpty()) connection.send(PlayerAction.AddFiles(it))
    }
    Column(Modifier.fillMaxSize().background(Surface).safeDrawingPadding().padding(12.dp)) {
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(stringResource(R.string.library), onClick = onClose)
            // Many formats here have no registered MIME type, so the picker cannot filter by audio.
            TextButton(stringResource(R.string.add_files)) { picker.launch(arrayOf("*/*")) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.count == 0) BasicText(stringResource(R.string.queue_empty), style = Body.copy(color = Muted))
            else Queue(connection, state) { connection.send(PlayerAction.PlayItem(it)) }
        }
        state.error?.let { BasicText(stringResource(R.string.playback_failed, it), style = Body) }
        Position(connection, state)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(stringResource(R.string.previous)) { connection.send(PlayerAction.Previous) }
            TextButton(stringResource(R.string.seek_back)) { connection.send(PlayerAction.SeekBy(-10_000)) }
            TextButton(stringResource(if (state.showPlay) R.string.play else R.string.pause)) {
                connection.send(PlayerAction.PlayPause)
            }
            TextButton(stringResource(R.string.seek_forward)) { connection.send(PlayerAction.SeekBy(10_000)) }
            TextButton(stringResource(R.string.next)) { connection.send(PlayerAction.Next) }
        }
    }
}

@Composable
private fun Queue(connection: PlayerConnection, state: PlayerState, onClick: (Int) -> Unit) {
    // Starts at the current song: a queue can hold thousands.
    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(state.currentIndex.coerceAtLeast(0))) {
        items(state.count) { index ->
            BasicText(
                connection.titleAt(index) ?: stringResource(R.string.unknown_file),
                Modifier.fillMaxWidth().clickable { onClick(index) }.heightIn(min = 48.dp).padding(vertical = 14.dp),
                style = Body.copy(color = if (index == state.currentIndex) Color.White else Muted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Position(connection: PlayerConnection, state: PlayerState) {
    val position by produceState(connection.positionMs(), state) {
        while (true) {
            value = connection.positionMs()
            if (!state.isPlaying) break
            delay(500)
        }
    }
    BasicText("${time(position)} / ${state.durationMs?.let(::time) ?: "--:--"}", Modifier.padding(vertical = 12.dp), style = Mono)
}
