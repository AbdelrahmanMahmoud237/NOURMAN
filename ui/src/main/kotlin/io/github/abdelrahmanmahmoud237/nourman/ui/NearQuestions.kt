// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.abdelrahmanmahmoud237.nourman.near.NearState
import io.github.abdelrahmanmahmoud237.nourman.near.Notice
import io.github.abdelrahmanmahmoud237.nourman.near.Question
import io.github.abdelrahmanmahmoud237.nourman.near.R as NearR
import io.github.abdelrahmanmahmoud237.nourman.near.Transfer
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Night
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.moonlight
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberCorona
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberMoon
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What somebody at the other phone would like comes up over whatever is on the screen and waits for an answer. Pulled down, it means no.
 * [permission] is what Android wants to be allowed before songs can be kept, if anything.
 */
@Composable
internal fun Questions(state: NearState, permission: String?, sheet: SheetState, onTop: Boolean, send: (NearAction) -> Unit) {
    val question = state.question
    val waits by rememberUpdatedState(question != null)
    // It stays on the panel while that goes down.
    var shown by remember { mutableStateOf(question) }
    var name by remember { mutableStateOf("") }
    if (question != null) { shown = question; name = state.peer.orEmpty() }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(question) { if (question == null) sheet.close() else { sheet.open(); haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) } }
    LaunchedEffect(sheet.isOpen) { if (!sheet.isOpen && waits) send(NearAction.Answer(false)) }
    val asked = shown
    if (asked == null || question == null && sheet.restsClosed) return
    val title = when (asked) {
        is Question.Join -> stringResource(NearR.string.near_ask_join, name)
        is Question.Songs -> pluralStringResource(NearR.plurals.near_ask_songs, asked.parcels.size, asked.parcels.size, name)
        is Question.Wants -> pluralStringResource(NearR.plurals.near_ask_wants, asked.songs.size, asked.songs.size, name)
    }
    Risen(title, sheet, onTop, onClose = { send(NearAction.Answer(false)) }, asks = true) {
        Column(
            Modifier.weight(1f, fill = false).followsLists(sheet.listConnection).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            when (asked) {
                is Question.Join -> {
                    Approach { sheet.fraction }
                    asked.song?.let { song ->
                        Text(stringResource(R.string.near_plays_there), style = Nour.type.small, color = Nour.colors.muted)
                        Titles(listOf(song.title to song.artist))
                    }
                    Help(stringResource(R.string.near_join_help, name))
                }
                is Question.Songs -> {
                    Procession(asked.parcels.size, comes = true) { sheet.fraction }
                    // Why there is no button to take them must be seen without a search.
                    if (!asked.fits) Room(asked)
                    Titles(asked.parcels.map { it.title to it.artist })
                    if (asked.fits) Room(asked)
                }
                is Question.Wants -> {
                    Procession(asked.songs.size, comes = false) { sheet.fraction }
                    Titles(asked.songs.map { it.title to it.artist })
                }
            }
        }
        FlowRow(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            val yes = { send(NearAction.Answer(true)) }
            when (asked) {
                is Question.Join -> TextButton(stringResource(R.string.near_play), icon = Icons.Near, main = true, onClick = yes)
                is Question.Songs -> if (asked.fits) if (permission != null) Allow(listOf(permission)) { if (it) yes() } else TextButton(pluralStringResource(R.plurals.near_take, asked.parcels.size), main = true, onClick = yes)
                is Question.Wants -> TextButton(pluralStringResource(R.plurals.near_give, asked.songs.size), main = true, onClick = yes)
            }
            TextButton(stringResource(R.string.near_no)) { send(NearAction.Answer(false)) }
        }
    }
}

private val Question.Songs.fits get() = bytes <= room

