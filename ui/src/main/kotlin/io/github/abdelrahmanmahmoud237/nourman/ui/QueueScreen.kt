// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One entry being dragged through the list. The queue itself changes only when the finger lets go: telling the player
 * about every step would resend a queue of thousands each time.
 */
@Stable
internal class Reorder(private val list: LazyListState) {
    /** The dragged entry, also while it settles into its place. */
    var key by mutableStateOf<Long?>(null)
        private set
    private var from by mutableIntStateOf(-1)
    private var to by mutableIntStateOf(-1)
    private var top by mutableFloatStateOf(0f)
    var held by mutableStateOf(false)
        private set
    /** The rows of the list that take part. A list may have a title above them. */
    var rows = 0..Int.MAX_VALUE
    val target get() = to

    /** Which entry of the queue is shown at [position]. */
    fun source(position: Int) = source(position, from, to)

    /** How far the dragged row is from the place the list gives it. */
    fun shift(): Float = row(to)?.let { top - it.offset } ?: 0f

    private fun row(index: Int) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }

    fun start(index: Int, key: Long) {
        val row = row(index) ?: return
        this.key = key
        from = index
        to = index
        top = row.offset.toFloat()
        held = true
    }

    fun drag(delta: Float) {
        top += delta
        val row = row(to) ?: return
        val middle = top + row.size / 2f
        val target = list.layoutInfo.visibleItemsInfo.firstOrNull { middle >= it.offset && middle < it.offset + it.size }?.index ?: return
        if (target == to || target !in rows) return
        // The list follows its first row by key. When that row takes part in the swap, it would scroll away with it.
        val first = list.firstVisibleItemIndex
        if (to == first || target == first) list.requestScrollToItem(first, list.firstVisibleItemScrollOffset)
        to = target
    }

    /** Scrolls while the row is held against an end of the list. */
    suspend fun scrollAtEdges() {
        while (held) {
            withFrameNanos { }
            val size = row(to)?.size ?: continue
            val end = list.layoutInfo.viewportEndOffset
            val over = when {
                top < size / 2 -> top - size / 2
                top + size * 1.5f > end -> top + size * 1.5f - end
                else -> continue
            }
            if (list.scrollBy(over.coerceIn(-size.toFloat(), size.toFloat()) * 0.15f) != 0f) drag(0f)
        }
    }

    /** [move] returns when the list shows the new order, or knows that it never will. */
    suspend fun drop(move: suspend (from: Int, to: Int) -> Unit) {
        held = false
        if (from != to) move(from, to)
        if (held) return // the next drag began already
        from = to
        row(to)?.let { row -> animate(top, row.offset.toFloat(), animationSpec = Nour.settle()) { value, _ -> top = value } }
        if (!held) key = null
    }

    companion object {
        fun source(position: Int, from: Int, to: Int) = when {
            position == to -> from
            position in from until to -> position + 1
            position in to + 1..from -> position - 1
            else -> position
        }
    }
}

@Composable
fun QueueScreen(connection: PlayerConnection, state: PlayerState, settings: PlayerSettings, sheet: SheetState) {
    // Starts near the current song: a queue can hold thousands.
    val list = rememberLazyListState((state.currentIndex - 1).coerceAtLeast(0))
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) {
        if (it.isNotEmpty()) connection.send(PlayerAction.AddFiles(it))
    }
    val entrance = rememberEntrance(sheet.hasCome())
    Column(Modifier.fillMaxSize().nightSky(fogTop = (-120).dp, fog = 0.16f).statusBarsPadding().navigationBarsPadding().sidesPadding()) {
        Row(Modifier.fillMaxWidth().dragsSheet(sheet).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.Down, stringResource(R.string.close_queue), onClick = sheet::close)
            Box(Modifier.weight(1f))
            // Many formats here have no registered MIME type, so the picker cannot filter by audio.
            IconButton(Icons.Add, stringResource(R.string.add_files), enabled = !state.follows) { picker.launch(arrayOf("*/*")) }
            IconButton(Icons.Close, stringResource(R.string.clear_queue), enabled = state.count > 0 && !state.follows) { connection.send(PlayerAction.Clear) }
        }
        Row(
            Modifier.fillMaxWidth().dragsSheet(sheet).lineBelow().padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            Arrangement.SpaceBetween, Alignment.Bottom,
        ) {
            Box(Modifier.clipToBounds()) { Text(stringResource(R.string.queue), Modifier.arrives(entrance, 0, Arrivals.Moonrise).semantics { heading() }, Nour.type.display) }
            if (state.count > 0) Text(
                stringResource(R.string.number_of, "${state.currentIndex + 1}", "${state.count}"), Modifier.padding(bottom = 8.dp).arrives(entrance, 3, Arrivals.Rise), Nour.type.mono,
                Nour.colors.muted,
            )
        }
        if (state.follows) Help(stringResource(R.string.near_queue_help), Modifier.fillMaxWidth().lineBelow().padding(horizontal = 20.dp, vertical = 12.dp))
        if (state.count == 0) BasicText(
            stringResource(R.string.queue_empty), Modifier.weight(1f).padding(20.dp), Nour.type.body.copy(color = Nour.colors.muted),
        ) else Entries(connection, state, settings, list, entrance, Modifier.weight(1f).followsLists(sheet.listConnection))
        UndoBar(connection)
    }
}

