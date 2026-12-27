// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.delay

// Plain Phase 1 screen for exercising playback. The designed UI replaces it in Phase 3.
private val Surface = Color(0xFF0B0C0E)
private val Line = Color(0xFF2A2D31)
private val Muted = Color(0xFF8A8D91)
private val Body = TextStyle(color = Color.White, fontSize = 15.sp)
private val Mono = Body.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp)

@Composable
fun PlayerScreen(connection: PlayerConnection) {
    val state by connection.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) {
        if (it.isNotEmpty()) connection.send(PlayerAction.AddFiles(it))
    }
    Column(Modifier.fillMaxSize().background(Surface).safeDrawingPadding().padding(12.dp)) {
        Wordmark()
        // Many formats here have no registered MIME type, so the picker cannot filter by audio.
        TextButton(stringResource(R.string.add_files), Modifier.padding(vertical = 12.dp)) { picker.launch(arrayOf("*/*")) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.titles.isEmpty()) BasicText(stringResource(R.string.queue_empty), style = Body.copy(color = Muted))
            else Queue(state) { connection.send(PlayerAction.PlayItem(it)) }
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
private fun Wordmark() {
    val gray = stringResource(R.string.brand_gray)
    val white = stringResource(R.string.brand_white)
    BasicText(
        buildAnnotatedString {
            withStyle(SpanStyle(color = Muted)) { append(gray) }
            withStyle(SpanStyle(color = Color.White)) { append(white) }
        },
        style = Body.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    )
}

@Composable
private fun Queue(state: PlayerState, onClick: (Int) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(state.titles) { index, title ->
            BasicText(
                title ?: stringResource(R.string.unknown_file),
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

@Composable
private fun TextButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.border(1.dp, Line).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
        Alignment.Center,
    ) { BasicText(label, style = Mono) }
}

private fun time(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}