/** How much comes, and whether it can be kept. */
@Composable
private fun Room(songs: Question.Songs) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    Facts(listOf(size(songs.bytes), stringResource(R.string.near_room, size(songs.room))))
    if (!songs.fits) Text(stringResource(R.string.near_no_room), style = Nour.type.small, color = Nour.colors.accent, lines = 4)
    if (songs.here > 0) Help(pluralStringResource(R.plurals.near_others_here, songs.here, songs.here))
}

/** The first few songs by name. */
@Composable
private fun Titles(songs: List<Pair<String, String?>>) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val most = if (songs.size > MOST + 1) MOST else songs.size
    for ((title, artist) in songs.take(most)) Column {
        Text(title)
        if (artist != null) Text(artist, style = Nour.type.small, color = Nour.colors.muted)
    }
    if (songs.size > most) Help(pluralStringResource(R.plurals.near_more, songs.size - most, songs.size - most))
}

private const val MOST = 4

/** A dark moon moves toward the sun as the panel comes up, and leaves again when it is pulled down. */
@Composable
private fun Approach(come: () -> Float) {
    val colors = Nour.colors
    val corona = rememberCorona()
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    Spacer(Modifier.fillMaxWidth().height(132.dp).drawWithCache {
        val radius = 34.dp.toPx()
        val sun = Offset(size.width / 2 - side * 10.dp.toPx(), size.height / 2 + 6.dp.toPx())
        val light = Brush.radialGradient(0f to lerp(colors.accent, Color.White, 0.55f), 0.7f to lerp(colors.accent, Color.White, 0.2f), 1f to colors.accent, center = sun, radius = radius)
        onDrawBehind {
            val part = come()
            if (corona != null) with(corona) { shine(sun, radius, 0.45f * part) }
            drawCircle(light, radius, sun)
            val far = 220.dp.toPx() * (1 - part) + 26.dp.toPx()
            val moon = sun + Offset(side * 0.94f * far, -0.34f * far)
            drawCircle(colors.raised, radius * 1.02f, moon)
            drawCircle(colors.disc, radius * 1.02f, moon, 0.8f)
            drawCircle(colors.muted, radius * 1.02f, moon, 0.6f, Stroke(1.dp.toPx()))
        }
    })
}

/** One moon for each song, up to nine, on a low arc like the phases of a month. They get full one after the other as the panel comes up. */
@Composable
private fun Procession(songs: Int, comes: Boolean, come: () -> Float) {
    val colors = Nour.colors
    val moon = rememberMoon()
    val count = songs.coerceIn(1, 9)
    // Songs come from the side where the other phone stands in the sky, and go there.
    val back = (LocalLayoutDirection.current == LayoutDirection.Ltr) == comes
    Spacer(Modifier.fillMaxWidth().height(104.dp).drawWithCache {
        val nights = List(count) { Night(colors.shadow) }
        val step = minOf(38.dp.toPx(), (size.width - 32.dp.toPx()) / count)
        onDrawBehind {
            val part = come()
            for (i in 0 until count) {
                val at = i - (count - 1) / 2f
                val place = (if (back) i else count - 1 - i) / count.toFloat()
                val there = (part * 1.7f - 0.7f * place).coerceIn(0f, 1f)
                val shift = (1 - there) * (if (back) 1 else -1) * 90.dp.toPx()
                val middle = Offset(size.width / 2 + at * step + shift, 40.dp.toPx() + at * at * 2.2.dp.toPx())
                val radius = minOf(13.dp.toPx(), step * 0.42f)
                val phase = 0.5f * there * (1 - 0.72f * place)
                if (moon == null) drawCircle(colors.line, radius, middle, there) else if (there > 0f) moonlight(moon, middle, radius * (0.5f + 0.5f * there), nights[i], if (back) phase else 1 - phase)
                drawCircle(colors.muted, radius * (0.5f + 0.5f * there), middle, 0.35f * there, Stroke(1.dp.toPx()))
            }
        }
    })
}

/**
 * In the player, while two phones play together or look for each other: how they are getting on, and the way to their page. On small screens it takes
 * the place of another strip, so it must not be higher than that.
 */
