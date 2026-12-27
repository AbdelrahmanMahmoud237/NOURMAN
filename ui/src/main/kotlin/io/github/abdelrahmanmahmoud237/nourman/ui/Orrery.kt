// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import io.github.abdelrahmanmahmoud237.nourman.player.Output
import io.github.abdelrahmanmahmoud237.nourman.player.Outputs
import io.github.abdelrahmanmahmoud237.nourman.theme.Directed
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Night
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.moonlight
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberCorona
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberMoon
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Fronts of light that run out from one point for as long as something goes on there. In low-power mode there are none. */
@Stable
internal class Waves(color: Color, private val clock: State<Float>?, private val strength: () -> Float) {
    private val front = Brush.radialGradient(
        0.74f to color.copy(alpha = 0f), 0.955f to color.copy(alpha = 0.55f), 0.985f to color, 1f to color.copy(alpha = 0f), center = Offset.Zero, radius = SIZE,
    )

    /** Draws them on their way [from] one distance [to] another. [most] is how bright they are at the start. */
    fun DrawScope.run(middle: Offset, from: Float, to: Float, most: Float) {
        val light = strength() * most
        if (clock == null || light < 0.004f) return
        for (i in 0 until FRONTS) {
            val way = way(i)
            val scale = (from + (to - from) * way) / SIZE
            withTransform({ translate(middle.x, middle.y); scale(scale, scale, Offset.Zero) }) { drawCircle(front, SIZE, Offset.Zero, light * (1 - way).pow(1.2f)) }
        }
    }

    /** How much a place that is [far] of the way out shines: most when a front arrives, then less and less. */
    fun at(far: Float): Float {
        if (clock == null) return 0f
        var most = 0f
        for (i in 0 until FRONTS) { val past = way(i) - far; if (past in 0f..ECHO) most = maxOf(most, 1 - past / ECHO) }
        return most * strength()
    }

    private fun way(front: Int) = (clock!!.value + front.toFloat() / FRONTS) % 1

    companion object {
        private const val SIZE = 100f
        private const val FRONTS = 3
        private const val ECHO = 0.16f
    }
}

@Composable
internal fun rememberWaves(on: Boolean, color: Color = Nour.colors.accent, millis: Int = 5400): Waves {
    val runs = on && !Nour.calm
    val strength = animateFloatAsState(if (runs) 1f else 0f, tween(if (Nour.calm) 0 else 900), label = "strength of waves")
    val fades by remember { derivedStateOf { strength.value > 0f } }
    val clock = if (runs || fades) rememberInfiniteTransition(label = "waves").animateFloat(0f, 1f, infiniteRepeatable(tween(millis, easing = LinearEasing)), label = "waves") else null
    return remember(color, clock) { Waves(color, clock) { strength.value } }
}

/** The timing of an output as a place on its orbit. It is 0 at the top. */
internal object Swing {
    /** So many degrees stand for the largest difference. */
    const val MOST = 120f
    private const val STEP = 5
    /** Nobody has to hit the middle exactly. */
    private const val CATCH = 8

    fun angle(trimMs: Int) = trimMs * MOST / Outputs.TRIMS.last

    fun trim(angle: Float): Int {
        val ms = angle / MOST * Outputs.TRIMS.last
        return if (abs(ms) <= CATCH) 0 else ((ms / STEP).roundToInt() * STEP).coerceIn(Outputs.TRIMS)
    }

    /** The shorter way from one direction to another, in degrees. */
    fun turn(from: Float, to: Float) = (to - from + 540).mod(360f) - 180
}

/** Where things are in the orrery. It is drawn in units, 360 of which are its width. */
internal class Stage(size: Size) {
    val unit = minOf(size.width / WIDTH, size.height / HEIGHT)
    val middle = Offset(size.width / 2, size.height / 2 + (MIDDLE - HEIGHT / 2) * unit)

    /** [angle] is measured from the top, like the hand of a clock. */
    fun at(radius: Float, angle: Float) = (angle * PI / 180).toFloat().let { middle + Offset(sin(it), -cos(it)) * (radius * unit) }
    fun angle(at: Offset) = (at - middle).let { (atan2(it.x, -it.y) * 180 / PI).toFloat() }

    companion object {
        const val WIDTH = 360f
        const val HEIGHT = 318f
        private const val MIDDLE = 157f
        const val SUN = 46f
        const val SCALE = 147f
        /** Light is gone at this distance. */
        const val REACH = 166f

        /** The orbits for so many outputs, all of them between the sun and the scale. */
        fun orbits(count: Int): List<Float> {
            val gap = if (count < 2) 0f else minOf(28f, 72f / (count - 1))
            return List(count) { (if (count > 3) 100 else 108) + gap * (it - (count - 1) / 2f) }
        }
    }
}

