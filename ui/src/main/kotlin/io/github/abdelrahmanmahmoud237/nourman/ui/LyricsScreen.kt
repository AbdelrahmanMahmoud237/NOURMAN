// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.LyricsSource
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Backdrop
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Sync
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance
import kotlinx.coroutines.delay

/** The lyrics of the song that plays, over the whole screen. It is dragged up over the player and down again. */
@Composable
fun LyricsScreen(connection: PlayerConnection, model: LyricsViewModel, state: PlayerState, progress: Progress, sheet: SheetState) {
    val ui by model.state.collectAsStateWithLifecycle()
    val editor by model.editor.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    var designing by rememberSaveable { mutableStateOf(false) }
    val look = ui.look ?: return Box(Modifier.fillMaxSize().background(Nour.colors.surface))
    BackHandler(designing && sheet.isOpen) { designing = false }
    BackHandler(editor != null && sheet.isOpen) { model.send(LyricsAction.Leave) }
    if (notice != null) LaunchedEffect(notice) { delay(5000); model.send(LyricsAction.ForgetNotice) }
    editor?.let { return LyricsEditor(connection, model, it, ui, state, progress, notice) }

    Box(Modifier.fillMaxSize().then(if (state.isPlaying && sheet.isOpen) Modifier.keepScreenOn() else Modifier)) {
        Background(look, state.current?.art)
        BoxWithConstraints(Modifier.fillMaxSize().dragsSheet(sheet).statusBarsPadding().navigationBarsPadding().sidesPadding()) {
            val wide = maxWidth > maxHeight
            val lines = @Composable { modifier: Modifier ->
                val lyrics = ui.lyrics?.lyrics
                if (lyrics == null || lyrics.isEmpty) NoLyrics(model, ui, modifier)
                else {
                    val position = rememberLyricsPosition(connection, state, progress, lyrics, ui.delayMs) { !sheet.restsClosed }
                    val list = remember(lyrics) { androidx.compose.foundation.lazy.LazyListState() }
                    LyricsLines(
                        lyrics, look, position, list, { connection.send(PlayerAction.SeekTo(it + ui.delayMs)) }, modifier.clipToBounds(), sheet.listConnection,
                        rememberEntrance(sheet.hasCome()),
                    )
                }
            }
            val below = @Composable { modifier: Modifier ->
                if (designing) LookPanel(model, ui, modifier) { designing = false }
                else Column(modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), Arrangement.Bottom) {
                    Timeline(progress, null) { connection.send(PlayerAction.SeekTo(it)) }
                    Transport(state, LocalCustom.current.controls.shown - Control.FAVORITE, null, {}, connection::send)
                }
            }
            val height = maxHeight
            Column {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(Icons.Down, stringResource(R.string.close_lyrics), onClick = sheet::close)
                    NoticeText(notice, Modifier.weight(1f))
                    if (ui.songId != null) IconButton(Icons.Edit, stringResource(R.string.edit_lyrics)) { model.send(LyricsAction.Edit) }
                    IconButton(
                        Icons.Appearance, stringResource(R.string.lyrics_look), tint = if (designing) Nour.colors.accent else Nour.colors.text,
                        state = stringResource(if (designing) R.string.on else R.string.off),
                    ) { designing = !designing }
                }
                if (wide) Row(Modifier.weight(1f)) {
                    lines(Modifier.weight(1.15f).fillMaxHeight())
                    below(Modifier.weight(1f).fillMaxHeight())
                } else {
                    lines(Modifier.weight(1f).fillMaxWidth())
                    below(if (designing) Modifier.fillMaxWidth().heightIn(max = height * 0.52f) else Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
internal fun NoticeText(notice: Notice?, modifier: Modifier) {
    val text = when (notice) {
        Notice.FONT_UNREADABLE -> R.string.font_unreadable
        Notice.FILE_UNREADABLE -> R.string.lyrics_unreadable
        Notice.EXPORTED -> R.string.exported
        Notice.EXPORT_FAILED -> R.string.export_failed
        Notice.NOT_SAVED -> R.string.not_saved
        null -> return Spacer(modifier)
    }
    Text(stringResource(text), modifier.semantics { liveRegion = LiveRegionMode.Polite }, Nour.type.small, Nour.colors.muted, lines = 2)
}

@Composable
private fun Background(look: LyricsLook, art: String?) = when {
    look.style.backdrop == Backdrop.COLOR -> Box(Modifier.fillMaxSize().background(look.background))
    look.style.backdrop == Backdrop.COVER && art != null -> {
        Cover(art, Covers.Size.FULL)
        // Enough of the surface color to read the text on any cover.
        Box(Modifier.fillMaxSize().background(Nour.colors.surface.copy(alpha = 0.85f)))
    }
    else -> Box(Modifier.fillMaxSize().nightSky(fogTop = 190.dp, fog = 0.2f))
}

@Composable
private fun NoLyrics(model: LyricsViewModel, ui: LyricsUi, modifier: Modifier) {
    val picker = rememberLauncherForActivityResult(OpenDocument()) { it?.let { uri -> model.send(LyricsAction.ImportFile(uri)) } }
    Column(modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
        BasicText(
            stringResource(if (ui.songId == null) R.string.lyrics_not_in_library else R.string.no_lyrics),
            style = Nour.type.display.copy(color = Nour.colors.muted, fontSize = Nour.type.display.fontSize * 0.6f, lineHeight = Nour.type.display.lineHeight * 0.65f),
        )
        if (ui.songId != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(stringResource(R.string.write_lyrics), icon = Icons.Edit) { model.send(LyricsAction.Edit) }
            // Android has no type for LRC files, so the picker cannot filter them.
            TextButton(stringResource(R.string.open_lyrics_file)) { picker.launch(arrayOf("*/*")) }
            if (ui.lyrics?.others == true) TextButton(stringResource(R.string.use_file_lyrics)) { model.send(LyricsAction.UseFile) }
        }
    }
}

/** The way to the lyrics: the line that is sung, and the next one. Tap it or pull it up. */
@Composable
internal fun LyricsStrip(
    connection: PlayerConnection, state: PlayerState, progress: Progress, lyrics: Lyrics, delayMs: Int, sheet: SheetState, shown: () -> Boolean,
) {
    val position = rememberLyricsPosition(connection, state, progress, lyrics, delayMs, shown)
    val texts = remember(lyrics) { lyrics.lines.indices.filter { lyrics.lines[it].text.isNotBlank() } }
    val start by remember(lyrics) { derivedStateOf { lyrics.activeStart(position.value) } }
    val current = lyrics.lines.indexOfFirst { it.startMs != null && it.startMs == start }
    val sung = lyrics.lines.getOrNull(current)?.text?.isNotBlank() == true
    val first = if (sung) current else texts.firstOrNull { it > current }
    val second = texts.firstOrNull { first != null && it > first }
    Row(
        Modifier.fillMaxWidth().lineAbove().dragsSheet(sheet).clickable(onClickLabel = stringResource(R.string.open_lyrics), onClick = sheet::open)
            .heightIn(min = 76.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                first?.let { lyrics.lines[it].text }.orEmpty(), Modifier.fillMaxWidth(), Nour.type.large,
                if (sung || lyrics.sync == Sync.NONE) Nour.colors.text else Nour.colors.muted,
            )
            Text(second?.let { lyrics.lines[it].text }.orEmpty(), Modifier.fillMaxWidth(), Nour.type.large, Nour.colors.muted)
        }
        Icon(Icons.Up)
    }
}

internal val LyricsSource.label get() = when (this) {
    LyricsSource.USER -> R.string.lyrics_from_user
    LyricsSource.FILE -> R.string.lyrics_from_file
    LyricsSource.TAGS -> R.string.lyrics_from_tags
}
