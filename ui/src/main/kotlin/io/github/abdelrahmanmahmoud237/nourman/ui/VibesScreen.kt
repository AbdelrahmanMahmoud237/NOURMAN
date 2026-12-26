// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.AnalysisState
import io.github.abdelrahmanmahmoud237.nourman.library.Field
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Rule
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.SongDetails
import io.github.abdelrahmanmahmoud237.nourman.library.SongVibes
import io.github.abdelrahmanmahmoud237.nourman.library.Vibe
import io.github.abdelrahmanmahmoud237.nourman.library.VibeChoice
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** How far the estimates are, and the buttons to start and stop them. */
@Composable
internal fun Hearing(model: LibraryViewModel, first: Long? = null) {
    val state by model.analysis.collectAsStateWithLifecycle()
    val count by model.analysisCount.collectAsState(null)
    val running = state as? AnalysisState.Running
    // Android shows the progress in a notification only if it may. The work goes on either way.
    val ask = rememberLauncherForActivityResult(RequestPermission()) { model.send(LibraryAction.Analyze(true, first)) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        count?.let { count ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (running == null) R.string.heard else R.string.hearing, count.songs - count.left, count.songs), style = Nour.type.mono, color = Nour.colors.muted, lines = 2)
                val colors = Nour.colors
                val done = if (count.songs == 0) 0f else 1 - count.left.toFloat() / count.songs
                Spacer(Modifier.fillMaxWidth().height(2.dp).drawBehind {
                    drawRect(colors.line)
                    val width = size.width * done
                    drawRect(if (running != null) colors.accent else colors.muted, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f, 0f), Size(width, size.height))
                })
            }
        }
        if (running != null) TextButton(stringResource(R.string.stop_hearing), icon = Icons.Close) { model.send(LibraryAction.Analyze(false)) }
        else if ((count?.left ?: 0) > 0) TextButton(stringResource(R.string.hear_now), icon = Icons.Vibe) {
            if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else model.send(LibraryAction.Analyze(true, first))
        }
    }
}

/** What is above the list of vibes. */
@Composable
internal fun VibeTools(model: LibraryViewModel) = Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
    val charger by model.analyzesOnCharger.collectAsState(true)
    val vibes by model.vibes.collectAsState(null)
    Help(stringResource(R.string.vibes_help))
    Hearing(model)
    Switch(R.string.on_charger, R.string.on_charger_help, charger, modifier = Modifier) { model.send(LibraryAction.AnalyzeOnCharger(it)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(stringResource(R.string.new_vibe), icon = Icons.Add) {
            model.send(LibraryAction.StartDraft(Draft(PlaylistKind.SMART, rules = Rules(rules = listOf(Rule.of(Field.ENERGY))), vibe = true)))
        }
        val names = vibes?.map { it.name }
        if (names != null && model.defaultVibes.any { it !in names }) TextButton(stringResource(R.string.restore_vibes)) { model.send(LibraryAction.RestoreVibes) }
    }
}

/** Opens the name and rules of the vibe with this [id]. */
@Composable
internal fun EditVibe(model: LibraryViewModel, id: String) {
    val scope = rememberCoroutineScope()
    IconButton(Icons.Edit, stringResource(R.string.edit_vibe)) {
        scope.launch {
            val vibe = model.vibes.first().find { it.id.toString() == id } ?: return@launch
            model.send(LibraryAction.StartDraft(Draft(PlaylistKind.SMART, vibe.id, vibe.name, rules = vibe.rules, vibe = true)))
        }
    }
}

@Composable
internal fun DeleteVibe(name: String, onDelete: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp), Arrangement.spacedBy(12.dp)) {
        if (!asking) TextButton(stringResource(R.string.delete)) { asking = true }
        else {
            Text(stringResource(R.string.delete_vibe, name), lines = 4)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(stringResource(R.string.delete), onClick = onDelete)
                TextButton(stringResource(R.string.cancel)) { asking = false }
            }
        }
    }
}

/** Writes an estimate out with its unit. */
@Composable
internal fun estimate(field: Field, value: Int): String = when (field) {
    Field.TEMPO -> stringResource(R.string.bpm, value)
    Field.LOUDNESS -> stringResource(R.string.lufs, value)
    Field.DYNAMICS -> stringResource(R.string.decibels, value)
    else -> stringResource(R.string.of_100, value, 100)
}

/** What was heard in a song, and which vibes it has. With several songs, only what the user says about all of them. */
internal fun LazyListScope.vibesOf(model: LibraryViewModel, songs: List<Long>, vibes: List<Vibe>) {
    val single = songs.singleOrNull()
    item {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp)) {
            if (single == null) Help(pluralStringResource(R.plurals.vibes_of_songs, songs.size, songs.size)) else {
                val details by remember(single) { model.details(single) }.collectAsState(null)
                details?.let { Estimates(it) }
                if (details != null && details?.energy == null) Hearing(model, single)
            }
        }
    }
    items(vibes, { it.id }) { vibe ->
        val known by remember(single) { single?.let(model::vibesOf) ?: flowOf(null) }.collectAsState(null)
        VibeRow(model, vibe, songs, known)
    }
    item { Help(stringResource(R.string.vibes_of_help), Modifier.padding(20.dp)) }
}

@Composable
private fun Estimates(details: SongDetails) {
    val values = listOf(
        Field.TEMPO to details.tempo, Field.ENERGY to details.energy, Field.BRIGHTNESS to details.brightness, Field.DYNAMICS to details.dynamics,
        Field.LOUDNESS to details.loudness,
    )
    if (details.energy == null) return Help(stringResource(R.string.not_heard))
    Column {
        for ((field, value) in values) Row(Modifier.fillMaxWidth().lineBelow().padding(vertical = 8.dp).semantics(mergeDescendants = true) {}) {
            Text(stringResource(field.label), Modifier.weight(1f), Nour.type.small, Nour.colors.muted)
            Text(value?.let { estimate(field, it) } ?: stringResource(R.string.no_beat), style = Nour.type.mono)
        }
        Help(stringResource(R.string.estimates_help), Modifier.padding(top = 12.dp))
    }
}

/** [known] is null while it is read, and for several songs. Then only what was just tapped is marked. */
@Composable
private fun VibeRow(model: LibraryViewModel, vibe: Vibe, songs: List<Long>, known: SongVibes?) {
    val tapped = remember(songs) { mutableStateMapOf<Long, VibeChoice?>() }
    Column(Modifier.fillMaxWidth().lineBelow().padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
        Row {
            Text(vibe.name, Modifier.weight(1f).semantics { heading() })
            if (known != null) Text(stringResource(if (vibe.id in known.fitting) R.string.test_yes else R.string.test_no), style = Nour.type.mono, color = if (vibe.id in known.fitting) Nour.colors.text else Nour.colors.muted)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, choice) in listOf(R.string.by_rules to null, R.string.always to VibeChoice.ALWAYS, R.string.never to VibeChoice.NEVER)) {
                val active = if (known != null) known.choices[vibe.id] == choice else vibe.id in tapped && tapped[vibe.id] == choice
                Choice(stringResource(label), active) {
                    tapped[vibe.id] = choice
                    model.send(LibraryAction.ChooseVibe(vibe.id, songs, choice))
                }
            }
        }
    }
}