/** A moon under the finger. */
@Stable
private class Held(val key: String, val angle: Float) { val trimMs get() = Swing.trim(angle) }

/** Where an output stands on its orbit. The timing only counts while there is something to be in step with. */
private fun Output.angle(several: Boolean) = if (several && on) Swing.angle(trimMs) else 0f

/**
 * What music comes out of, as moons around the cover of the current song. A full moon is an output at full volume, a new moon one that
 * is off, and a tap turns one into the other. At the top an output plays when Android thinks it should. Moved along its orbit, it plays
 * earlier or later. Light runs out from the middle while music plays, and reaches all of them.
 *
 * The rows below the picture do the same, so screen readers do not hear of it.
 */
@Composable
internal fun Orrery(
    outputs: List<Output>, art: String?, playing: Boolean, entrance: Entrance, modifier: Modifier = Modifier, onSwitch: (Output) -> Unit, onTrim: (String, Int) -> Unit,
) = Directed(LayoutDirection.Ltr) {
    val several = outputs.count { it.on } > 1
    val moon = rememberMoon()
    val waves = rememberWaves(playing)
    val corona = rememberCorona(several)
    val held = remember { mutableStateOf<Held?>(null) }
    val covered = animateFloatAsState(if (held.value != null) 1f else 0f, Nour.settle(460), label = "covered")
    val scaled = animateFloatAsState(if (several) 1f else 0f, Nour.settle(460), label = "scaled")
    val roomy = LocalDensity.current.fontScale <= 1.3f
    Box(modifier.clearAndSetSemantics { }.holdsMoons(outputs, held, onSwitch, onTrim)) {
        Spacer(Modifier.fillMaxSize().drawBehind {
            val stage = Stage(size)
            with(waves) { run(stage.middle, Stage.SUN * stage.unit, Stage.REACH * stage.unit, 0.34f) }
            if (corona != null) with(corona) { shine(stage.middle, Stage.SUN * stage.unit, totality(covered.value)) }
        })
        Scale({ scaled.value * entrance.progress(4) }, roomy)
        val orbits = Stage.orbits(outputs.size)
        outputs.forEachIndexed { i, output -> key(output.key) { Orbit(output, orbits[i], several, playing, 1 + 2 * i, entrance, held, waves, moon, roomy && outputs.size <= 4) } }
        Box(Modifier.sun().zIndex(2f), Alignment.Center) {
            Sun(art, { covered.value }, Modifier.fillMaxSize().graphicsLayer { alpha = entrance.progress(0); scaleX = 0.7f + 0.3f * alpha; scaleY = scaleX })
            // What it says stays while the light comes back.
            var shown by remember { mutableIntStateOf(0) }
            held.value?.let { shown = it.trimMs }
            Column(Modifier.graphicsLayer { alpha = totality(covered.value) }, Arrangement.Center, Alignment.CenterHorizontally) {
                Text(signed(shown.toFloat(), 0) + " ms", style = Nour.type.mono.copy(fontSize = 15.sp))
                Text(stringResource(if (shown < 0) R.string.plays_earlier else if (shown > 0) R.string.plays_later else R.string.plays_in_time), style = Nour.type.small.copy(fontSize = 12.sp), color = Nour.colors.muted)
            }
        }
    }
}

/** How much of the corona is seen when so much of the sun is covered: nothing until the very end. */
internal fun totality(covered: Float) = ((covered - 0.82f) / 0.18f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** The current cover as a sun. A dark disc moves over it from the side when it is [covered]. */
@Composable
internal fun Sun(art: String?, covered: () -> Float, modifier: Modifier = Modifier, eclipsed: Boolean = true) {
    val dark = Nour.colors.disc
    Box(modifier.clip(CircleShape)) {
        Cover(art, Covers.Size.SMALL, Modifier.eclipsed(eclipsed))
        Spacer(Modifier.fillMaxSize().drawBehind {
            val part = covered()
            if (part > 0f) drawCircle(dark, size.minDimension / 2 * 1.015f, center + Offset(size.width * 1.02f * (1 - part), 0f))
        })
    }
}

/** Gives the sun its place in the middle. */
private fun Modifier.sun() = layout { measurable, constraints ->
    val stage = Stage(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()))
    val side = (2 * Stage.SUN * stage.unit).roundToInt()
    val placeable = measurable.measure(Constraints.fixed(side, side))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place((stage.middle.x - side / 2f).roundToInt(), (stage.middle.y - side / 2f).roundToInt()) }
}

