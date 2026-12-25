// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Paint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Landing
import io.github.abdelrahmanmahmoud237.nourman.theme.Moon
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/*
 * Pictures of numbers. A day is a moon, and the lit part of its area is the day's share of the longest one. A year is a corona: one
 * ray for each day around a dark disc. Everything has one color, and only what the user points at gets the accent. Time runs from
 * left to right in every language.
 */

/** A number whose digits roll to their new values, like those of a counter. */
@Composable
internal fun Rolling(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Nour.colors.text, spoken: String = text) {
    val measurer = rememberTextMeasurer(24)
    val zero = text.firstOrNull(Char::isDigit)?.let { it - it.digitToInt() } ?: '0'
    val digits = remember(style, zero, measurer) { List(10) { measurer.measure("${zero + it}", style, maxLines = 1) } }
    // Numbers read from left to right, also between words that do not. The whole runs as its own words do, whatever the page does.
    val runs = remember(text) { Regex("\\d+|\\D+").findAll(text).map { it.value }.toList() }
    val mirrored = remember(text) { text.any { Character.getDirectionality(it).let { way -> way == Character.DIRECTIONALITY_RIGHT_TO_LEFT || way == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } } }
    CompositionLocalProvider(LocalLayoutDirection provides if (mirrored) LayoutDirection.Rtl else LayoutDirection.Ltr) { Row(modifier.clearAndSetSemantics { this.text = AnnotatedString(spoken) }) {
        for ((i, run) in runs.withIndex()) key(i) {
            if (run[0].isDigit()) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row { for (place in run.indices) key(run.length - place) { Digit(run[place].digitToInt(), digits, color) } }
            } else Text(run, style = style, color = color)
        }
    } }
}

@Composable
private fun Digit(digit: Int, digits: List<TextLayoutResult>, color: Color) {
    val at by animateFloatAsState(digit.toFloat(), Nour.settle(620), label = "digit")
    Spacer(Modifier.layout { measurable, _ ->
        val low = at.toInt().coerceIn(0, 9)
        val width = lerp(digits[low].size.width.toFloat(), digits[(low + 1).coerceAtMost(9)].size.width.toFloat(), at - low).toInt()
        val placeable = measurable.measure(Constraints.fixed(width, digits[0].size.height))
        layout(width, placeable.height) { placeable.place(0, 0) }
    }.clipToBounds().drawWithCache {
        onDrawBehind {
            val low = at.toInt().coerceIn(0, 9)
            val part = at - low
            translate(top = -part * size.height) { drawText(digits[low], color) }
            if (part > 0 && low < 9) translate(top = (1 - part) * size.height) { drawText(digits[low + 1], color) }
        }
    })
}

/** The [Moon.phase] of a growing moon of which [share] is lit. A little of something can always be seen. */
internal fun phaseOf(share: Float): Float = (acos(1 - 2 * share.coerceIn(0.02f, 1f)) / (2 * PI)).toFloat()

/** Draws a moon of which [share] is lit. */
internal fun DrawScope.moon(path: Path, middle: Offset, radius: Float, share: Float, lit: Color, dark: Color, line: Color) {
    if (dark.isSpecified) drawCircle(dark, radius, middle)
    if (share > 0f) {
        path.rewind()
        Moon.outline(path, middle, radius, phaseOf(share))
        drawPath(path, lit)
    }
    val hair = 1.dp.toPx()
    drawCircle(line, radius - hair / 2, middle, style = Stroke(hair))
}

/** One day. [share] is null if it is still to come. */
@Composable
private fun Day(share: Float?, chosen: Boolean, name: String, spoken: String, diameter: Dp, entrance: Entrance, place: Int, modifier: Modifier, strong: Boolean, onClick: () -> Unit) {
    val colors = Nour.colors
    val lit by animateFloatAsState(share ?: 0f, Nour.settle(420), label = "lit")
    Column(
        modifier.then(if (share == null) Modifier.clearAndSetSemantics { } else Modifier.clickable(role = Role.RadioButton, onClick = onClick).semantics { contentDescription = spoken; selected = chosen })
            .heightIn(min = 48.dp).padding(vertical = 4.dp),
        Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.size(diameter).drawWithCache {
            val path = Path()
            val r = size.minDimension / 2
            onDrawBehind {
                moon(path, center, r, lit * entrance.progress(place), colors.text, if (share == null) Color.Unspecified else colors.raised, if (share == null) colors.line.copy(alpha = 0.4f) else colors.line)
                if (chosen) drawCircle(colors.accent, r + 3.dp.toPx(), style = Stroke(1.5.dp.toPx()))
            }
        })
        Text(name, style = Tiny, color = if (strong || chosen) colors.text else if (share == null) colors.muted.copy(alpha = 0.55f) else colors.muted)
    }
}

