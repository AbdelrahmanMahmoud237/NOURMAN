// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.player.Output
import io.github.abdelrahmanmahmoud237.nourman.player.Outputs
import io.github.abdelrahmanmahmoud237.nourman.player.Place as Source
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Glyph
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance

sealed interface OutputAction {
    data class Switch(val key: String, val on: Boolean) : OutputAction
    data class SetVolume(val key: String, val percent: Int) : OutputAction
    data class SetTrim(val key: String, val ms: Int) : OutputAction
}

internal fun Outputs.send(action: OutputAction) = when (action) {
    is OutputAction.Switch -> set(action.key, action.on)
    is OutputAction.SetVolume -> setVolume(action.key, action.percent)
    is OutputAction.SetTrim -> setTrim(action.key, action.ms)
}

/** What music comes out of, also of several things at the same time. A sheet over everything else. */
@Composable
internal fun OutputsScreen(outputs: Outputs, state: PlayerState, sheet: SheetState, onNear: (() -> Unit)?) {
    val all by outputs.all.collectAsStateWithLifecycle()
    OutputsPage(all, state, sheet, onNear, outputs::send)
}

@Composable
internal fun OutputsPage(all: List<Output>, state: PlayerState, sheet: SheetState, onNear: (() -> Unit)?, send: (OutputAction) -> Unit) {
    val entrance = rememberEntrance(sheet.hasCome())
    val several = all.count { it.on } > 1
    val picture = @Composable { modifier: Modifier ->
        Orrery(all, state.current?.art, state.isPlaying, entrance, modifier, { if (!it.on || several) send(OutputAction.Switch(it.key, !it.on)) }) { key, ms -> send(OutputAction.SetTrim(key, ms)) }
    }
    val wide = isWide()
    Column(Modifier.fillMaxSize().nightSky(fogTop = (-120).dp, fog = 0.16f).statusBarsPadding().navigationBarsPadding().sidesPadding()) {
        SheetHead(R.string.outputs, sheet)
        Row(Modifier.weight(1f)) {
            if (wide) picture(Modifier.weight(1f).fillMaxHeight().dragsSheet(sheet))
            LazyColumn(Modifier.weight(1f).fillMaxHeight().followsLists(sheet.listConnection)) {
                if (!wide) item { Box(Modifier.fillMaxWidth(), Alignment.Center) { picture(Modifier.widthIn(max = 520.dp).fillMaxWidth().aspectRatio(Stage.WIDTH / Stage.HEIGHT)) } }
                arriving(entrance, Arrivals.Rise) {
                    items(all, { it.key }) { OutputRow(it, several, state.isPlaying, send) }
                    if (several) item { Help(stringResource(R.string.outputs_help), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) }
                    item { TwoPairs(onNear) }
                }
            }
        }
    }
}

/** The top of a sheet: how to close it, and its name. */
@Composable
internal fun SheetHead(title: Int, sheet: SheetState) = Row(Modifier.fillMaxWidth().dragsSheet(sheet).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(Icons.Down, stringResource(R.string.close), onClick = sheet::close)
    Text(stringResource(title), Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() }, Nour.type.large)
}

/** The whole line switches an output, but the last one stays on. Volume and timing only matter beside others. */
@Composable
private fun OutputRow(output: Output, several: Boolean, playing: Boolean, send: (OutputAction) -> Unit) = Column(Modifier.fillMaxWidth().animateContentSize(Nour.settle()).lineBelow()) {
    val only = output.on && !several
    val switch = if (only) Modifier.semantics(mergeDescendants = true) { } else Modifier.toggleable(output.on, role = Role.Switch) { send(OutputAction.Switch(output.key, it)) }
    Row(
        Modifier.fillMaxWidth().then(switch).heightIn(min = Nour.row + 4.dp).padding(horizontal = 20.dp, vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp), Alignment.Center) { Icon(output.place.icon, if (output.on) Nour.colors.accent else Nour.colors.muted) }
        Column(Modifier.weight(1f)) {
            Text(output.title)
            Text(stringResource(output.status(several, playing)), style = Nour.type.small, color = Nour.colors.muted, lines = 3)
        }
        if (!only) Sign(output.on)
    }
    if (several && output.on) {
        Slider(stringResource(R.string.volume), output.volume, Outputs.VOLUMES, 5, { "\u200E$it %" }) { send(OutputAction.SetVolume(output.key, it)) }
        Slider(stringResource(R.string.timing), output.trimMs, Outputs.TRIMS, 5, { signed(it.toFloat(), 0) + " ms" }) { send(OutputAction.SetTrim(output.key, it)) }
        Box(Modifier.padding(bottom = 12.dp))
    }
}

