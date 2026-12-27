// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.near.Near
import io.github.abdelrahmanmahmoud237.nourman.near.NearState
import io.github.abdelrahmanmahmoud237.nourman.near.Phone
import io.github.abdelrahmanmahmoud237.nourman.near.R as NearR
import io.github.abdelrahmanmahmoud237.nourman.near.RadioState
import io.github.abdelrahmanmahmoud237.nourman.near.Together
import io.github.abdelrahmanmahmoud237.nourman.near.Transfer
import io.github.abdelrahmanmahmoud237.nourman.near.Tray
import io.github.abdelrahmanmahmoud237.nourman.player.Output
import io.github.abdelrahmanmahmoud237.nourman.player.Outputs
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance

sealed interface NearAction {
    data object Search : NearAction
    data object StopSearching : NearAction
    data class Call(val phone: Phone) : NearAction
    data object CancelCall : NearAction
    /** Ends the connection, or no longer looks for a lost one. */
    data object HangUp : NearAction
    data object Invite : NearAction
    /** Stops playing together, or takes the invitation back. */
    data object Leave : NearAction
    data object AskForMissing : NearAction
    data class Choose(val songs: List<Long>) : NearAction
    data object ClearTray : NearAction
    data object SendTray : NearAction
    data object SendRest : NearAction
    data object StopSending : NearAction
    data object StopReceiving : NearAction
    data class Answer(val yes: Boolean) : NearAction
    /** The user came back from a question of Android. Something may be allowed or switched on now. */
    data object Look : NearAction
    data object ForgetNotice : NearAction
}

internal fun Near.send(action: NearAction) = when (action) {
    NearAction.Search -> search()
    NearAction.StopSearching -> stopSearching()
    is NearAction.Call -> call(action.phone)
    NearAction.CancelCall -> cancelCall()
    NearAction.HangUp -> hangUp()
    NearAction.Invite -> invite()
    NearAction.Leave -> leave()
    NearAction.AskForMissing -> askForMissing()
    is NearAction.Choose -> choose(action.songs)
    NearAction.ClearTray -> clearTray()
    NearAction.SendTray -> sendTray()
    NearAction.SendRest -> sendRest()
    NearAction.StopSending -> stopSending()
    NearAction.StopReceiving -> stopReceiving()
    is NearAction.Answer -> answer(action.yes)
    NearAction.Look -> look()
    NearAction.ForgetNotice -> forgetNotice()
}

/** What this phone is called and may do. [permissions] have to be allowed before it can look for others. */
internal class Me(val name: String, val canSearch: Boolean, val permissions: List<String>)

/** Where songs to send come from, and what else leads away from the page. */
internal class NearWays(
    /** The ids of all songs in the queue. */
    val queue: () -> List<Long>, val toLibrary: () -> Unit, val toArrived: () -> Unit, val shareSongs: (List<Long>) -> Unit, val shareApp: (() -> Unit)?,
)

/** How far two phones have come. Each step has words and buttons of its own. */
internal enum class Step { NO_RADIO, DENIED, OFF, IDLE, SEARCHING, CALLING, LOST, LINKED, INVITING, TOGETHER }

internal val NearState.step: Step
    get() = when {
        peer != null -> if (together != null) Step.TOGETHER else if (inviting) Step.INVITING else Step.LINKED
        radio.power == RadioState.Power.NONE -> Step.NO_RADIO
        radio.power == RadioState.Power.DENIED -> Step.DENIED
        radio.power == RadioState.Power.OFF -> Step.OFF
        calling != null -> Step.CALLING
        lost != null -> Step.LOST
        radio.searching -> Step.SEARCHING
        else -> Step.IDLE
    }

/** The phone next to this one: link with it, play the same music at the same time, send songs. Others can call while this page is open. */
@Composable
internal fun NearScreen(near: Near, outputs: Outputs, music: PlayerState, sheet: SheetState, ways: NearWays) {
    val state by near.state.collectAsStateWithLifecycle()
    val all by outputs.all.collectAsStateWithLifecycle()
    LifecycleStartEffect(near) {
        near.open()
        onStopOrDispose { near.close() }
    }
    val me = remember(near, state.radio.power) { Me(near.name, near.canSearch, near.permissions) }
    NearPage(state, me, all, music, sheet, ways, { key, ms -> outputs.send(OutputAction.SetTrim(key, ms)) }, near::send)
}