/** Labels in charts. They grow with the font size of the phone, but only as far as they fit. */
internal val Tiny: TextStyle @Composable get() = Nour.type.mono.copy(fontSize = 11.sp / (LocalDensity.current.fontScale / 1.2f).coerceAtLeast(1f), lineHeight = 13.sp)

/** What [Moons] and [Columns] need to know about one of their marks. */
internal class Mark(val value: Long, val name: String, val spoken: String, val exists: Boolean = true)

/** Days as moons, seven in a row. The first stands in column [from]. [heads] are the names of the columns. */
@Composable
internal fun Moons(days: List<Mark>, from: Int, heads: List<String>?, today: Int, chosen: Int?, entrance: Entrance, diameter: Dp, onChoose: (Int?) -> Unit, modifier: Modifier = Modifier, rows: Int? = null) {
    val most = remember(days) { days.maxOf { it.value }.coerceAtLeast(1) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier.fillMaxWidth()) {
            if (heads != null) Row(Modifier.padding(bottom = 4.dp)) { for (head in heads) Box(Modifier.weight(1f), Alignment.Center) { Text(head, style = Tiny, color = Nour.colors.muted) } }
            // Months need four to six rows. If all of them have six, nothing below jumps from one to the next.
            for (row in 0 until (rows ?: ((from + days.size + 6) / 7))) Row(Modifier.fillMaxWidth()) {
                for (column in 0 until 7) {
                    val i = row * 7 + column - from
                    val day = days.getOrNull(i)
                    if (day == null) Spacer(Modifier.weight(1f).height(48.dp)) else Day(
                        if (day.exists) day.value.toFloat() / most else null, chosen == i, day.name, day.spoken, diameter, entrance, 2 + i * 10 / days.size, Modifier.weight(1f), i == today,
                    ) { onChoose(if (chosen == i) null else i) }
                }
            }
        }
    }
}

/** A tap chooses what is under it, or nothing if that was chosen already. Holding and moving chooses one after the other. */
@Composable
private fun Modifier.chooses(chosen: Int?, at: (Offset, IntSize) -> Int?, onChoose: (Int?) -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val now by rememberUpdatedState(chosen)
    val where by rememberUpdatedState(at)
    val choose by rememberUpdatedState(onChoose)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            try {
                val up = withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() } ?: return@awaitEachGesture
                up.consume()
                val mark = where(up.position, size)
                choose(if (mark == now) null else mark)
            } catch (_: PointerEventTimeoutCancellationException) {
                var last = where(down.position, size) ?: return@awaitEachGesture
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                choose(last)
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    val mark = where(change.position, size)
                    if (mark != null && mark != last) { last = mark; haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); choose(mark) }
                    val ends = change.changedToUp()
                    change.consume()
                    if (ends) break
                }
            }
        }
    }
}

/** Steps for the lines behind columns, in minutes. */
private val Steps = longArrayOf(5, 10, 15, 30, 60, 120, 180, 300, 600, 1200, 3000, 6000, 12_000, 30_000, 60_000)

/** The distance between the lines behind columns up to [most] milliseconds: a round length of time, so that there are up to three. */
internal fun stepFor(most: Long): Long = (Steps.firstOrNull { it * 60_000 * 3 >= most } ?: ceil(most / 180_000.0).toLong()) * 60_000

