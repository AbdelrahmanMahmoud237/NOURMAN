// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.GroupSort
import io.github.abdelrahmanmahmoud237.nourman.library.Order
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance

/**
 * What is laid over everything for a while: orders, playlists to add to, names, rules. It comes up from below while the page
 * behind goes dark, and goes away when it is pulled down, when the page behind is tapped, or with the back key.
 */
@Composable
internal fun Drawer(model: LibraryViewModel, sheet: SheetState, onTop: Boolean, onNear: ((List<Long>?) -> Unit)? = null) {
    val state by model.state.collectAsStateWithLifecycle()
    val open = state.panel != null
    // What it showed stays on it while it goes down.
    var shown by remember { mutableStateOf(state) }
    if (open) shown = state
    LaunchedEffect(open) { if (open) sheet.open() else sheet.close() }
    LaunchedEffect(sheet.isOpen) { if (!sheet.isOpen && model.state.value.panel != null) model.send(LibraryAction.ClosePanel) }
    if (!open && sheet.restsClosed) return
    val panel = shown.panel ?: return
    Risen(title(shown), sheet, onTop, onClose = { model.send(LibraryAction.ClosePanel) }) {
        key(panel, shown.draft?.kind, shown.options?.id) {
            val entrance = rememberEntrance()
            Box(Modifier.followsLists(sheet.listConnection).arrives(entrance, 0, Arrivals.Rise)) { Content(model, shown, panel, onNear) }
        }
    }
}

/** What came up from below, over a page that went dark. A tap beside it closes it, unless it is a question that wants an answer. */
@Composable
internal fun Risen(name: String, sheet: SheetState, onTop: Boolean, onClose: () -> Unit, asks: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = Nour.colors
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    // On a turned phone a keyboard leaves so little that nothing may be given away.
    val most = if (isWide()) height - WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else height * 0.88f
    val close by rememberUpdatedState(onClose)
    Box(
        Modifier.fillMaxSize().drawBehind { drawRect(colors.shadow, alpha = 0.72f * sheet.fraction) }.pointerInput(asks) { detectTapGestures { if (!asks) close() } },
        Alignment.BottomCenter,
    ) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().onSizeChanged { sheet.travel = it.height.toFloat() }
                .graphicsLayer { translationY = (1 - sheet.fraction) * size.height }.horizon(sheet, colors.raised)
                .background(colors.raised).pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = name }.holdsKeys(onTop)
                .heightIn(max = most).animateContentSize(Nour.settle()).windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
        ) {
            Row(Modifier.fillMaxWidth().dragsSheet(sheet).padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f).semantics { heading() }, Nour.type.large.copy(fontSize = Nour.type.large.fontSize * 1.18f), lines = if (asks) 3 else 1)
                IconButton(Icons.Close, stringResource(R.string.close), onClick = onClose)
            }
            content()
        }
    }
}

@Composable
private fun title(ui: LibraryUi): String = when (ui.panel) {
    Panel.SORT, null -> stringResource(R.string.sort)
    Panel.NEW -> stringResource(R.string.new_here)
    Panel.ADD_TO -> stringResource(R.string.add_to_playlist)
    Panel.NAME -> stringResource(if (ui.draft?.kind == PlaylistKind.FOLDER) R.string.new_folder else R.string.new_playlist)
    Panel.RULES -> stringResource(if (ui.draft?.vibe == true) R.string.vibe else R.string.smart_playlist)
    Panel.OPTIONS -> ui.options?.name.orEmpty()
    Panel.VIBES -> stringResource(R.string.tab_vibes)
}

@Composable
private fun Content(model: LibraryViewModel, ui: LibraryUi, panel: Panel, onNear: ((List<Long>?) -> Unit)?) {
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val vibes by model.vibes.collectAsState(emptyList())
    val songOrders by model.songOrders.collectAsStateWithLifecycle()
    val groupOrders by model.groupOrders.collectAsStateWithLifecycle()
    val columns by model.columns.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxWidth()) {
        when (panel) {
            Panel.SORT -> {
                help(R.string.sort_help)
                if (ui.songs != null) items(if (ui.place != null) SongSort.entries else Rules.SORTS) { by -> SortRow(by.label, songOrders, by) { model.send(LibraryAction.SortSongs(by)) } }
                else items(GroupSort.entries) { by -> SortRow(by.label, groupOrders, by) { model.send(LibraryAction.SortGroups(by)) } }
                if (ui.songs == null && ui.shown?.kind == GroupKind.ALBUM) item { ColumnChoice(columns) { model.send(LibraryAction.SetColumns(it)) } }
            }
            Panel.NEW -> newPlaylists(ui, model::send)
            Panel.ADD_TO -> addTo(model, ui, playlists.orEmpty(), onNear)
            Panel.NAME -> ui.draft?.let { item { DraftName(it, model::send) } }
            Panel.RULES -> ui.draft?.let { help(if (it.vibe) R.string.vibe_help else R.string.smart_help); rules(model, it) }
            Panel.OPTIONS -> ui.options?.let { options(model, it, playlists.orEmpty(), onNear) }
            Panel.VIBES -> vibesOf(model, ui.adding, vibes)
        }
        item { Spacer(Modifier.padding(bottom = 12.dp)) }
    }
}

private fun LazyListScope.help(text: Int) = item { Help(stringResource(text), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) }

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
    Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 24.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.Start, Alignment.CenterVertically) {
            Text(stringResource(R.string.covers_per_row), Modifier.weight(1f))
            IconButton(Icons.Remove, stringResource(R.string.fewer), enabled = columns > Columns.first) { onChange(columns - 1) }
            Text("$columns", Modifier.padding(horizontal = 8.dp), Nour.type.mono, Nour.colors.accent)
            IconButton(Icons.Add, stringResource(R.string.more_covers), enabled = columns < Columns.last) { onChange(columns + 1) }
        }
        Help(stringResource(R.string.covers_per_row_help))
    }
}
