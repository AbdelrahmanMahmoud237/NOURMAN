// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.abdelrahmanmahmoud237.nourman.player.Band
import io.github.abdelrahmanmahmoud237.nourman.player.Equalizer
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import kotlin.math.roundToInt

/** From the middle to the edge, in dB. More than one band can give, because neighbors add up. */
private const val REACH = 15f
private const val POINTS = 100

/**
 * Ten handles that follow the finger, and the curve of what all bands together really do. Low tones are on the left in
 * every language.
 */
@Composable
internal fun EqualizerGraph(equalizer: Equalizer, chosen: Int, onChoose: (Int) -> Unit, onChange: (band: Int, gain: Float) -> Unit) {
    val colors = Nour.colors
    val latest by rememberUpdatedState(equalizer)
    val change by rememberUpdatedState(onChange)
    val choose by rememberUpdatedState(onChoose)
    var held by remember { mutableIntStateOf(-1) }
    // Where the finger is, which is between two steps most of the time.
    var heldGain by remember { mutableFloatStateOf(0f) }
    val count = Equalizer.CENTERS.size
    // The handles stand in the middle of equally wide columns, half an octave from the sides.
    val curve = remember(equalizer.gains, equalizer.bands) { FloatArray(POINTS + 1) { equalizer.response(tone(it / POINTS.toFloat())).toFloat() } }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column {
            Box(
                Modifier.fillMaxWidth().height(220.dp).clipToBounds().pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val band = (down.position.x / size.width * count).toInt().coerceIn(0, count - 1)
                        val drag = awaitVerticalTouchSlopOrCancellation(down.id) { pointer, _ -> pointer.consume() }
                        if (drag != null) {
                            choose(band)
                            held = band
                            heldGain = latest.gains[band]
                            var last = heldGain
                            // Relative to where it was, so a touch beside the handle does not make it jump.
                            verticalDrag(drag.id) {
                                heldGain = (heldGain - (it.position.y - it.previousPosition.y) / size.height * 2 * REACH).coerceIn(Band.GAINS)
                                it.consume()
                                val step = (heldGain * 2).roundToInt() / 2f
                                if (step != last) { last = step; change(band, step) }
                            }
                            held = -1
                        } else if (currentEvent.changes.firstOrNull { it.id == down.id }?.changedToUp() == true) choose(band)
                    }
                }.drawBehind {
                    fun y(gain: Float) = size.height * (0.5f - gain / (2 * REACH))
                    val hair = 1.dp.toPx()
                    for (gain in listOf(-12f, -6f, 0f, 6f, 12f)) drawRect(if (gain == 0f) colors.muted else colors.line, Offset(0f, y(gain)), Size(size.width, hair))
                    val path = Path()
                    curve.forEachIndexed { i, gain -> if (i == 0) path.moveTo(0f, y(gain)) else path.lineTo(size.width * i / POINTS, y(gain)) }
                    drawPath(path, if (equalizer.on) colors.accent else colors.muted, style = Stroke(2.dp.toPx()))
                    for (band in 0 until count) {
                        val x = size.width * (band + 0.5f) / count
                        val at = y(if (held == band) heldGain else equalizer.gains[band])
                        drawRect(colors.line, Offset(x - hair / 2, minOf(at, y(0f))), Size(hair, kotlin.math.abs(at - y(0f))))
                        val w = 14.dp.toPx()
                        val h = 6.dp.toPx()
                        drawRect(if (held == band) colors.accent else if (chosen == band) colors.text else colors.muted, Offset(x - w / 2, at - h / 2), Size(w, h))
                    }
                },
            ) {
                Row(Modifier.fillMaxWidth()) {
                    Equalizer.CENTERS.forEachIndexed { i, center ->
                        Box(
                            Modifier.weight(1f).fillMaxHeight().semantics {
                                contentDescription = hertz(center)
                                stateDescription = decibels(equalizer.gains[i])
                                selected = chosen == i
                                progressBarRangeInfo = ProgressBarRangeInfo(equalizer.gains[i], Band.GAINS, 47)
                                setProgress { change(i, ((it * 2).roundToInt() / 2f).coerceIn(Band.GAINS)); true }
                            },
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Equalizer.CENTERS.forEachIndexed { i, center ->
                    Box(Modifier.weight(1f), Alignment.Center) {
                        Text(
                            if (center >= 1000) "${(center / 1000).roundToInt()}k" else "${center.toInt()}", style = Nour.type.mono.copy(fontSize = 10.sp / (LocalDensity.current.fontScale / 1.4f).coerceAtLeast(1f)),
                            color = if (chosen == i) colors.text else colors.muted,
                        )
                    }
                }
            }
        }
    }
}

/** The frequency at [place], 0 to 1, across the graph. */
private fun tone(place: Float): Float = (Equalizer.CENTERS[0] * Math.pow(2.0, place * 10.0 - 0.5)).toFloat()
