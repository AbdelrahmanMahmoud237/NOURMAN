// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Draft
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow

/** Edits the text and the times of lyrics. Nothing is saved before the user says so. */
@Composable
internal fun LyricsEditor(
    connection: PlayerConnection, model: LyricsViewModel, editor: Editor, ui: LyricsUi, state: PlayerState, progress: Progress, notice: Notice?,
) {
    val send = model::send
    val wide = isWide()
    val pages = @Composable {
        Choice(stringResource(R.string.edit_text), !editor.timing) { send(LyricsAction.SetTiming(false)) }
        Choice(stringResource(R.string.edit_timing), editor.timing) { send(LyricsAction.SetTiming(true)) }
    }
    Column(
        Modifier.fillMaxSize().background(Nour.colors.surface).pointerInput(Unit) { }.statusBarsPadding().navigationBarsPadding().imePadding().sidesPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.Close, stringResource(R.string.close_editor)) { send(LyricsAction.Leave) }
            if (wide) Row(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) { pages() }
            // Another song may play by now, or the app was closed while this was edited.
            val other by produceState<String?>(null, editor.songId, state.current?.songId) { value = if (state.current?.songId == editor.songId) null else model.title(editor.songId) }
            if (notice == null && other != null) Text(other!!, Modifier.weight(1f), Nour.type.small, Nour.colors.muted, lines = 2) else NoticeText(notice, Modifier.weight(1f))
            IconButton(Icons.Undo, stringResource(R.string.undo), enabled = editor.history.canUndo) { send(LyricsAction.Undo) }
            IconButton(Icons.Redo, stringResource(R.string.redo), enabled = editor.history.canRedo) { send(LyricsAction.Redo) }
            TextButton(stringResource(R.string.save), Modifier.padding(horizontal = 8.dp)) { send(LyricsAction.Save) }
        }
        if (editor.leaving || editor.restoring) Row(
            Modifier.fillMaxWidth().background(Nour.colors.raised).lineAbove().lineBelow().padding(horizontal = 20.dp, vertical = 8.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Text(stringResource(if (editor.leaving) R.string.discard_changes else R.string.delete_own_lyrics), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Assertive }, Nour.type.small, lines = 2)
            TextButton(stringResource(if (editor.leaving) R.string.discard else R.string.delete)) { send(if (editor.leaving) LyricsAction.Discard else LyricsAction.UseFile) }
            TextButton(stringResource(R.string.keep_editing)) { send(LyricsAction.StayInEditor) }
        }
        if (wide) Spacer(Modifier.fillMaxWidth().lineBelow())
        else Row(Modifier.fillMaxWidth().lineBelow().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { pages() }
        if (editor.timing) Timing(connection, send, editor, ui.delayMs, state, progress, Modifier.weight(1f))
        else TextPage(send, editor, ui, Modifier.weight(1f), exportName(state, editor))
    }
}

private fun exportName(state: PlayerState, editor: Editor): String {
    val song = state.current?.takeIf { it.songId == editor.songId }
    return (listOfNotNull(song?.artist, song?.title).joinToString(" - ").ifEmpty { "lyrics" }).replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_") + ".lrc"
}