/** Columns that stand on a line. Marks with an empty name have none written below them. [strong] stands out. */
@Composable
internal fun Columns(marks: List<Mark>, words: Words, chosen: Int?, entrance: Entrance, place: Int, onChoose: (Int?) -> Unit, modifier: Modifier = Modifier, height: Dp = 132.dp, strong: Int? = null) {
    val colors = Nour.colors
    val measurer = rememberTextMeasurer()
    val style = Tiny
    val corner = Nour.look.corner
    val most = remember(marks) { marks.maxOf { it.value } }
    val step = stepFor(most.coerceAtLeast(1))
    // The longest column takes all of the height, so the uppermost line may lie below its end.
    val scale = maxOf(most, step)
    val lines = (scale / step).toInt()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(height).chooses(chosen, { at, size -> (at.x / size.width * marks.size).toInt().coerceIn(marks.indices).takeIf { marks[it].exists } }, onChoose).drawWithCache {
                val path = Path()
                val names = List(lines) { measurer.measure(words.duration(step * (it + 1)), style, maxLines = 1) }
                val top = names[0].size.height + 2.dp.toPx()
                val room = size.height - top
                val slot = size.width / marks.size
                val width = (slot * 0.62f).coerceAtMost(24.dp.toPx())
                val hair = 1.dp.toPx()
                val round = CornerRadius(corner.dp.toPx().coerceAtMost(width / 3))
                onDrawBehind {
                    for (i in 0..lines) {
                        val y = size.height - room * i * step / scale
                        drawRect(if (i == 0) colors.muted else colors.line, Offset(0f, y - if (i == 0) hair else 0f), Size(size.width, hair), if (i == 0) 0.6f else 1f)
                        if (i > 0) drawText(names[i - 1], colors.muted, Offset(0f, y - names[i - 1].size.height - hair))
                    }
                    for (i in marks.indices) {
                        val tall = room * marks[i].value / scale * entrance.progress(place + i * 8 / marks.size)
                        if (tall <= 0f) continue
                        val x = slot * (i + 0.5f) - width / 2
                        path.rewind()
                        path.addRoundRect(RoundRect(Rect(x, size.height - hair - tall.coerceAtLeast(hair), x + width, size.height - hair), round, round, CornerRadius.Zero, CornerRadius.Zero))
                        drawPath(path, if (i == chosen) colors.accent else colors.text, if (i == chosen || chosen == null && (strong == null || strong == i)) 1f else 0.45f)
                    }
                }
            }) { Row(Modifier.fillMaxSize()) { for (mark in marks) Box(Modifier.weight(1f).fillMaxHeight().then(if (mark.exists) Modifier.semantics { contentDescription = mark.spoken } else Modifier)) } }
            Row(Modifier.fillMaxWidth().padding(top = 5.dp).clearAndSetSemantics { }) {
                marks.forEachIndexed { i, mark -> Box(Modifier.weight(1f).unbounded(), Alignment.TopCenter) { if (mark.name.isNotEmpty()) Text(mark.name, style = Tiny, color = if (i == chosen) colors.text else colors.muted) } }
            }
        }
    }
}

/** Makes its content smaller if it is wider than the room for it. */
internal fun Modifier.fits() = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints())
    val scale = if (constraints.hasBoundedWidth && placeable.width > constraints.maxWidth) constraints.maxWidth / placeable.width.toFloat() else 1f
    layout((placeable.width * scale).toInt(), (placeable.height * scale).toInt()) {
        placeable.placeWithLayer(0, 0) { transformOrigin = TransformOrigin(0f, 0f); scaleX = scale; scaleY = scale }
    }
}

/** Lets a label be wider than its column. */
private fun Modifier.unbounded() = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
    layout(constraints.maxWidth, placeable.height) { placeable.place((constraints.maxWidth - placeable.width) / 2, 0) }
}

/**
 * Rays around a dark disc, one for each of [values], beginning at the top. [names] stand inside of the rim, at places from 0 to 1.
 * [grown] goes from 0 to 1 while the rays come out, one after the other. The outer circle is as far as the longest ray, [scale] says how long that is.
 */