/** Says whether something is on. What is around it can be tapped, not this. */
@Composable
private fun Sign(on: Boolean) {
    val color = if (on) Nour.colors.accent else Nour.colors.line
    Box(Modifier.border(1.dp, color, Nour.shape).heightIn(min = 36.dp).widthIn(min = 48.dp).padding(horizontal = 12.dp), Alignment.Center) {
        Text(stringResource(if (on) R.string.on else R.string.off), style = Nour.type.small, color = if (on) color else Nour.colors.muted)
    }
}

/** Android itself plays to one Bluetooth device at a time. This says so, and what can be done instead. */
@Composable
private fun TwoPairs(onNear: (() -> Unit)?) {
    val context = LocalContext.current
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 28.dp), Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.two_pairs), Modifier.semantics { heading() }, Nour.type.large, lines = 2)
        Help(stringResource(if (onNear != null) R.string.two_pairs_help else R.string.two_pairs_help_alone))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(stringResource(R.string.phone_outputs), icon = Icons.Outputs) { context.openOutputSwitcher() }
            if (onNear != null) TextButton(stringResource(R.string.near), icon = Icons.Near, onClick = onNear)
        }
    }
}

internal val Output.title: String
    @Composable get() = name ?: stringResource(
        when (place) {
            Source.PHONE -> R.string.output_phone; Source.HEADPHONES -> R.string.output_headphones; Source.SCREEN -> R.string.output_screen
            Source.USB -> R.string.output_usb; Source.BLUETOOTH -> R.string.output_bluetooth
        },
    )

private val Source.icon: Glyph
    get() = when (this) {
        Source.PHONE -> Icons.Phone; Source.HEADPHONES -> Icons.Headphones; Source.SCREEN -> Icons.Screen; Source.USB -> Icons.Usb; Source.BLUETOOTH -> Icons.Bluetooth
    }

private fun Output.status(several: Boolean, playing: Boolean) = when {
    refused -> R.string.output_refused
    !on -> R.string.output_silent
    !several -> R.string.output_only
    !playing -> R.string.output_waits
    inStep -> R.string.output_in_step
    else -> R.string.output_seeks
}

/**
 * Opens the part of the phone's own settings where outputs are chosen. Each version of Android has another way there, the oldest ones have
 * none. The same steps as in SystemOutputSwitcherDialogController of AndroidX, which would bring a whole library along.
 */
@SuppressLint("WrongConstant")
internal fun Context.openOutputSwitcher() {
    if (Build.VERSION.SDK_INT >= 34 && MediaRouter2.getInstance(this).showSystemOutputSwitcher()) return
    if (Build.VERSION.SDK_INT in 31..33) {
        val ask = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").setPackage("com.android.systemui").putExtra("package_name", packageName)
        if (packageManager.queryBroadcastReceivers(ask, 0).isNotEmpty()) return sendBroadcast(ask)
    }
    if (Build.VERSION.SDK_INT == 30 && open(Intent("com.android.settings.panel.action.MEDIA_OUTPUT").putExtra("com.android.settings.panel.extra.PACKAGE_NAME", packageName))) return
    if (!open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))) open(Intent(Settings.ACTION_SETTINGS))
}

/** Not every phone has every page of the settings. */
internal fun Context.open(intent: Intent): Boolean = try {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
