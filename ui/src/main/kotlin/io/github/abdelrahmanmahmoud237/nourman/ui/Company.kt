// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.near.Near
import io.github.abdelrahmanmahmoud237.nourman.near.NearState
import io.github.abdelrahmanmahmoud237.nourman.near.Notice
import io.github.abdelrahmanmahmoud237.nourman.near.R as NearR
import io.github.abdelrahmanmahmoud237.nourman.player.Output
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import kotlinx.coroutines.launch

/** Who else plays what this phone plays: other outputs and another phone. The player shows it and leads to their pages. Both change often, so only what matters is passed on. */
@Stable
internal class Company(outputs: State<List<Output>>, val near: State<NearState>, val onOutputs: () -> Unit, val onNear: () -> Unit, val send: (NearAction) -> Unit) {
    private val outputsOn by derivedStateOf { outputs.value.count { it.on } }
    private val peer by derivedStateOf { near.value.peer }
    private val together by derivedStateOf { near.value.together != null }

    /** Something has to be said about the other phone. */
    val binds by derivedStateOf { near.value.binds }
    val isOn get() = outputsOn > 1 || peer != null

    /** What a screen reader says about the button. */
    @Composable
    fun words(): String? = peer?.let { stringResource(if (together) NearR.string.near_together else NearR.string.near_linked, it) }
        ?: outputsOn.takeIf { it > 1 }?.let { pluralStringResource(R.plurals.outputs_on, it, it) }
}

/** Without [near], in tests, there is only this phone. */
@Composable
internal fun rememberCompany(settings: PlayerSettings, near: Near?, onOutputs: () -> Unit, onNear: () -> Unit): Company {
    val outputs = settings.outputs.all.collectAsStateWithLifecycle()
    val state = near?.state?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(NearState()) }
    return remember(near) { Company(outputs, state, onOutputs, onNear) { near?.send(it) } }
}

/** The ways from the page of the phones into the rest of the app. [onLeave] takes away what covers the library. */
@Composable
internal fun rememberWays(model: LibraryViewModel, connection: PlayerConnection, onLeave: () -> Unit): NearWays {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val leave by rememberUpdatedState(onLeave)
    return remember(model, connection) {
        NearWays(
            queue = connection::songIds,
            toLibrary = { model.send(LibraryAction.PickSongs(true)); leave() },
            toArrived = { model.send(LibraryAction.OpenTab(Tab.RECENT)); leave() },
            shareSongs = { songs -> scope.launch { context.handOver(model, songs) } },
            shareApp = if (AppFile.isWhole(context)) ({ context.handOver(AppFile.uri(context), AppFile.TYPE, AppFile.name(context)) }) else null,
        )
    }
}

/** What the other phone did, and what it does not allow. [pageIsOpen] is about the page of the phones, which says by itself that one is lost. */
@Composable
internal fun News(connection: PlayerConnection, near: State<NearState>, pageIsOpen: Boolean, send: (NearAction) -> Unit) {
    val declined by connection.declined.collectAsStateWithLifecycle()
    var seen by remember { mutableIntStateOf(declined) }
    // Whoever plays something else is not told any more that it cannot be queued.
    val follows by remember { derivedStateOf { near.value.together?.leads == false } }
    LaunchedEffect(follows) { if (!follows) seen = declined }
    val notice by remember { derivedStateOf { near.value.notice } }
    val known = pageIsOpen && notice?.what == Notice.What.LOST
    LaunchedEffect(known) { if (known) send(NearAction.ForgetNotice) }
    if (declined != seen && follows) NoticeBar(stringResource(R.string.near_declined), declined, { seen = declined })
    else if (!known) notice?.let { NearNotice(it) { send(NearAction.ForgetNotice) } }
}