@Composable
internal fun TogetherStrip(state: State<NearState>, onOpen: () -> Unit, send: (NearAction) -> Unit) {
    // While it goes away it shows what it showed.
    var last by remember { mutableStateOf(state.value) }
    if (state.value.binds) last = state.value
    val now = last
    val together = now.together
    Row(
        Modifier.fillMaxWidth().lineAbove().clickable(onClickLabel = stringResource(R.string.near_open), onClick = onOpen).heightIn(min = 60.dp).padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Eclipse(now)
        Column(Modifier.weight(1f)) {
            Text(if (together != null) stringResource(R.string.near_with, now.peer.orEmpty()) else stringResource(NearR.string.near_lost, now.lost.orEmpty()))
            Text(together?.words(brief = true) ?: stringResource(R.string.near_comes_back), style = Nour.type.small, color = Nour.colors.muted, lines = 3)
        }
        val late = together?.lateMs
        if (together != null && !together.leads && together.missing.any { it.hash.isNotEmpty() } && !together.asked && now.receiving?.stage != Transfer.Stage.RUNNING)
            TextButton(pluralStringResource(R.plurals.near_get, together.missing.size)) { send(NearAction.AskForMissing) }
        else {
            if (together?.phase == Phase.IN_STEP && late != null) Text("\u200E${abs(late).roundToInt()} ms", style = Nour.type.mono, color = Nour.colors.muted)
            Icon(Icons.Forward, Nour.colors.muted, 18.dp)
        }
    }
}

/** Two phones play together, or did a moment ago and look for each other. */
internal val NearState.binds get() = together != null || lost != null

/** The same picture as on the page of the phones, small enough for a line. */
@Composable
internal fun Eclipse(state: NearState, modifier: Modifier = Modifier) {
    val colors = Nour.colors
    val scene = state.scene(true)
    val union by animateFloatAsState(if (state.together == null) 0f else scene.union, Nour.settle(700), label = "union")
    val total by animateFloatAsState(if (scene.total) 1f else 0f, Nour.settle(500), label = "total")
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    Spacer(modifier.size(36.dp, 28.dp).drawBehind {
        val radius = 9.dp.toPx()
        val way = Offset(side * 0.94f, -0.34f) * (radius * 0.95f * (1 - union))
        val sun = center - way
        if (total > 0f) drawCircle(
            Brush.radialGradient(0.6f to colors.accent.copy(alpha = 0.55f), 1f to colors.accent.copy(alpha = 0f), center = sun, radius = radius * 1.75f), radius * 1.75f, sun, total,
        )
        drawCircle(colors.accent, radius, sun)
        drawCircle(colors.disc, radius * 0.98f, center + way)
        drawCircle(lerp(colors.muted, colors.accent, total), radius * 0.98f, center + way, 0.9f, Stroke(1.dp.toPx()))
    })
}

/** Something that happened with the other phone. */
@Composable
internal fun NearNotice(notice: Notice, onGone: () -> Unit) {
    val name = notice.name ?: stringResource(R.string.near_somebody)
    val text = when (notice.what) {
        Notice.What.NO_ANSWER -> stringResource(R.string.near_no_answer, name)
        Notice.What.LOST -> stringResource(R.string.near_broke_off, name)
        Notice.What.ENDED -> stringResource(R.string.near_ended, name)
        Notice.What.OTHER_VERSION -> stringResource(R.string.near_other_version, name)
        Notice.What.DECLINED -> stringResource(R.string.near_said_no, name)
        Notice.What.LEFT -> stringResource(R.string.near_left_us, name)
        Notice.What.SONGS_DECLINED -> stringResource(R.string.near_songs_declined, name)
        Notice.What.ALL_THERE -> stringResource(R.string.near_all_there, name)
        Notice.What.NOTHING_TO_SEND -> stringResource(R.string.near_nothing)
        Notice.What.TOO_MANY -> stringResource(R.string.near_too_many)
    }
    NoticeBar(text, notice, onGone)
}