/** Half a second to each side, with a mark every 50 milliseconds. */
@Composable
private fun Scale(there: () -> Float, words: Boolean) {
    val colors = Nour.colors
    val measurer = rememberTextMeasurer()
    val style = Nour.type.small.copy(fontSize = 12.sp, color = colors.muted)
    val ends = if (words) listOf(stringResource(R.string.plays_earlier), stringResource(R.string.plays_later)) else emptyList()
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val stage = Stage(size)
        val written = ends.map { measurer.measure(it, style, maxLines = 1, softWrap = false) }
        val hair = 1.dp.toPx()
        onDrawBehind {
            val part = there()
            if (part <= 0f) return@onDrawBehind
            for (i in -10..10) {
                // It opens from the top to both sides.
                val open = (part * 13 - abs(i)).coerceIn(0f, 1f)
                val angle = i * Swing.MOST / 10
                val length = if (i == 0) 8f else if (i % 5 == 0) 6f else 3f
                drawLine(colors.muted, stage.at(Stage.SCALE, angle), stage.at(Stage.SCALE + length, angle), if (i % 5 == 0) 1.5f * hair else hair, alpha = open * if (i == 0) 1f else if (i % 5 == 0) 0.7f else 0.4f)
            }
            drawLine(colors.line, stage.at(Stage.SUN + 6, 0f), stage.at(Stage.SUN + 6 + (Stage.SCALE - Stage.SUN - 8) * part, 0f), hair, alpha = 0.8f * part)
            written.forEachIndexed { i, text ->
                val end = stage.at(Stage.SCALE - 2, if (i == 0) -Swing.MOST else Swing.MOST)
                val x = (end.x - text.size.width / 2f).coerceIn(12.dp.toPx(), size.width - 12.dp.toPx() - text.size.width)
                drawText(text, topLeft = Offset(x, end.y + 12 * stage.unit), alpha = part)
            }
        }
    })
}

/** One output on its way around. Its name stands on the line, as heights do on a map. */
@Composable
private fun Orbit(
    output: Output, radius: Float, several: Boolean, playing: Boolean, place: Int, entrance: Entrance, held: State<Held?>, waves: Waves, moon: ImageBitmap?, named: Boolean,
) {
    val colors = Nour.colors
    val isHeld = held.value?.key == output.key
    val far by animateFloatAsState(radius, Nour.settle(520), label = "orbit")
    val on by animateFloatAsState(if (output.on) 1f else 0f, Nour.settle(420), label = "on")
    val light by animateFloatAsState(if (output.on) output.volume / 200f else 0f, Nour.settle(620), label = "light")
    val grip by animateFloatAsState(if (isHeld) 1f else 0f, Nour.settle(180), label = "grip")
    val target = output.angle(several)
    val angle = remember { Animatable(target) }
    LaunchedEffect(isHeld, target) {
        if (isHeld) snapshotFlow { held.value }.collect { if (it != null) angle.snapTo(it.angle) } else angle.animateTo(target, Nour.settle(420))
    }
    // What is connected while the page is open comes in by itself.
    val come = remember { Animatable(if (entrance.over && !Nour.calm) 0f else 1f) }
    LaunchedEffect(Unit) { come.animateTo(1f, Nour.settle(900)) }
    val seeks = several && output.on && !output.inStep && playing
    val turn = if (seeks && !Nour.calm) rememberInfiniteTransition(label = "seeks").animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "seeks") else null
    val measurer = rememberTextMeasurer()
    val style = Nour.type.small.copy(fontSize = 13.sp)
    val name = output.title
    // Where there are many of them, those that play lie on top.
    Spacer(Modifier.fillMaxSize().zIndex(if (output.on) 1f else 0f).drawWithCache {
        val stage = Stage(size)
        val unit = stage.unit
        val night = Night(colors.shadow)
        val written: TextLayoutResult? = if (!named) null else measurer.measure(
            name, style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (minOf(124f, 1.2f * radius) * unit).roundToInt()),
        )
        val hair = 1.dp.toPx()
        onDrawBehind {
            val there = come.value * entrance.progress(place)
            if (there <= 0f) return@onDrawBehind
            val r = far * unit
            val at = angle.value - 110 * (1 - there)
            val size = (8 + 4 * on + 1.5f * grip) * unit
            val spot = stage.at(far, at)
            // The line grows out of the moon to both sides and leaves room for the moon and for the name.
            val gap = degrees(asin(((size + 5 * unit) / r).coerceAtMost(1f)))
            val room = if (written == null) 0f else degrees(asin(((written.size.width / 2f + 7 * unit) / r).coerceAtMost(1f)))
            val line = lerp(colors.line, colors.accent, 0.3f * on)
            val box = Size(2 * r, 2 * r)
            val corner = stage.middle - Offset(r, r)
            val right = (180 - room - at - gap).coerceAtLeast(0f) * there
            val left = (180 - room + at - gap).coerceAtLeast(0f) * there
            drawArc(line, at + gap - 90, right, false, corner, box, there, Stroke(hair))
            drawArc(line, at - gap - 90 - left, left, false, corner, box, there, Stroke(hair))
            // How far it is away from where it would be.
            if (abs(at) > gap && there == 1f && on > 0f) drawArc(colors.accent, -90f, at - gap * if (at > 0) 1 else -1, false, corner, box, 0.9f * on, Stroke(1.5f * hair))
            if (written != null) drawText(written, lerp(colors.muted, colors.text, on), stage.middle + Offset(-written.size.width / 2f, r - written.size.height / 2f), alpha = there)

            val flash = on * waves.at((far - Stage.SUN) / (Stage.REACH - Stage.SUN))
            if (flash > 0f) drawCircle(colors.accent, size + (4 + 5 * flash) * unit, spot, 0.22f * flash)
            if (moon != null) withTransform({ scale(there, there, spot) }) { moonlight(moon, spot, size, night, light) } else drawCircle(colors.raised, size, spot, there)
            if (on < 1f) drawCircle(colors.muted, size, spot, 0.6f * (1 - on) * there, Stroke(hair))
            if (on > 0f) {
                val ring = size + 3 * unit
                if (turn == null && !seeks) drawCircle(colors.accent, ring, spot, on * there * (0.75f + 0.25f * maxOf(flash, grip)), Stroke(1.5f * hair))
                else drawArc(colors.accent, turn?.value ?: 0f, 240f, false, spot - Offset(ring, ring), Size(2 * ring, 2 * ring), on * there, Stroke(1.5f * hair))
            }
        }
    })
}