@Composable
private fun Entries(connection: PlayerConnection, state: PlayerState, settings: PlayerSettings, list: LazyListState, entrance: Entrance, modifier: Modifier) {
    val top = remember { list.firstVisibleItemIndex }
    val reorder = remember { Reorder(list) }
    reorder.rows = 0 until state.count
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var opened by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(reorder.held) { if (reorder.held) reorder.scrollAtEdges() }
    LazyColumn(modifier.fillMaxWidth(), list) {
        items(state.count, { connection.itemAt(reorder.source(it))?.key ?: -1L - it }) { position ->
            val index = reorder.source(position)
            val item = remember(index, state.queueVersion) { connection.itemAt(index) } ?: return@items
            val now by rememberUpdatedState(index)
            val dragged = reorder.key == item.key
            val up = RowAction(stringResource(R.string.move_up), Icons.Up) { connection.send(PlayerAction.Move(now, now - 1)) }.takeIf { index > 0 && !state.follows }
            val down = RowAction(stringResource(R.string.move_down), Icons.Down) { connection.send(PlayerAction.Move(now, now + 1)) }
                .takeIf { index < state.count - 1 && !state.follows }
            val remove = RowAction(stringResource(R.string.remove), Icons.Remove, removesRow = true) { connection.send(PlayerAction.Remove(now)) }.takeIf { !state.follows }
            Column(
                if (dragged) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.shift() }.background(Nour.colors.raised)
                else Modifier.animateItem(fadeInSpec = null, placementSpec = Nour.settle(), fadeOutSpec = null).arrives(entrance, 2 + (position - top).coerceAtLeast(0), Arrivals.Swing),
            ) {
                SwipeRow(remove, remove) {
                    Entry(
                        item, state, index == state.currentIndex,
                        Modifier.rowActions(up, down, remove),
                        handle = if (state.follows) null else Modifier.pointerInput(item.key) {
                            detectDragGestures(
                                onDragStart = {
                                    opened = null
                                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                    reorder.start(now, item.key)
                                },
                                onDragEnd = { scope.launch { reorder.drop { from, to -> connection.send(PlayerAction.Move(from, to)) } } },
                                onDragCancel = { scope.launch { reorder.drop { from, to -> connection.send(PlayerAction.Move(from, to)) } } },
                            ) { change, delta -> change.consume(); reorder.drag(delta.y) }
                        },
                        onHandle = { opened = if (opened == item.key) null else item.key },
                    ) { connection.send(PlayerAction.PlayItem(now)) }
                }
                // The same things as buttons, for those who cannot drag or swipe.
                if (opened == item.key && !state.follows) Row(
                    Modifier.fillMaxWidth().background(Nour.colors.raised).padding(horizontal = 20.dp, vertical = 8.dp),
                    Arrangement.spacedBy(8.dp),
                ) { listOfNotNull(up, down, remove).forEach { TextButton(it.label, icon = it.icon, onClick = it.run) } }
            }
        }
        item("end") { Box(Modifier.padding(bottom = 24.dp)) { if (!state.follows) KeepGoing(settings) } }
    }
}

@Composable
private fun Entry(
    item: QueueItem, state: PlayerState, current: Boolean, modifier: Modifier, handle: Modifier?, onHandle: () -> Unit, onClick: () -> Unit,
) {
    val colors = Nour.colors
    val nowPlaying = stringResource(if (state.isPlaying) R.string.now_playing else R.string.paused)
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).semantics { if (current) { selected = true; stateDescription = nowPlaying } }
            .lineBelow().heightIn(min = Nour.row).padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Large text needs the width more.
        if (Column.COVER in LocalCustom.current.columns.shown && LocalDensity.current.fontScale <= 1.3f) {
            Box(Modifier.padding(end = 12.dp).size(Nour.row - 14.dp).eclipsed(current)) { Cover(item.art, Covers.Size.TINY) }
        }
        Column(Modifier.weight(1f)) {
            Text(item.title ?: stringResource(R.string.unknown_file), color = if (current) colors.accent else colors.text)
            Text(item.artist ?: stringResource(R.string.unknown_artist), style = Nour.type.small, color = colors.muted)
        }
        item.durationMs?.let { Text(time(it), Modifier.padding(start = 12.dp), Nour.type.mono, colors.muted) }
        if (handle == null) return@Row Spacer(Modifier.width(16.dp))
        val label = stringResource(R.string.move_entry, item.title.orEmpty())
        Box(handle.size(48.dp).clickable(onClick = onHandle).semantics { contentDescription = label }, Alignment.Center) {
            Icon(Icons.Handle, colors.muted)
        }
    }
}

/** Offers to put back what was just removed. */
@Composable
private fun UndoBar(connection: PlayerConnection) {
    val removed by connection.removed.collectAsStateWithLifecycle()
    val shown = removed ?: return
    NoticeBar(
        shown.title?.let { stringResource(R.string.removed, it) } ?: stringResource(R.string.queue_cleared), shown, connection::forgetRemoved,
        stringResource(R.string.undo),
    ) { connection.send(PlayerAction.Undo) }
}

/** Tells what happened and goes away by itself. A new [event] starts the time again. */
@Composable
internal fun NoticeBar(text: String, event: Any, onGone: () -> Unit, action: String? = null, stays: Boolean = false, onAction: () -> Unit = {}) {
    val accessibility = LocalAccessibilityManager.current
    if (!stays) LaunchedEffect(event) {
        delay(accessibility?.calculateRecommendedTimeoutMillis(8000, containsText = true, containsControls = action != null) ?: 8000)
        onGone()
    }
    Row(
        Modifier.fillMaxWidth().background(Nour.colors.raised).lineAbove().padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f).heightIn(min = 48.dp).wrapContentHeight().semantics { liveRegion = LiveRegionMode.Polite }, Nour.type.small, lines = 3)
        if (action != null) TextButton(action, onClick = onAction)
    }
}