@Composable
private fun TextPage(send: (LyricsAction) -> Unit, editor: Editor, ui: LyricsUi, modifier: Modifier, exportName: String) {
    val open = rememberLauncherForActivityResult(OpenDocument()) { it?.let { uri -> send(LyricsAction.ImportFile(uri)) } }
    // A plain binary type, because Android would add ".txt" to the name otherwise.
    val export = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { it?.let { uri -> send(LyricsAction.Export(uri)) } }
    // Kept here as well: the field must show each letter at once. Undo and imports replace it from outside.
    var field by remember { mutableStateOf(TextFieldValue(editor.draft.text)) }
    if (field.text != editor.draft.text) field = TextFieldValue(editor.draft.text, TextRange(editor.draft.text.length.coerceAtMost(field.selection.end)))
    val hint = stringResource(R.string.lyrics_hint)
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
            if (field.text.isEmpty()) BasicText(hint, style = Nour.type.large.copy(color = Nour.colors.muted))
            BasicTextField(
                field, { new -> val changed = new.text != field.text; field = new; if (changed) send(LyricsAction.SetText(new.text)) },
                Modifier.fillMaxWidth().heightIn(min = 240.dp).semantics { contentDescription = hint },
                textStyle = Nour.type.large.copy(color = Nour.colors.text, textAlign = TextAlign.Start), cursorBrush = SolidColor(Nour.colors.accent),
            )
        }
        // While somebody types, a small screen has no room for anything but the words.
        val density = LocalDensity.current
        val keyboard = WindowInsets.ime
        val typing by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
        if (!typing) Column(Modifier.fillMaxWidth().background(Nour.colors.raised).lineAbove().padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
            ui.lyrics?.let { Text(stringResource(it.source.label), style = Nour.type.small, color = Nour.colors.muted) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(stringResource(R.string.open_lyrics_file)) { open.launch(arrayOf("*/*")) }
                TextButton(stringResource(R.string.export_lrc)) { export.launch(exportName) }
                if (ui.lyrics?.others == true) TextButton(stringResource(R.string.use_file_lyrics)) { send(LyricsAction.UseFile) }
            }
        }
    }
}

@Composable
private fun Timing(
    connection: PlayerConnection, send: (LyricsAction) -> Unit, editor: Editor, delayMs: Int, state: PlayerState, progress: Progress, modifier: Modifier,
) {
    val draft = editor.draft
    val plays = state.current?.songId == editor.songId
    val list = rememberLazyListState((draft.line - 2).coerceAtLeast(0))
    LaunchedEffect(draft.line) {
        // Keeps the marked line where the eyes are, with the lines before it in sight.
        val seen = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == draft.line }
        if (seen == null || seen.offset > list.layoutInfo.viewportSize.height / 2 || seen.offset < 0) (draft.line - 2).coerceAtLeast(0).let { if (Nour.calm) list.scrollToItem(it) else list.animateScrollToItem(it) }
    }
    fun playFrom(ms: Long) = connection.send(PlayerAction.SeekTo((ms + delayMs).coerceAtLeast(0)))
    // Large text needs the whole width for the words, and must not leave the tools more room than the lines.
    val large = LocalDensity.current.fontScale > 1.3f
    val lines = @Composable { place: Modifier ->
        LazyColumn(place, list) {
            itemsIndexed(draft.lines) { index, line ->
                val marked = index == draft.line
                Column(
                    Modifier.fillMaxWidth().then(if (marked) Modifier.background(Nour.colors.raised) else Modifier)
                        .clickable(onClickLabel = stringResource(R.string.select)) { send(LyricsAction.Mark(index)) }.semantics { selected = marked }.lineBelow(),
                ) {
                    val time = @Composable { place: Modifier -> Text(line.startMs?.let(Lrc::stamp) ?: "--:--.--", place, Nour.type.mono, if (line.startMs == null) Nour.colors.muted else Nour.colors.text) }
                    val words = @Composable { place: Modifier -> BasicText(lineText(draft, index, editor.byWord), place, Nour.type.body.copy(color = if (marked) Nour.colors.text else Nour.colors.muted)) }
                    if (large) Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        time(Modifier)
                        words(Modifier)
                    } else Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        time(Modifier.widthIn(min = 84.dp))
                        words(Modifier.weight(1f))
                    }
                    if (marked && line.startMs != null) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(Icons.Play, stringResource(R.string.play_from_here), enabled = plays) { playFrom(line.startMs!!); connection.play() }
                        TextButton(stringResource(R.string.earlier, "0.1"), Modifier.padding(4.dp)) { send(LyricsAction.Change { it.nudge(index, -100) }) }
                        TextButton(stringResource(R.string.later, "0.1"), Modifier.padding(4.dp)) { send(LyricsAction.Change { it.nudge(index, 100) }) }
                        TextButton(stringResource(R.string.clear_time), Modifier.padding(4.dp)) { send(LyricsAction.Change { it.clearTime(index) }) }
                    }
                }
            }
        }
    }
    val tools = @Composable { place: Modifier ->
        Column(place.background(Nour.colors.raised).lineAbove().padding(horizontal = 20.dp)) {
            val all = @Composable {
                Choice(stringResource(R.string.by_line), !editor.byWord) { send(LyricsAction.SetByWord(false)) }
                Choice(stringResource(R.string.by_word), editor.byWord) { send(LyricsAction.SetByWord(true)) }
                TextButton(stringResource(R.string.all_earlier)) { send(LyricsAction.Change { it.shift(-100) }) }
                TextButton(stringResource(R.string.all_later)) { send(LyricsAction.Change { it.shift(100) }) }
                TextButton(stringResource(R.string.clear_times)) { send(LyricsAction.Change { it.clearTimes() }) }
            }
            if (isWide()) FlowRow(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { all() }
            else if (large) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 12.dp), Arrangement.spacedBy(8.dp)) { all() }
            else FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { all() }
            if (!plays) Text(stringResource(R.string.other_song_plays), Modifier.padding(vertical = 24.dp), Nour.type.small, Nour.colors.muted, lines = 3)
            else {
                Timeline(progress, null) { connection.send(PlayerAction.SeekTo(it)) }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    val back = stringResource(R.string.back_3_seconds)
                    TextButton(stringResource(R.string.earlier, "3"), Modifier.semantics { contentDescription = back }) { connection.send(PlayerAction.SeekBy(-3000)) }
                    IconButton(
                        if (state.showPlay) Icons.Play else Icons.Pause, stringResource(if (state.showPlay) R.string.play else R.string.pause), tint = Nour.colors.accent,
                    ) { connection.send(PlayerAction.PlayPause) }
                    TapButton(draft, editor.byWord, Modifier.weight(1f)) {
                        val ms = (connection.positionMs() - delayMs).coerceAtLeast(0)
                        send(LyricsAction.Change { if (editor.byWord) it.stampWord(ms) else it.stampLine(ms) })
                    }
                }
            }
        }
    }
    if (isWide()) Row(modifier) {
        lines(Modifier.weight(1f).fillMaxHeight())
        tools(Modifier.weight(1f).fillMaxHeight())
    } else Column(modifier) {
        lines(Modifier.weight(1f).fillMaxWidth())
        tools(Modifier.fillMaxWidth())
    }
}