@Composable
internal fun NearPage(
    state: NearState, me: Me, outputs: List<Output>, music: PlayerState, sheet: SheetState, ways: NearWays, onTrim: (String, Int) -> Unit, send: (NearAction) -> Unit,
) {
    val entrance = rememberEntrance(sheet.hasCome())
    val sky = @Composable { modifier: Modifier -> NearSky(state, music, entrance, modifier) { send(NearAction.Call(it)) } }
    val wide = isWide()
    val step = state.step
    Column(Modifier.fillMaxSize().nightSky(fogTop = (-120).dp, fog = 0.16f).statusBarsPadding().navigationBarsPadding().sidesPadding()) {
        SheetHead(R.string.near, sheet)
        Row(Modifier.weight(1f)) {
            if (wide) sky(Modifier.weight(1f).fillMaxHeight().dragsSheet(sheet))
            LazyColumn(Modifier.weight(1f).fillMaxHeight().followsLists(sheet.listConnection)) {
                if (!wide) item(key = "sky") { Box(Modifier.fillMaxWidth(), Alignment.Center) { sky(Modifier.widthIn(max = 520.dp).fillMaxWidth().aspectRatio(Meeting.WIDTH / Meeting.HEIGHT)) } }
                fun part(name: String, content: @Composable () -> Unit) = item(key = name) { Column(Modifier.animateItem(Nour.settle(), Nour.settle(), Nour.settle())) { content() } }
                part("step") { Column(Modifier.arrives(entrance, 1, Arrivals.Rise)) { Now(state, step, me, send) } }
                // What was chosen and what is on its way matters more than what else could be done.
                state.tray?.let { part("tray") { TrayBox(it, state, ways, send) } }
                for (transfer in listOfNotNull(state.sending, state.receiving)) part("transfer ${transfer.outgoing}") { TransferBox(transfer, state.peer, ways, send) }
                state.together?.let { together ->
                    if (together.missing.isNotEmpty() && !together.leads) part("missing") { Missing(together, send) }
                    outputs.firstOrNull { it.on }?.let { part("timing") { Timing(it, onTrim) } }
                }
                if (step == Step.LINKED) part("songs") { SongsToSend(music, ways, send) }
                if (step == Step.IDLE || step == Step.SEARCHING) {
                    if (state.radio.phones.isNotEmpty()) item(key = "phones") { Text(stringResource(R.string.near_phones), Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp).semantics { heading() }, Nour.type.large) }
                    items(state.radio.phones, { it.address }) { PhoneRow(it) { send(NearAction.Call(it)) } }
                }
                // A phone that is only lost for a moment has the app.
                if (state.peer == null && step != Step.LOST) item(key = "foot") {
                    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 28.dp), Arrangement.spacedBy(12.dp)) {
                        Help(stringResource(R.string.near_foot))
                        ways.shareApp?.let { TextButton(stringResource(R.string.send_app), icon = Icons.Share, onClick = it) }
                    }
                } else item(key = "end") { Spacer(Modifier.height(28.dp)) }
            }
        }
    }
}

/** What is going on, and what can be done now. Each step comes in on its own. */
@Composable
private fun Now(state: NearState, step: Step, me: Me, send: (NearAction) -> Unit) = Box(Modifier.fillMaxWidth().animateContentSize(Nour.settle())) {
    key(step) {
        val come = rememberEntrance()
        Column(Modifier.padding(horizontal = 20.dp).arrives(come, 0, Arrivals.Rise), Arrangement.spacedBy(12.dp)) {
            val name = state.peer ?: state.calling?.run { name ?: address } ?: state.lost.orEmpty()
            Text(title(state, step, name), Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, Nour.type.large, lines = 3)
            detail(state, step, me)?.let { Help(it) }
            Buttons(state, step, me, send)
        }
    }
}

@Composable
private fun title(state: NearState, step: Step, name: String): String = when (step) {
    Step.NO_RADIO -> stringResource(R.string.near_none)
    Step.DENIED -> stringResource(R.string.near_denied)
    Step.OFF -> stringResource(R.string.near_off)
    Step.IDLE -> stringResource(R.string.near_idle)
    Step.SEARCHING -> stringResource(R.string.near_searching)
    Step.CALLING -> stringResource(R.string.near_calling, name)
    Step.LOST -> stringResource(NearR.string.near_lost, name)
    Step.LINKED -> stringResource(NearR.string.near_linked, name)
    Step.INVITING -> stringResource(R.string.near_inviting, name)
    Step.TOGETHER -> stringResource(if (state.together?.leads == true) R.string.near_leads else R.string.near_follows, name)
}

