// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Glyph
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.LiveIcon
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.Wordmark
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import java.io.File
import java.io.OutputStream
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The pictures of a review that can be shared. */
private enum class Motif(val label: Int) { YEAR(R.string.card_year), SONGS(R.string.card_songs), MOON(R.string.card_moon) }

/** The size of the pictures. They look the same on every phone, whatever its screen and text size are. */
private const val WIDE = 1080
private const val HIGH = 1920
private val Fixed = Density(WIDE / 360f, 1f)

/** The end of the review: pictures of it to share or save, and its songs to play. */
@Composable
internal fun ToKeep(orbit: Orbit, show: Show, words: Words, model: LibraryViewModel, connection: PlayerConnection) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var motif by rememberSaveable { mutableStateOf(Motif.YEAR) }
    val layer = rememberGraphicsLayer()
    val number = words.year(orbit.period.first)
    val name = stringResource(R.string.orbit, number)
    var made by rememberSaveable { mutableStateOf(false) }
    var saved by remember { mutableStateOf<Boolean?>(null) }
    val save = rememberLauncherForActivityResult(CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch { saved = keep(layer) { context.contentResolver.openOutputStream(uri, "wt") } }
    }
    val songs = remember(orbit) { orbit.report.songs.filter { it.here }.map { it.song } }
    val choices: @Composable () -> Unit = {
        Row(Modifier.comes(show, 0.7f), Arrangement.spacedBy(8.dp)) { for (one in Motif.entries) Choice(stringResource(one.label), one == motif) { motif = one; saved = null } }
    }
    val buttons: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().comes(show, 0.9f)) {
            Deed(Icons.Share, R.string.share, R.string.share_picture) { scope.launch { share(context, layer, name) } }
            Deed(Icons.Picture, if (saved == true) R.string.saved else R.string.save, if (saved == true) R.string.picture_saved else R.string.save_picture, saved == true) { save.launch("$name ${motif.name.lowercase()}.png") }
            if (songs.isNotEmpty()) {
                Deed(Icons.Play, R.string.play, R.string.play_year) { connection.send(PlayerAction.PlaySongs(songs)) }
                Deed(Icons.Playlist, if (made) R.string.playlist_is_made else R.string.playlist, if (made) R.string.playlist_made else R.string.make_playlist, made) {
                    if (!made) model.send(LibraryAction.MakePlaylist(name, songs.map { it.id }))
                    made = true
                }
            }
        }
        if (saved == false) Text(stringResource(R.string.picture_not_saved), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Nour.type.small, Nour.colors.muted)
    }
    val spoken = stringResource(R.string.card_picture, stringResource(motif.label))
    val card: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier, Alignment.Center) {
            Card(layer, Modifier.comes(show, 0f, Arrivals.Turn, 1.2f).clearAndSetSemantics { contentDescription = spoken }) {
                when (motif) { Motif.YEAR -> OfYear(orbit, words); Motif.SONGS -> OfSongs(orbit, words); Motif.MOON -> OfMoon(orbit, words) }
            }
        }
    }
    if (isWide()) Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 4.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
        card(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) { choices(); buttons() }
    } else Column(Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        choices()
        card(Modifier.weight(1f).fillMaxWidth())
        buttons()
    }
}

/** Something to do with the review: an icon with a short word below it. [spoken] says it in full, and [done] that it has happened. */
@Composable
private fun RowScope.Deed(icon: Glyph, label: Int, spoken: Int, done: Boolean = false, onClick: () -> Unit) {
    val said = stringResource(spoken)
    val tint = if (done) Nour.colors.accent else Nour.colors.text
    Column(
        Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = said; role = Role.Button; if (done) liveRegion = LiveRegionMode.Polite; onClick { onClick(); true } }
            .heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        LiveIcon(icon, tint)
        Text(stringResource(label), Modifier.fits(), Nour.type.small)
    }
}

/** A picture that is drawn in its own size and shown as large as there is room. It tilts under the finger like a card in the hand. */
@Composable
private fun Card(layer: GraphicsLayer, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = Nour.colors
    val x = remember { Animatable(0f) }
    val y = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val calm = Nour.calm
    Box(
        modifier.pointerInput(calm) {
            if (calm) return@pointerInput
            awaitEachGesture {
                var change = awaitFirstDown(requireUnconsumed = false)
                while (change.pressed) {
                    val to = change.position
                    scope.launch { x.animateTo((to.x / size.width * 2 - 1).coerceIn(-1f, 1f), spring(Spring.DampingRatioNoBouncy, 500f)) }
                    scope.launch { y.animateTo((to.y / size.height * 2 - 1).coerceIn(-1f, 1f), spring(Spring.DampingRatioNoBouncy, 500f)) }
                    change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == change.id } ?: break
                }
                scope.launch { x.animateTo(0f, Nour.settle(700)) }
                scope.launch { y.animateTo(0f, Nour.settle(700)) }
            }
        }.graphicsLayer {
            cameraDistance = 900.dp.toPx() / 72
            rotationY = 15f * x.value
            rotationX = -11f * y.value
        }.drawWithContent {
            drawContent()
            // The light stays where it is, so it moves over the card when that is turned.
            val strength = hypot(x.value, y.value).coerceAtMost(1f)
            if (strength > 0.01f) {
                val at = size.width * (0.5f - 0.9f * x.value)
                drawRect(Brush.linearGradient(listOf(Color.Transparent, colors.text.copy(alpha = 0.10f * strength), Color.Transparent), Offset(at - size.width * 0.35f, 0f), Offset(at + size.width * 0.35f, size.height * 0.3f)))
            }
            drawRect(colors.line, style = Stroke(1.dp.toPx()))
        },
    ) {
        Box(Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(Constraints.fixed(WIDE, HIGH))
            val scale = minOf(constraints.maxWidth / WIDE.toFloat(), constraints.maxHeight / HIGH.toFloat())
            layout((WIDE * scale).toInt(), (HIGH * scale).toInt()) { placeable.placeWithLayer(0, 0) { transformOrigin = TransformOrigin(0f, 0f); scaleX = scale; scaleY = scale } }
        }.drawWithContent {
            layer.record(size = IntSize(WIDE, HIGH)) { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }) {
            CompositionLocalProvider(LocalDensity provides Fixed) {
                Column(Modifier.fillMaxSize().clipToBounds().background(colors.surface).nightSky((-40).dp, 0.34f).padding(horizontal = 26.dp).padding(top = 30.dp, bottom = 26.dp)) {
                    content()
                    Wordmark(stringResource(R.string.brand_gray), stringResource(R.string.brand_white))
                }
            }
        }
    }
}