/** The line, with the word that comes next in the accent color. */
@Composable
private fun lineText(draft: Draft, index: Int, byWord: Boolean): AnnotatedString {
    val line = draft.lines[index]
    val accent = SpanStyle(Nour.colors.accent)
    return buildAnnotatedString {
        append(line.text)
        if (byWord && index == draft.line) Draft.split(line.text).getOrNull(draft.word)?.let { addStyle(accent, it.first, it.last + 1) }
    }
}

/** Counts when the finger comes down and not when it leaves, because people tap on the beat. */
@Composable
private fun TapButton(draft: Draft, byWord: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val tap by rememberUpdatedState(onTap)
    val haptics = LocalHapticFeedback.current
    val line = draft.lines.getOrNull(draft.line)
    val next = if (line == null) null else if (byWord) Draft.split(line.text).getOrNull(draft.word)?.let(line.text::substring) else line.text
    var down by remember { mutableStateOf(false) }
    val label = stringResource(R.string.set_time)
    val color = if (next == null) Nour.colors.line else Nour.colors.accent
    Column(
        modifier.border(1.dp, color, Nour.shape).background(if (down) Nour.colors.line else Nour.colors.surface, Nour.shape)
            .semantics(mergeDescendants = true) { role = Role.Button; onClick(label) { tap(); true } }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    down = true
                    haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    tap()
                    waitForUpOrCancellation()
                    down = false
                }
            }.heightIn(min = 76.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        val middle = Nour.type.small.copy(textAlign = TextAlign.Center)
        Text(if (next == null) stringResource(R.string.all_timed) else label, style = middle, color = if (next == null) Nour.colors.muted else Nour.colors.accent, lines = 2)
        if (next != null) Text(next, style = Nour.type.large)
    }
}