@Composable
private fun detail(state: NearState, step: Step, me: Me): String? = when (step) {
    Step.NO_RADIO -> stringResource(R.string.near_none_help)
    Step.DENIED -> stringResource(R.string.near_denied_help)
    Step.OFF -> stringResource(R.string.near_off_help)
    Step.IDLE -> if (state.radio.visible) stringResource(R.string.near_visible, me.name) else stringResource(if (me.canSearch) R.string.near_idle_help else R.string.near_idle_help_old)
    Step.SEARCHING -> if (state.radio.visible) stringResource(R.string.near_visible, me.name) else stringResource(R.string.near_searching_help)
    Step.CALLING -> stringResource(R.string.near_calling_help)
    Step.LOST -> stringResource(R.string.near_lost_help)
    Step.LINKED -> stringResource(R.string.near_linked_help)
    Step.INVITING -> null
    Step.TOGETHER -> state.together?.words()
}

/** How two phones that play together are getting on. [brief] leaves out what comes next, for a single line. */
@Composable
internal fun Together.words(brief: Boolean = false): String = stringResource(
    when (phase) {
        Phase.JOINING -> R.string.near_joining
        Phase.IN_STEP -> R.string.near_in_step
        Phase.PAUSED -> R.string.near_paused
        Phase.MISSING -> if (leads) (if (brief) R.string.near_misses_there else R.string.near_missing_there) else if (brief) R.string.near_misses_here else R.string.near_missing_here
        Phase.AWAY -> if (leads) (if (brief) R.string.near_silent_there else R.string.near_away_there) else if (brief) R.string.near_silent_here else R.string.near_away_here
    },
)

@Composable
private fun Buttons(state: NearState, step: Step, me: Me, send: (NearAction) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val context = LocalContext.current
    val now by rememberUpdatedState(send)
    val back = rememberLauncherForActivityResult(StartActivityForResult()) { now(NearAction.Look) }
    // Android ends with an error where a phone has no such page.
    fun ask(action: String, change: Intent.() -> Unit = {}) = try { back.launch(Intent(action).apply(change)) } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { now(NearAction.Look) }
    when (step) {
        Step.NO_RADIO -> Unit
        Step.DENIED -> Allow(me.permissions) { send(NearAction.Look) }
        Step.OFF -> TextButton(stringResource(R.string.near_turn_on), icon = Icons.Bluetooth, main = true) { ask(BluetoothAdapter.ACTION_REQUEST_ENABLE) }
        Step.IDLE, Step.SEARCHING -> {
            if (step == Step.SEARCHING) TextButton(stringResource(R.string.stop_hearing)) { send(NearAction.StopSearching) }
            else if (me.canSearch) TextButton(stringResource(R.string.near_search), icon = Icons.Near, main = true) { send(NearAction.Search) }
            if (!state.radio.visible) TextButton(stringResource(R.string.near_show), icon = Icons.Phone, main = !me.canSearch) {
                ask(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE) { putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, VISIBLE_SECONDS) }
            }
            if (!me.canSearch) TextButton(stringResource(R.string.near_settings), icon = Icons.Bluetooth) { context.open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        }
        Step.CALLING -> TextButton(stringResource(R.string.cancel)) { send(NearAction.CancelCall) }
        Step.LOST -> TextButton(stringResource(R.string.near_give_up)) { send(NearAction.HangUp) }
        Step.LINKED -> {
            TextButton(stringResource(R.string.near_play), icon = Icons.Near, main = true) { send(NearAction.Invite) }
            TextButton(stringResource(R.string.near_disconnect)) { send(NearAction.HangUp) }
        }
        Step.INVITING -> TextButton(stringResource(R.string.near_take_back)) { send(NearAction.Leave) }
        Step.TOGETHER -> TextButton(stringResource(R.string.near_part)) { send(NearAction.Leave) }
    }
}

/** Asks for [permissions]. Android stops asking after two refusals, and then only the settings can help. */
@Composable
internal fun Allow(permissions: List<String>, onAnswer: (Boolean) -> Unit) {
    val activity = LocalActivity.current
    var refused by remember { mutableStateOf(false) }
    val answer by rememberUpdatedState(onAnswer)
    val request = rememberLauncherForActivityResult(RequestMultiplePermissions()) { answers ->
        val all = permissions.all { answers[it] == true }
        refused = !all && permissions.none { activity?.shouldShowRequestPermissionRationale(it) == true }
        answer(all)
    }
    // Without this one a question of the other phone could not be seen while the app is in the background. It is not needed for anything else.
    val more = if (Build.VERSION.SDK_INT >= 33 && permissions.any { it == Manifest.permission.BLUETOOTH_CONNECT }) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
    if (!refused) TextButton(stringResource(R.string.allow_access), main = true) { request.launch((permissions + more).toTypedArray()) }
    else TextButton(stringResource(R.string.open_settings), main = true) {
        activity?.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
    }
}

