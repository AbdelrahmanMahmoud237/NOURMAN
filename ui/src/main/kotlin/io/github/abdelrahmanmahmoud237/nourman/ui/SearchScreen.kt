// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.LineResult
import io.github.abdelrahmanmahmoud237.nourman.library.SearchResults
import io.github.abdelrahmanmahmoud237.nourman.library.SearchText
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance

/** How many entries of a kind show before the user asks for all. */
private const val FEW = 4

/** One field for everything: titles, artists, albums and lines of lyrics. */
@Composable
internal fun SearchScreen(desk: Desk, ui: LibraryUi, player: PlayerState) {
    val actions = rememberSongActions(desk::act)
    val results by desk.model.results.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    var allSongs by rememberSaveable(ui.search) { mutableStateOf(false) }
    val entrance = rememberEntrance(results != null && hasCome())
    // New results begin at the top, but not the old ones when somebody comes back from an album.
    var seen by remember { mutableStateOf(results) }
    LaunchedEffect(results) { if (results !== seen) { seen = results; list.scrollToItem(0) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(BarHeight).padding(start = 4.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.Back, stringResource(R.string.back)) { desk.send(LibraryAction.Back) }
            SearchField(ui.search, stringResource(R.string.search_hint), Modifier.weight(1f)) { desk.send(LibraryAction.Search(it)) }
        }
        val found = results ?: return@Column Hint(R.string.search_help)
        if (found.isEmpty) return@Column Hint(R.string.search_nothing)
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = WindowInsets.ime.asPaddingValues()) {
            songs(desk, found, allSongs, player, actions, entrance) { allSongs = true }
            groups(desk, ui, R.string.tab_artists, GroupKind.ARTIST, found.artists, entrance, 6)
            groups(desk, ui, R.string.tab_albums, GroupKind.ALBUM, found.albums, entrance, 8)
            if (found.lines.isNotEmpty()) heading(R.string.lyrics)
            items(found.lines.size, { "line ${found.lines[it].song.id}" }, { "line" }) { index ->
                LineRow(found.lines[index], found.text, Modifier.arrives(entrance, 10 + index, Arrivals.Swing)) { desk.playLine(found.lines, index, player.current?.songId) }
            }
        }
    }
}

private fun LazyListScope.songs(desk: Desk, found: SearchResults, all: Boolean, player: PlayerState, actions: SongActionMaker, entrance: Entrance, onAll: () -> Unit) {
    if (found.songs.isEmpty()) return
    heading(R.string.tab_songs)
    items(if (all) found.songs.size else minOf(FEW, found.songs.size), { "song ${found.songs[it].id}" }, { "song" }) { index ->
        val song = found.songs[index]
        val own = remember(song, actions) { actions.of(song) }
        val current = song.id == player.current?.songId
        SwipeRow(own.toEnd, own.toStart, Modifier.arrives(entrance, 1 + index, Arrivals.Swing)) {
            Row(
                Modifier.rowActions(*own.all).fillMaxWidth().clickable { desk.connection.send(PlayerAction.PlaySongs(found.songs, index)) }.lineBelow().heightIn(min = Nour.row).padding(horizontal = 20.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Box(Modifier.size(Nour.row - 14.dp).eclipsed(current)) { Cover(song.art, Covers.Size.TINY) }
                Column(Modifier.weight(1f)) {
                    Marked(song.title, found.text, Nour.type.body, current = current)
                    val artist = song.artist ?: stringResource(R.string.unknown_artist)
                    Marked(if (song.album == null) artist else "$artist, ${song.album}", found.text, Nour.type.small)
                }
                Text(time(song.durationMs), style = Nour.type.mono, color = Nour.colors.muted)
            }
        }
    }
    if (!all && found.songs.size > FEW) item {
        TextButton(stringResource(R.string.show_all, found.songs.size), Modifier.padding(horizontal = 20.dp, vertical = 12.dp), onClick = onAll)
    }
}

private fun LazyListScope.groups(desk: Desk, ui: LibraryUi, title: Int, kind: GroupKind, groups: List<Group>, entrance: Entrance, place: Int) {
    if (groups.isEmpty()) return
    heading(title)
    item("shelf $kind", "shelf") {
        val round = kind == GroupKind.ARTIST
        Shelf(groups.map { group ->
            Exhibit(
                group.key, group.art, group.name.orEmpty(), pluralStringResource(R.plurals.songs, group.songs, group.songs), round, ui.next(Place.OfGroup(kind, group)),
            ) { desk.send(LibraryAction.OpenGroup(kind, group)) }
        }, entrance, place, if (round) 104.dp else 128.dp)
    }
}

/** A line of lyrics with its song below. The time at the end is where it will play from. */
@Composable
private fun LineRow(result: LineResult, search: SearchText, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clickable(onClickLabel = stringResource(if (result.startMs == null) R.string.play else R.string.play_from_here), onClick = onClick)
        .lineBelow().heightIn(min = Nour.row).padding(horizontal = 20.dp, vertical = 8.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Marked(result.line, search, Nour.type.body, lines = 2)
        Text(listOfNotNull(result.song.title, result.song.artist).joinToString(", "), style = Nour.type.small, color = Nour.colors.muted)
    }
    result.startMs?.let { Text(time(it), style = Nour.type.mono) }
}

/** What was searched for stands out from the rest. */
@Composable
private fun Marked(text: String, search: SearchText, style: TextStyle, lines: Int = 1, current: Boolean = false) {
    val strong = SpanStyle(if (current) Nour.colors.accent else Nour.colors.text, fontWeight = FontWeight(600))
    val shown: AnnotatedString = remember(text, search, strong) {
        buildAnnotatedString {
            append(text)
            search.marks(text).forEach { addStyle(strong, it.first, it.last + 1) }
        }
    }
    BasicText(shown, style = style.copy(color = if (current) Nour.colors.accent else Nour.colors.muted), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

private fun LazyListScope.heading(title: Int) = item(contentType = "heading") {
    Text(stringResource(title), Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp).semantics { heading() }, Nour.type.large)
}

@Composable
private fun Hint(text: Int) = BasicText(stringResource(text), Modifier.padding(horizontal = 20.dp, vertical = 24.dp), Nour.type.body.copy(color = Nour.colors.muted))

/** Keeps its text itself as well: each letter must show at once, not after a trip through the model. */
@Composable
internal fun SearchField(value: String, hint: String, modifier: Modifier = Modifier, onDone: (() -> Unit)? = null, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (value.isEmpty()) focus.requestFocus() }
    Row(modifier.lineBelow(Nour.colors.muted), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            text, { text = it; onChange(it) },
            Modifier.weight(1f).focusRequester(focus).heightIn(min = 48.dp).semantics { contentDescription = hint },
            textStyle = Nour.type.large.copy(color = Nour.colors.text), singleLine = true, cursorBrush = SolidColor(Nour.colors.accent),
            // Named, because the Enter key of a real keyboard does nothing without it.
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = if (onDone == null) KeyboardActions.Default else KeyboardActions { onDone() },
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(hint, style = Nour.type.large, color = Nour.colors.muted)
                    field()
                }
            },
        )
        if (text.isNotEmpty()) IconButton(Icons.Close, stringResource(R.string.clear_text), iconSize = 18.dp) { text = ""; onChange(""); focus.requestFocus() }
    }
}
