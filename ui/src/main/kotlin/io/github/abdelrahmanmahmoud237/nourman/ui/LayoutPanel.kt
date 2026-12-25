// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import java.time.LocalDate

/** The order of lists, columns, parts of the player and buttons. */
internal fun LazyListScope.layout(appearance: Appearance, custom: Custom, list: LazyListState) {
    arrange(R.string.layout_tabs, R.string.layout_tabs_help, custom.tabs, Tab::label, list, { custom.tabs.shown != listOf(it) }) { appearance.update { c -> c.copy(tabs = it(c.tabs)) } }
    arrange(R.string.layout_columns, R.string.layout_columns_help, custom.columns, Column::label, list) { appearance.update { c -> c.copy(columns = it(c.columns)) } }
    arrange(R.string.layout_modules, R.string.layout_modules_help, custom.modules, Module::label, list) { appearance.update { c -> c.copy(modules = it(c.modules)) } }
    arrange(
        R.string.layout_controls, R.string.layout_controls_help, custom.controls, Control::label, list,
        { it != Control.PLAY && (it !in custom.controls.hidden || custom.controls.shown.size < Custom.MAX_CONTROLS) },
    ) { appearance.update { c -> c.copy(controls = it(c.controls)) } }
    arrange(R.string.layout_tools, null, custom.tools, Tool::label, list) { appearance.update { c -> c.copy(tools = it(c.tools)) } }
    item {
        TextButton(stringResource(R.string.reset_layout), Modifier.padding(20.dp)) {
            appearance.update { val d = Custom(); it.copy(tabs = d.tabs, columns = d.columns, modules = d.modules, controls = d.controls, tools = d.tools) }
        }
    }
}

private fun <T : Enum<T>> LazyListScope.arrange(
    title: Int, help: Int?, arrangement: Ordered<T>, label: (T) -> Int, list: LazyListState, canToggle: (T) -> Boolean = { true },
    change: ((Ordered<T>) -> Ordered<T>) -> Unit,
) {
    item(key = "title $title") {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp)) {
            Text(stringResource(title), Modifier.semantics { heading() }, Nour.type.large)
            if (help != null) Help(stringResource(help))
        }
    }
    items(arrangement.order, { "$title ${it.name}" }) { item ->
        val name = stringResource(label(item))
        val hidden = item in arrangement.hidden
        val haptics = LocalHapticFeedback.current
        // Where the row is held, away from its place in the list. The list changes as the row passes its neighbors.
        var shift by remember { mutableFloatStateOf(0f) }
        var held by remember { mutableStateOf(false) }
        val now by rememberUpdatedState(arrangement)
        val send by rememberUpdatedState(change)
        val up = RowAction(stringResource(R.string.move_up), Icons.Up) { send { it.move(item, -1) } }
        val down = RowAction(stringResource(R.string.move_down), Icons.Down) { send { it.move(item, 1) } }
        Row(
            (if (held) Modifier.zIndex(1f).graphicsLayer { translationY = shift }.background(Nour.colors.raised) else Modifier.animateItem(null, Nour.settle(), null))
                .fillMaxWidth().rowActions(up, down).lineBelow().height(52.dp).padding(start = 20.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, Modifier.weight(1f), color = if (hidden) Nour.colors.muted else Nour.colors.text)
            IconButton(Icons.Up, stringResource(R.string.move_up_of, name), iconSize = 18.dp, tint = Nour.colors.muted, enabled = item != arrangement.order.first()) { up.run() }
            IconButton(Icons.Down, stringResource(R.string.move_down_of, name), iconSize = 18.dp, tint = Nour.colors.muted, enabled = item != arrangement.order.last()) { down.run() }
            IconButton(
                if (hidden) Icons.Hidden else Icons.Shown, name, tint = if (hidden) Nour.colors.muted else Nour.colors.text,
                state = stringResource(if (hidden) R.string.hidden else R.string.shown), enabled = canToggle(item),
            ) { change { it.toggle(item) } }
            val grip = stringResource(R.string.move_entry, name)
            Box(
                Modifier.size(48.dp).semantics { contentDescription = grip }.pointerInput(item) {
                    val height = 52.dp.toPx()
                    detectDragGestures(
                        onDragStart = { held = true; shift = 0f; haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                        onDragEnd = { held = false }, onDragCancel = { held = false },
                    ) { change, delta ->
                        change.consume()
                        shift += delta.y
                        val steps = if (shift > height / 2) 1 else if (shift < -height / 2) -1 else 0
                        val to = now.order.indexOf(item) + steps
                        if (steps != 0 && to in now.order.indices) {
                            // The list would keep its first row in place and scroll along with it.
                            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
                            send { it.move(item, steps) }
                            shift -= steps * height
                        }
                    }
                },
                Alignment.Center,
            ) { Icon(Icons.Handle, Nour.colors.muted) }
        }
    }
}

internal fun LazyListScope.gestures(appearance: Appearance, custom: Custom) {
    item { Help(stringResource(R.string.gestures_help), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) }
    items(Gesture.entries) { gesture ->
        Choices(gesture.label) {
            for (action in gesture.choices) Choice(stringResource(action.label), custom.action(gesture) == action) {
                appearance.update { it.copy(gestures = if (action == gesture.default) it.gestures - gesture else it.gestures + (gesture to action)) }
            }
        }
    }
    item { TextButton(stringResource(R.string.reset_gestures), Modifier.padding(20.dp)) { appearance.update { it.copy(gestures = emptyMap()) } } }
}

@Composable
internal fun BackupPanel(appearance: Appearance, backup: Backup) {
    val state by backup.state.collectAsStateWithLifecycle()
    var file by remember { mutableStateOf<android.net.Uri?>(null) }
    var resetting by remember { mutableStateOf(false) }
    val write = rememberLauncherForActivityResult(CreateDocument("application/zip")) { it?.let(backup::start) }
    val read = rememberLauncherForActivityResult(OpenDocument()) { file = it }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), Arrangement.spacedBy(12.dp)) {
        Help(stringResource(R.string.backup_help))
        val busy = state == BackupState.RUNNING
        val chosen = file
        if (chosen == null) {
            TextButton(stringResource(R.string.backup_write), icon = Icons.Backup) { if (!busy) write.launch("nourman-${LocalDate.now()}.zip") }
            TextButton(stringResource(R.string.backup_read)) { if (!busy) read.launch(arrayOf("*/*")) }
        } else {
            Text(stringResource(R.string.backup_replace), lines = 4)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(stringResource(R.string.backup_replace_yes)) { backup.start(chosen, restore = true); file = null }
                TextButton(stringResource(R.string.cancel)) { file = null }
            }
        }
        val text = when (state) {
            BackupState.IDLE -> null
            BackupState.RUNNING -> R.string.backup_running
            BackupState.WRITTEN -> R.string.backup_written
            BackupState.WRITE_FAILED -> R.string.backup_write_failed
            BackupState.RESTORED -> R.string.backup_restored
            BackupState.READ_FAILED -> R.string.backup_read_failed
        }
        if (text != null && chosen == null) Text(stringResource(text), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Nour.type.small, lines = 4)
        Text(stringResource(R.string.reset), Modifier.padding(top = 20.dp).semantics { heading() }, Nour.type.large)
        Help(stringResource(R.string.reset_help))
        if (!resetting) TextButton(stringResource(R.string.reset_all)) { resetting = true }
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The user's own presets are theirs, not a setting that went wrong.
            TextButton(stringResource(R.string.reset_all_yes)) { appearance.update { Custom(presets = it.presets) }; resetting = false }
            TextButton(stringResource(R.string.cancel)) { resetting = false }
        }
    }
}