/** Songs can come from what plays here or from anywhere in the library. */
@Composable
private fun SongsToSend(music: PlayerState, ways: NearWays, send: (NearAction) -> Unit) = Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp), Arrangement.spacedBy(12.dp)) {
    Text(stringResource(R.string.near_send), Modifier.semantics { heading() }, Nour.type.large)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        music.current?.songId?.let { song -> TextButton(stringResource(R.string.this_song)) { send(NearAction.Choose(listOf(song))) } }
        if (music.count > 1) TextButton(pluralStringResource(R.plurals.near_queue, music.count, music.count), icon = Icons.Queue) { send(NearAction.Choose(ways.queue())) }
        TextButton(stringResource(R.string.near_choose), icon = Icons.Song, onClick = ways.toLibrary)
    }
}

/** Songs that wait to be sent. */
@Composable
private fun TrayBox(tray: Tray, state: NearState, ways: NearWays, send: (NearAction) -> Unit) {
    val context = LocalContext.current
    Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp)) {
        Column(Modifier.fillMaxWidth().border(1.dp, Nour.colors.line, Nour.shape).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallSleeves(tray.arts.take(4), 44.dp) { Icon(Icons.Song, Nour.colors.muted) }
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(pluralStringResource(R.plurals.near_tray, tray.files, tray.files), lines = 2)
                    Facts(listOf(Formatter.formatShortFileSize(context, tray.bytes)))
                }
            }
            if (state.peer != null) Help(roughly(tray.bytes / USUAL_SPEED)) else Help(stringResource(R.string.near_tray_nobody))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.peer != null && state.sending?.stage != Transfer.Stage.ASKING && state.sending?.stage != Transfer.Stage.RUNNING)
                    TextButton(stringResource(R.string.near_send_to, state.peer!!), icon = Icons.Near, main = true) { send(NearAction.SendTray) }
                TextButton(stringResource(R.string.near_share), icon = Icons.Share) { ways.shareSongs(tray.songs) }
                TextButton(stringResource(R.string.clear_selection)) { send(NearAction.ClearTray) }
            }
            Help(stringResource(R.string.near_share_help))
        }
    }
}

/** Bluetooth is slow. Whoever sends a whole collection must know that before. */
@Composable
private fun roughly(seconds: Long): String {
    val minutes = ((seconds + 30) / 60).toInt().coerceAtLeast(1)
    return if (minutes < 90) pluralStringResource(R.plurals.near_minutes, minutes, minutes) else ((minutes + 30) / 60).let { pluralStringResource(R.plurals.near_hours, it, it) }
}

/** Songs on their way, in one direction or the other. */
@Composable
private fun TransferBox(transfer: Transfer, peer: String?, ways: NearWays, send: (NearAction) -> Unit) = Column(
    Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp).animateContentSize(Nour.settle()), Arrangement.spacedBy(10.dp),
) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val all = transfer.parcels.size
    val done = transfer.finished
    val title = when (transfer.stage) {
        Transfer.Stage.ASKING -> if (transfer.outgoing) stringResource(R.string.near_waits, peer.orEmpty()) else stringResource(R.string.near_starts)
        Transfer.Stage.RUNNING -> stringResource(if (transfer.outgoing) NearR.string.near_sending else NearR.string.near_receiving, (done + transfer.failed + 1).coerceAtMost(all), all)
        Transfer.Stage.DONE -> pluralStringResource(if (transfer.outgoing) R.plurals.near_sent else R.plurals.near_arrived, done, done)
        Transfer.Stage.STOPPED -> stringResource(R.string.near_stopped, done, all)
    }
    Text(title, Modifier.semantics { heading(); if (transfer.stage != Transfer.Stage.RUNNING) liveRegion = LiveRegionMode.Polite }, Nour.type.large, lines = 2)
    if (transfer.stage == Transfer.Stage.RUNNING) {
        transfer.current?.let { Text(listOfNotNull(it.title, it.artist).joinToString(" · "), style = Nour.type.small, color = Nour.colors.muted, lines = 2) }
        Trail(transfer.fraction)
        Facts(
            listOfNotNull(
                "${size(transfer.bytes)} / ${size(transfer.total)}", transfer.bytesPerSecond?.let { stringResource(R.string.near_speed, size(it)) },
                transfer.secondsLeft?.let { stringResource(R.string.near_left, time(it * 1000)) },
            ),
        )
    }
    val notes = listOfNotNull(
        transfer.here.takeIf { it > 0 }?.let { pluralStringResource(if (transfer.outgoing) R.plurals.near_had else R.plurals.near_have, it, it) },
        transfer.failed.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.near_failed, it, it) },
    )
    if (notes.isNotEmpty()) Help(notes.joinToString(" "))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val stop = if (transfer.outgoing) NearAction.StopSending else NearAction.StopReceiving
        when (transfer.stage) {
            Transfer.Stage.ASKING -> TextButton(stringResource(R.string.near_take_back)) { send(stop) }
            Transfer.Stage.RUNNING -> TextButton(stringResource(R.string.stop_hearing)) { send(stop) }
            Transfer.Stage.DONE -> if (!transfer.outgoing && done > 0) TextButton(stringResource(R.string.near_show_arrived), icon = Icons.Song, onClick = ways.toArrived)
            Transfer.Stage.STOPPED -> if (transfer.outgoing && peer != null) TextButton(stringResource(R.string.near_rest), main = true) { send(NearAction.SendRest) }
        }
    }
}