@Composable
internal fun Corona(
    values: List<Long>, names: List<Pair<Float, String>>, scale: String, chosen: Int?, grown: () -> Float, modifier: Modifier = Modifier,
    spoken: List<String> = emptyList(), onChoose: ((Int?) -> Unit)? = null, content: @Composable BoxScope.() -> Unit,
) {
    val colors = Nour.colors
    val measurer = rememberTextMeasurer(40)
    val style = Tiny
    val most = remember(values) { values.maxOf { it }.coerceAtLeast(1) }
    val choose = if (onChoose == null) Modifier else Modifier.chooses(chosen, { at, size ->
        val x = at.x - size.width / 2f
        val y = at.y - size.height / 2f
        // Only the rays and the rim react. The disc belongs to what stands in it.
        if (hypot(x, y) < size.width * RIM / 2 * 0.82f) null else ((atan2(x, -y) / (2 * PI) + 1) % 1 * values.size).toInt().coerceIn(values.indices)
    }, onChoose)
    Box(modifier.aspectRatio(1f).then(choose).drawWithCache {
        val outside = size.minDimension / 2 - 1.dp.toPx()
        val rim = outside * RIM
        val from = rim + 3.dp.toPx()
        val room = outside - from
        val n = values.size
        val slot = 2 * PI.toFloat() * from / n
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = (slot * 0.6f).coerceIn(1.dp.toPx() * 0.8f, 9.dp.toPx()) }
        val rays = FloatArray(4 * n)
        val labels = names.map { it.first to measurer.measure(it.second, style, maxLines = 1) }
        val farthest = measurer.measure(scale, style, maxLines = 1)
        val hair = Stroke(1.dp.toPx())
        fun angle(place: Float) = (place * 2 * PI).toFloat()
        onDrawBehind {
            val now = grown()
            drawCircle(colors.shadow, rim)
            drawCircle(colors.line, rim, style = hair)
            drawCircle(colors.line, outside, style = hair, alpha = 0.7f)
            var lines = 0
            for (i in 0 until n) {
                if (values[i] <= 0) continue
                val out = Landing.transform((now * 1.5f - i / n.toFloat()).coerceIn(0f, 0.5f) * 2)
                if (out <= 0f) continue
                val at = angle((i + 0.5f) / n)
                val far = from + (room * values[i] / most * out).coerceAtLeast(1.dp.toPx())
                rays[lines++] = center.x + sin(at) * from
                rays[lines++] = center.y - cos(at) * from
                rays[lines++] = center.x + sin(at) * far
                rays[lines++] = center.y - cos(at) * far
            }
            paint.color = colors.text.copy(alpha = if (chosen == null) 0.92f else 0.5f).toArgb()
            drawIntoCanvas { it.nativeCanvas.drawLines(rays, 0, lines, paint) }
            if (chosen != null) {
                val at = angle((chosen + 0.5f) / n)
                fun point(far: Float) = Offset(center.x + sin(at) * far, center.y - cos(at) * far)
                drawLine(colors.accent, point(rim - 5.dp.toPx()), point(from + (room * values[chosen] / most).coerceAtLeast(3.dp.toPx())), maxOf(paint.strokeWidth, 2.dp.toPx()))
            }
            // The light that brings the rays out runs along the rim.
            if (now > 0f && now < 1f) drawArc(
                colors.accent, -90f + 360 * (now * 1.5f - 0.5f).coerceIn(0f, 1f), 360 * ((now * 1.5f).coerceAtMost(1f) - (now * 1.5f - 0.5f).coerceIn(0f, 1f)), false,
                center - Offset(rim, rim), Size(2 * rim, 2 * rim), style = Stroke(1.5.dp.toPx()),
            )
            for ((place, label) in labels) {
                val at = angle(place)
                // Wide names need more room at the sides than above and below.
                val far = rim - 4.dp.toPx() - (abs(sin(at)) * label.size.width + abs(cos(at)) * label.size.height) / 2
                drawText(label, colors.muted, Offset(center.x + sin(at) * far - label.size.width / 2, center.y - cos(at) * far - label.size.height / 2))
            }
            if (scale.isNotEmpty()) {
                // Written into the line itself.
                val place = Offset(center.x - farthest.size.width / 2, center.y - outside - farthest.size.height / 2 + 1.dp.toPx())
                drawText(farthest, colors.muted, place.copy(y = place.y.coerceAtLeast(0f)))
            }
        }
    }, Alignment.Center) {
        if (spoken.isNotEmpty()) Row(Modifier.fillMaxSize()) { for (part in spoken) Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = part }) }
        content()
    }
}

/** The rim of the disc of a [Corona], as a part of the whole. */
internal const val RIM = 0.68f