@Composable
private fun Headline(orbit: Orbit, words: Words) = BasicText(orbitName(words.year(orbit.period.first)), style = Nour.type.display.copy(fontSize = 44.sp, lineHeight = 48.sp), maxLines = 1)

@Composable
private fun ColumnScope.OfYear(orbit: Orbit, words: Words) {
    val totals = orbit.overview.totals
    Headline(orbit, words)
    Corona(orbit.times, remember(orbit, words) { monthMarks(orbit.period, words) }, "", null, { 1f }, Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Column(Modifier.fillMaxWidth(RIM * 0.8f), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(words.duration(totals.heardMs), Modifier.fits(), Nour.type.display.copy(color = Nour.colors.text, fontSize = 58.sp, lineHeight = 64.sp), maxLines = 1)
            Text(pluralStringResource(R.plurals.songs, totals.songs, totals.songs), style = Nour.type.body, color = Nour.colors.muted)
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp)) {
        Ranking(R.string.top_songs, orbit.report.songs.map { it.song.title }, words, Modifier.weight(1f))
        Ranking(R.string.top_artists, orbit.report.artists.map { it.group.name.orEmpty() }, words, Modifier.weight(1f))
    }
    Spacer(Modifier.weight(1f))
}

@Composable
private fun Ranking(title: Int, names: List<String>, words: Words, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(5.dp)) {
    if (names.isEmpty()) return@Column
    Text(stringResource(title), Modifier.padding(bottom = 3.dp), Nour.type.small, Nour.colors.muted)
    names.take(5).forEachIndexed { i, name ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(words.number(i + 1), Modifier.alignByBaseline(), Nour.type.mono.copy(fontSize = 12.sp), Nour.colors.muted)
            Text(name, Modifier.alignByBaseline(), Nour.type.body.copy(fontSize = 15.sp, lineHeight = 19.sp))
        }
    }
}

@Composable
private fun ColumnScope.OfSongs(orbit: Orbit, words: Words) {
    Headline(orbit, words)
    Text(stringResource(R.string.top_songs), Modifier.padding(top = 2.dp, bottom = 20.dp), Nour.type.large, Nour.colors.muted)
    Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
        orbit.report.songs.take(5).forEachIndexed { i, heard ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Box(Modifier.size(78.dp)) { Cover(heard.song.art, Covers.Size.FULL) }
                Column(Modifier.weight(1f)) {
                    Text(heard.song.title, style = Nour.type.large.copy(fontSize = 19.sp, lineHeight = 23.sp), lines = 2)
                    Text(heard.song.artist ?: stringResource(R.string.unknown_artist), style = Nour.type.small, color = Nour.colors.muted)
                }
                Text(words.number(i + 1), style = Nour.type.display.copy(fontSize = 34.sp, lineHeight = 38.sp), color = if (i == 0) Nour.colors.text else Nour.colors.muted)
            }
        }
    }
}

@Composable
private fun ColumnScope.OfMoon(orbit: Orbit, words: Words) {
    Headline(orbit, words)
    Text(stringResource(R.string.chapter_moon), Modifier.padding(top = 2.dp), Nour.type.large, Nour.colors.muted)
    PhaseMoon(orbit.phase, { 1f }, Modifier.weight(1f).fillMaxWidth().padding(22.dp))
    Column(Modifier.fillMaxWidth().padding(bottom = 30.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        BasicText(stringResource(moonName(orbit.phase)), style = Nour.type.display.copy(color = Nour.colors.text, fontSize = 34.sp, lineHeight = 38.sp))
        MoonNotes(orbit, words)
    }
}

/** Writes the picture in [layer] to what [open] opens. */
private suspend fun keep(layer: GraphicsLayer, open: () -> OutputStream?): Boolean {
    val drawn = layer.toImageBitmap().asAndroidBitmap()
    var done = false
    val written = Storage.attempt {
        withContext(Dispatchers.IO) {
            val bitmap = if (drawn.config == Bitmap.Config.HARDWARE) drawn.copy(Bitmap.Config.ARGB_8888, false) else drawn
            open()?.use { done = bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    return written && done
}

/** Hands the picture in [layer] to an app the user chooses. Only that app may read it, and only this one file. */
private suspend fun share(context: Context, layer: GraphicsLayer, name: String) {
    val file = File(context.cacheDir, "shared").run { mkdirs(); File(this, "nourman.png") }
    if (!keep(layer) { file.outputStream() }) return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.shared", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TITLE, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(name, uri)
    context.startActivity(Intent.createChooser(send, null))
}