/** How much is done: a line of light with a bright end, like the trail of a comet. */
@Composable
internal fun Trail(fraction: Float, modifier: Modifier = Modifier) {
    val colors = Nour.colors
    val part = animateFloatAsState(fraction, Nour.settle(420), label = "trail")
    val back = LocalLayoutDirection.current == LayoutDirection.Rtl
    Spacer(
        modifier.fillMaxWidth().height(12.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }.drawBehind {
            val thick = 2.dp.toPx()
            val y = (size.height - thick) / 2
            val long = size.width * part.value
            val end = if (back) size.width - long else long
            drawRect(colors.line, Offset(0f, y), Size(size.width, thick))
            drawRect(colors.accent, Offset(if (back) end else 0f, y), Size(long, thick))
            drawCircle(colors.accent, 6.dp.toPx(), Offset(end, size.height / 2), 0.25f)
            drawCircle(colors.accent, 3.dp.toPx(), Offset(end, size.height / 2))
        },
    )
}

/** Two phones can be in step and still sound apart, because what they play on takes its own time. Only an ear can tell. */
@Composable
private fun Timing(output: Output, onTrim: (String, Int) -> Unit) = Column(Modifier.padding(top = 20.dp)) {
    Slider(stringResource(R.string.near_timing, output.title), output.trimMs, Outputs.TRIMS, 5, { signed(it.toFloat(), 0) + " ms" }) { onTrim(output.key, it) }
    Help(stringResource(R.string.near_timing_help), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
}

/** What the other phone plays and this one does not have. */
@Composable
private fun Missing(together: Together, send: (NearAction) -> Unit) = Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp), Arrangement.spacedBy(8.dp)) {
    Text(stringResource(R.string.near_not_here), Modifier.semantics { heading() }, Nour.type.large)
    for (song in together.missing.take(MOST_NAMES)) Column { Text(song.title); song.artist?.let { Text(it, style = Nour.type.small, color = Nour.colors.muted) } }
    (together.missing.size - MOST_NAMES).let { if (it > 0) Help(pluralStringResource(R.plurals.near_more, it, it)) }
    if (together.asked) Help(stringResource(R.string.near_asked)) else if (together.missing.any { it.hash.isNotEmpty() })
        TextButton(pluralStringResource(R.plurals.near_get, together.missing.size), icon = Icons.Near) { send(NearAction.AskForMissing) }
}

/** The same as the moons above, as a list. */
@Composable
private fun PhoneRow(phone: Phone, onClick: () -> Unit) = EntryRow(
    phone.name ?: phone.address, stringResource(phone.signal?.let { signal -> Meeting.near(signal).let { if (it > 0.72f) R.string.near_here else if (it > 0.36f) R.string.near_close else R.string.near_far } } ?: R.string.near_known),
    picture = { MoonDisc(null, Covers.Size.TINY, Modifier.size(28.dp), phase = 0.5f * Meeting.near(phone.signal)) }, end = { Icon(Icons.Forward, Nour.colors.muted, 18.dp) }, onClick = onClick,
)

/** Bytes per second that Bluetooth usually reaches between two phones. */
private const val USUAL_SPEED = 200_000L
/** Android allows at most five minutes. */
private const val VISIBLE_SECONDS = 180
private const val MOST_NAMES = 4