private fun degrees(radians: Float) = (radians * 180 / PI).toFloat()

/** A tap switches a moon on or off, and a finger can lead one along its orbit while there are others to be in step with. */
@Composable
private fun Modifier.holdsMoons(
    outputs: List<Output>, held: MutableState<Held?>, onSwitch: (Output) -> Unit, onTrim: (String, Int) -> Unit,
): Modifier {
    val all by rememberUpdatedState(outputs)
    val switch by rememberUpdatedState(onSwitch)
    val trim by rememberUpdatedState(onTrim)
    val haptics = LocalHapticFeedback.current
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val stage = Stage(size.toSize())
            val orbits = Stage.orbits(all.size)
            val several = all.count { it.on } > 1
            fun away(i: Int) = (stage.at(orbits[i], all[i].angle(several)) - down.position).getDistance()
            val output = all[all.indices.minByOrNull(::away)?.takeIf { away(it) < 28.dp.toPx() } ?: return@awaitEachGesture]
            if (!several || !output.on) { if (waitForUpOrCancellation() != null) switch(output); return@awaitEachGesture }

            // The page must not move with it, whichever way the orbit leads.
            down.consume()
            val begun = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            if (begun == null) { if (currentEvent.changes.any { it.id == down.id && it.changedToUpIgnoreConsumed() }) switch(output); return@awaitEachGesture }
            var angle = output.angle(true)
            var last = output.trimMs
            var sent = last
            var sentAt = 0L
            var finger = stage.angle(down.position)
            fun follow(change: PointerInputChange) {
                change.consume()
                val now = stage.angle(change.position)
                angle += Swing.turn(finger, now)
                finger = now
                val at = angle.coerceIn(-Swing.MOST, Swing.MOST)
                val ms = Swing.trim(at)
                held.value = Held(output.key, if (ms == 0) 0f else at)
                if (ms != last && ms == 0) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                else if (ms / 50 != last / 50) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                last = ms
                // The sound follows as well, but not more often than it can.
                if (ms != sent && change.uptimeMillis - sentAt > 120) { trim(output.key, ms); sent = ms; sentAt = change.uptimeMillis }
            }
            try {
                follow(begun)
                drag(begun.id, ::follow)
                if (last != sent) trim(output.key, last)
            } finally {
                held.value = null
            }
        }
    }
}
