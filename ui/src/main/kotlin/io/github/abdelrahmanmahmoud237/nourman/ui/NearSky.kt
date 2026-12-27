// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import io.github.abdelrahmanmahmoud237.nourman.near.NearState
import io.github.abdelrahmanmahmoud237.nourman.near.Phone
import io.github.abdelrahmanmahmoud237.nourman.near.RadioState
import io.github.abdelrahmanmahmoud237.nourman.near.Transfer
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.Night
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.moonlight
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberCorona
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberMoon
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay

/** How a phone looks in the sky. The one whose music is heard is the sun and has its cover. */
internal enum class Sight { MOON, SUN, DARK }

/** What the sky shows of two phones. */
internal data class Scene(
    /** Somebody is on the other side, or is being called there. */
    val pair: Boolean,
    /** The other side can hear this phone. */
    val linked: Boolean,
    val own: Sight = Sight.MOON, val other: Sight = Sight.MOON,
    /** How far one of them has moved in front of the other: 0 is beside each other, 1 a total eclipse. */
    val union: Float = 0f,
    /** Both play the same at the same time, so the corona can be seen. */
    val total: Boolean = false,
    /** Light runs out from this phone, because it looks for others. */
    val seeks: Boolean = false,
)

/** Two phones that play together are an eclipse: the closer they are in time, the more of the sun is covered. */
internal fun NearState.scene(hasMusic: Boolean): Scene {
    val together = together ?: return Scene(
        pair = calling != null || peer != null || lost != null, linked = peer != null, seeks = radio.searching || lost != null, union = if (inviting) 0.2f else 0f,
        // While it takes songs, it fills up like a moon.
        own = if (hasMusic && peer != null && receiving?.stage != Transfer.Stage.RUNNING) Sight.SUN else Sight.MOON,
    )
    return Scene(
        pair = true, linked = true, own = if (together.leads) Sight.SUN else Sight.DARK, other = if (together.leads) Sight.DARK else Sight.SUN, total = together.phase == Phase.IN_STEP,
        union = when (together.phase) {
            // A difference that can be heard is seen as well.
            Phase.IN_STEP -> 1 - ((abs(together.lateMs ?: 0.0).toFloat() - 6) / 400).coerceIn(0f, 0.06f)
            Phase.PAUSED -> 0.87f
            Phase.JOINING -> 0.76f
            Phase.MISSING -> 0.44f
            Phase.AWAY -> 0.3f
        },
    )
}

/** Where things are in the sky. It is drawn in units, 360 of which are its width. This phone is where reading begins. */
internal class Meeting(size: Size, private val side: Float) {
    val unit = minOf(size.width / WIDTH, size.height / HEIGHT)
    val middle = Offset(size.width / 2, size.height / 2)

    /** From this phone to the other one. On the way to an eclipse this turns a little, as the moon's path does. */
    fun way(union: Float) = Offset(lerp(1f, 0.94f, union), -0.34f * union).let { it / it.getDistance() }.let { Offset(it.x * side, it.y) }

    fun own(pair: Float, union: Float) = middle - way(union) * (APART * (1 - union) * pair * unit)
    fun ownRadius(pair: Float, union: Float) = lerp(ALONE, BESIDE + (MOST - BESIDE) * union, pair) * unit

    /** The other phone comes from its place among those that were found, or from outside. */
    fun other(pair: Float, union: Float, slot: Offset?) = lerp(slot ?: (middle + Offset(side * 250 * unit, 0f)), middle + way(union) * (APART * (1 - union) * unit), pair)
    fun otherRadius(pair: Float, union: Float) = lerp(12f, BESIDE + (MOST - BESIDE) * union, pair) * unit

    /** Not where the names of two phones stand while they are beside each other. A star at the end of a name looks like an accent. */
    fun isFree(star: Offset) = listOf(own(1f, 0f), other(1f, 0f, null)).none {
        abs(star.x - it.x) < (NAME / 2 + 4) * unit && star.y - it.y in (BESIDE + 4) * unit..(BESIDE + 36) * unit
    }

    /** Where the found phone number [slot] stands. The stronger its signal, the nearer it is. */
    fun slot(slot: Int, near: Float) = middle + SLOTS[slot] * (lerp(1.1f, 0.94f, near) * unit)

    companion object {
        const val WIDTH = 360f
        const val HEIGHT = 300f
        private const val ALONE = 44f
        private const val BESIDE = 46f
        /** How wide the name below a phone may get. */
        const val NAME = 156f
        /** The largest radius anything gets. */
        const val MOST = 58f
        private const val APART = 84f
        /** Places around this phone where the names below the moons do not touch each other. */
        val SLOTS = listOf(Offset(96f, -62f), Offset(-104f, -46f), Offset(92f, 62f), Offset(-86f, 74f), Offset(-10f, -112f), Offset(4f, 92f))

        /** How near a phone seems to be, from 0 to 1. A signal says little about meters, but in one room the order is about right. */
        fun near(signal: Int?) = if (signal == null) 0f else ((signal + 92) / 46f).coerceIn(0.12f, 1f)
    }
}

/**
 * This phone and the one it is linked with, as two bodies in the sky. Alone it is a full moon. While it looks for others, light runs out
 * from it, and whatever answers appears around it. A connected phone stands beside it, and when both play the same song, one moves in
 * front of the other until the corona comes out: a total eclipse is two phones in step.
 *
 * Everything can also be read and done below the picture, so screen readers do not hear of it.
 */
@Composable
internal fun NearSky(state: NearState, music: PlayerState, entrance: Entrance, modifier: Modifier = Modifier, onCall: (Phone) -> Unit) {
    val colors = Nour.colors
    val scene = state.scene(music.current != null)
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val calm = Nour.calm
    val moon = rememberMoon()
    val art = music.current?.art
    val pair = animateFloatAsState(if (scene.pair) 1f else 0f, Nour.settle(820), label = "pair")
    val union = animateFloatAsState(scene.union, Nour.settle(1200), label = "union")
    // The corona waits until the last of the sun is gone.
    val total = animateFloatAsState(if (scene.total) 1f else 0f, Nour.settle(if (scene.total) 620 else 260, if (scene.total) 780 else 0), label = "total")
    val waves = rememberWaves(scene.seeks, lerp(colors.fog, colors.text, 0.3f), 4200)
    val corona = rememberCorona(state.peer != null)
    val flash = rememberDiamond(scene.total)
    val slots = rememberSlots(state)
    val stars = lerp(colors.text, colors.fog, 0.4f)

    val receiving = state.receiving?.takeIf { it.stage == Transfer.Stage.RUNNING }
    val sending = state.sending?.takeIf { it.stage == Transfer.Stage.RUNNING }
    // Each of the two is lit from the side where the other one is. New and full moon look the same from both sides.
    val ownPhase = animateFloatAsState(
        when { scene.own == Sight.DARK -> 0f; receiving != null -> 0.5f * receiving.fraction; scene.pair && scene.linked -> 0.27f; else -> 0.5f }, Nour.settle(620), label = "own phase",
    )
    val otherPhase = animateFloatAsState(
        when { scene.other == Sight.DARK || state.lost != null -> 0f; sending != null -> 0.5f * sending.fraction; state.sending?.stage == Transfer.Stage.DONE -> 0.5f; else -> 0.27f }, Nour.settle(620), label = "other phase",
    )
    // The other phone keeps the place where it was found until it is back there.
    val called = state.calling?.address
    var from by remember { mutableStateOf<String?>(null) }
    if (called != null && from != called) from = called
    fun slotOf(sky: Meeting) = from?.let { address -> slots[address]?.let { slot -> sky.slot(slot, Meeting.near(state.radio.phones.find { it.address == address }?.signal)) } }

    val names = LocalDensity.current.fontScale <= 1.5f
    Box(modifier.clearAndSetSemantics { }.taps(state, slots, side, onCall)) {
        Spacer(Modifier.fillMaxSize().drawWithCache {
            val sky = Meeting(size, side)
            val shine = if (calm) null else Moonshine(Moonshine.stars(64, size.width, size.height, sky::isFree), sky.middle, 44 * sky.unit, stars)
            onDrawBehind {
                val there = entrance.progress(0)
                if (shine != null) with(shine) { stars(there * (0.35f + 0.65f * total.value)); glow(there * (1 - pair.value)) }
                with(waves) { run(sky.own(pair.value, union.value), 44 * sky.unit, 190 * sky.unit, 0.4f) }
            }
        })
        state.radio.phones.forEach { phone -> slots[phone.address]?.let { slot -> key(phone.address) { Found(phone, slot, side, phone.address == from, names, { 1 - pair.value }, waves, moon) } } }
        Between(state, scene, pair, union, side, { slotOf(it) })

        val ownInFront = scene.own == Sight.DARK
        val own = @Composable {
            Body(
                scene.own, art, eclipsed = state.together == null, ownPhase, { if (ownInFront) total.value else 0f }, side < 0, moon,
                Modifier.body(side) { sky -> sky.own(pair.value, union.value) to sky.ownRadius(pair.value, union.value) * (if (ownInFront) 1.02f else 1f) * (0.8f + 0.2f * entrance.progress(0)) }
                    .graphicsLayer { alpha = entrance.progress(0) },
            )
        }
        val other = @Composable {
            if (scene.pair || pair.value > 0f) Body(
                scene.other, art, eclipsed = false, otherPhase, { if (ownInFront) 0f else total.value }, side > 0, moon,
                Modifier.body(side) { sky -> sky.other(pair.value, union.value, slotOf(sky)) to sky.otherRadius(pair.value, union.value) * if (ownInFront) 1f else 1.02f }
                    .graphicsLayer { alpha = if (from != null) 1f else (2 * pair.value).coerceAtMost(1f) },
            )
        }
        // The light of the corona comes from behind both of them.
        val sway = if (scene.total && !calm) rememberInfiniteTransition(label = "sway").animateFloat(-3f, 3f, infiniteRepeatable(tween(9000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sway") else null
        if (corona != null) Spacer(Modifier.fillMaxSize().drawBehind {
            val sky = Meeting(size, side)
            if (total.value > 0f) with(corona) { shine(sky.sun(ownInFront, pair.value, union.value), Meeting.MOST * sky.unit, total.value, sway?.value ?: 0f) }
        })
        if (ownInFront) { other(); own() } else { own(); other() }
        Spacer(Modifier.fillMaxSize().drawBehind {
            val sky = Meeting(size, side)
            val sun = sky.sun(ownInFront, pair.value, union.value)
            val hot = lerp(colors.accent, Color.White, 0.85f)
            if (total.value > 0f) drawCircle(hot, Meeting.MOST * 1.02f * sky.unit, sun, total.value, Stroke(1.2.dp.toPx()))
            // The last bit of the sun shines beside the edge that is covered last.
            if (flash.value > 0f) diamond(sun - sky.way(1f) * ((if (ownInFront) -1 else 1) * Meeting.MOST * sky.unit), sky.unit, hot, flash.value)
        })
        if (names) Names(stringResource(R.string.this_phone), state.peer ?: state.calling?.name ?: state.lost, pair, union, side) { slotOf(it) }
        Box(Modifier.fillMaxSize(), Alignment.Center) { Said(state, scene, total) }
    }
}

private fun Meeting.sun(ownInFront: Boolean, pair: Float, union: Float) = if (ownInFront) other(pair, union, null) else own(pair, union)

/** What stands in the middle: how close both are, or how much has arrived. */
@Composable
private fun Said(state: NearState, scene: Scene, total: State<Float>) {
    val late = state.together?.lateMs
    // It stays readable while the light comes back.
    var shown by remember { mutableIntStateOf(0) }
    if (scene.total && late != null) shown = abs(late).roundToInt()
    if (total.value > 0f && (late != null || !scene.total)) Column(Modifier.graphicsLayer { alpha = total.value }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("\u200E$shown ms", style = Nour.type.display.copy(fontSize = 28.sp, lineHeight = 32.sp))
        Text(stringResource(R.string.near_apart), style = Nour.type.small, color = Nour.colors.muted)
    }
    val transfer = state.running
    if (transfer != null && state.together == null) Text("\u200E${(transfer.fraction * 100).toInt()} %", style = Nour.type.mono)
}

/** The transfer that is under way, if there is one. */
internal val NearState.running: Transfer? get() = sending?.takeIf { it.stage == Transfer.Stage.RUNNING } ?: receiving?.takeIf { it.stage == Transfer.Stage.RUNNING }

/** Gives a body its place. It only moves layers, so nothing is measured again on the way. */
private fun Modifier.body(side: Float, at: (Meeting) -> Pair<Offset, Float>) = layout { measurable, constraints ->
    val sky = Meeting(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), side)
    val width = (2 * Meeting.MOST * sky.unit).roundToInt()
    val placeable = measurable.measure(Constraints.fixed(width, width))
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.placeWithLayer(0, 0) {
            val (middle, radius) = at(sky)
            translationX = middle.x - width / 2f
            translationY = middle.y - width / 2f
            scaleX = 2 * radius / width
            scaleY = scaleX
        }
    }
}

/** One of the two phones. [black] is how much of its face is lost in front of the corona. With [mirrored] it is lit from the left. */
@Composable
private fun Body(face: Sight, art: String?, eclipsed: Boolean, phase: State<Float>, black: () -> Float, mirrored: Boolean, moon: ImageBitmap?, modifier: Modifier) {
    val colors = Nour.colors
    val sun by animateFloatAsState(if (face == Sight.SUN) 1f else 0f, Nour.settle(560), label = "sun")
    Box(modifier) {
        Spacer(Modifier.fillMaxSize().drawWithCache {
            val night = Night(colors.shadow)
            onDrawBehind {
                val radius = size.minDimension / 2
                if (sun == 1f) return@onDrawBehind
                if (moon == null) drawCircle(colors.raised, radius) else moonlight(moon, center, radius, night, if (mirrored) 1 - phase.value else phase.value)
                // A new moon would be lost in the night without its outline.
                val dark = (1 - phase.value * 5).coerceIn(0f, 1f)
                if (dark > 0f) drawCircle(colors.muted, radius - 0.5.dp.toPx(), alpha = 0.55f * dark, style = Stroke(1.dp.toPx()))
            }
        })
        if (sun > 0f) Sun(art, { 0f }, Modifier.fillMaxSize().graphicsLayer { alpha = sun }, eclipsed)
        Spacer(Modifier.fillMaxSize().drawBehind { black().let { if (it > 0f) drawCircle(colors.disc, size.minDimension / 2 * 1.005f, alpha = it) } })
    }
}

/** The moment when the last of the sun goes out: 1 is the brightest. It only happens when somebody can see how it came to it. */
@Composable
private fun rememberDiamond(total: Boolean): State<Float> {
    val flash = remember { Animatable(0f) }
    val before = remember { booleanArrayOf(total) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(total) {
        val begins = total && !before[0]
        before[0] = total
        if (!begins || Nour.calm) return@LaunchedEffect flash.snapTo(0f)
        delay(700)
        flash.animateTo(1f, tween(180))
        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        flash.animateTo(0f, tween(1100, easing = FastOutSlowInEasing))
    }
    return flash.asState()
}

private fun DrawScope.diamond(at: Offset, unit: Float, color: Color, light: Float) {
    fun glow(radius: Float, alpha: Float, core: Float) =
        drawCircle(Brush.radialGradient(0f to color, core to color.copy(alpha = 0.4f), 0.75f to color.copy(alpha = 0.1f), 1f to color.copy(alpha = 0f), center = at, radius = radius), radius, at, alpha)
    glow(92 * unit, 0.8f * light, 0.42f)
    glow(24 * unit, light, 0.6f)
}

/** Every phone keeps its place as long as the page is open, so that nothing jumps when another one is found. */
@Composable
private fun rememberSlots(state: NearState): Map<String, Int> {
    val slots = remember { mutableStateMapOf<String, Int>() }
    val phones = state.radio.phones
    LaunchedEffect(phones) {
        if (phones.isEmpty()) slots.clear()
        // One that was only known makes room for one that is really there.
        for (phone in phones.sortedByDescending { it.signal ?: -200 }) if (phone.address !in slots) {
            val free = Meeting.SLOTS.indices.firstOrNull { it !in slots.values }
                ?: slots.entries.firstOrNull { (address, _) -> phone.signal != null && phones.find { it.address == address }?.signal == null }?.let { slots.remove(it.key) } ?: break
            slots[phone.address] = free
        }
    }
    return slots
}

/** A phone that was found: the stronger its signal, the fuller, larger and nearer. One that is only known from before is a new moon. */
@Composable
private fun Found(phone: Phone, slot: Int, side: Float, leaves: Boolean, named: Boolean, there: () -> Float, waves: Waves, moon: ImageBitmap?) {
    val colors = Nour.colors
    val near by animateFloatAsState(Meeting.near(phone.signal), Nour.settle(500), label = "near")
    val come = remember { Animatable(if (Nour.calm) 1f else 0f) }
    LaunchedEffect(Unit) { come.animateTo(1f, Nour.settle(700)) }
    val measurer = rememberTextMeasurer()
    val style = Nour.type.small.copy(fontSize = 13.sp)
    val name = phone.name ?: phone.address
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val sky = Meeting(size, side)
        val night = Night(colors.shadow)
        val written = if (named) measurer.measure(name, style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (112 * sky.unit).roundToInt())) else null
        onDrawBehind {
            val shown = come.value * there()
            if (shown <= 0f) return@onDrawBehind
            val middle = sky.slot(slot, near)
            val radius = (10 + 5 * near) * sky.unit * (0.6f + 0.4f * come.value)
            val echo = if (phone.signal == null) 0f else waves.at(((middle - sky.middle).getDistance() / sky.unit - 44) / (190 - 44))
            if (echo > 0f) drawCircle(colors.fog, radius + (3 + 6 * echo) * sky.unit, middle, 0.25f * echo * shown)
            // The one that is being called has set off already.
            if (!leaves) {
                if (moon == null) drawCircle(colors.raised, radius, middle, shown) else if (shown > 0.02f) moonlight(moon, middle, radius * shown, night, 0.5f * near)
                if (near < 0.3f) drawCircle(colors.muted, radius * shown, middle, 0.8f * shown, Stroke(1.dp.toPx()))
            }
            if (written != null) {
                val x = (middle.x - written.size.width / 2f).coerceIn(8 * sky.unit, size.width - 8 * sky.unit - written.size.width)
                drawText(written, if (phone.signal != null) colors.text else colors.muted, Offset(x, middle.y + radius + 5 * sky.unit), alpha = shown)
            }
        }
    })
}

/** What goes on between the two phones: a call that is not answered yet, a connection, or songs on their way. */
@Composable
private fun Between(state: NearState, scene: Scene, pair: State<Float>, union: State<Float>, side: Float, slot: (Meeting) -> Offset?) {
    val colors = Nour.colors
    val linked by animateFloatAsState(if (scene.linked) 1f else 0f, Nour.settle(600), label = "linked")
    val calls = scene.pair && !scene.linked
    val run = if (calls && !Nour.calm) rememberInfiniteTransition(label = "call").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "call") else null
    val transfer = state.running?.takeIf { state.together == null }
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val sky = Meeting(size, side)
        val dashes = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx()))
        val hair = 1.dp.toPx()
        val path = Path()
        onDrawBehind {
            val apart = pair.value * (1 - 4 * union.value).coerceAtLeast(0f)
            if (apart <= 0f) return@onDrawBehind
            val own = sky.own(pair.value, union.value)
            val other = sky.other(pair.value, union.value, slot(sky))
            val way = (other - own).let { it / it.getDistance().coerceAtLeast(1f) }
            val from = own + way * (sky.ownRadius(pair.value, union.value) + 6 * sky.unit)
            val to = other - way * (sky.otherRadius(pair.value, union.value) + 6 * sky.unit)
            if (linked < 1f) {
                drawLine(colors.muted, from, to, hair, pathEffect = dashes, alpha = apart * (1 - linked))
                if (run != null) lerp(from, to, run.value).let { drawCircle(colors.accent, 7 * sky.unit, it, 0.22f * apart * (1 - linked)); drawCircle(colors.accent, 2.6f * sky.unit, it, apart * (1 - linked)) }
            }
            if (linked > 0f) {
                path.rewind()
                val arc = Flight(sky, own, other)
                path.moveTo(arc.from.x, arc.from.y)
                path.quadraticTo(arc.over.x, arc.over.y, arc.to.x, arc.to.y)
                drawPath(path, lerp(colors.line, colors.accent, if (transfer != null) 0.4f else 0f), apart * linked, Stroke(hair))
            }
        }
    })
    if (transfer != null) Cargo(transfer, side) { sky -> Flight(sky, sky.own(1f, union.value), sky.other(1f, union.value, null)) }
}

/** The way songs take from one phone to the other: up from its edge and down again. */
private class Flight(sky: Meeting, own: Offset, other: Offset) {
    private val across = (other.x - own.x) / 2
    private val rim = 46 * sky.unit * SLANT
    val from = own + Offset(if (across > 0) rim else -rim, -rim)
    val to = other + Offset(if (across > 0) -rim else rim, -rim)
    val over = Offset((own.x + other.x) / 2, own.y - 88 * sky.unit)
    fun at(part: Float) = lerp(lerp(from, over, part), lerp(over, to, part), part)

    private companion object { val SLANT = 1 / sqrt(2f) }
}

/** Covers on their way, or small moons where this phone does not know yet what comes. */
@Composable
private fun Cargo(transfer: Transfer, side: Float, flight: (Meeting) -> Flight) {
    val colors = Nour.colors
    val clock = if (Nour.calm) null else rememberInfiniteTransition(label = "cargo").animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = LinearEasing)), label = "cargo")
    for (i in 0 until 3) {
        fun part() = (((clock?.value ?: 0f) + (i + 0.5f) / 3) % 1).let { if (transfer.outgoing) it else 1 - it }
        Box(
            Modifier.body(side) { sky -> part().let { part -> flight(sky).at(part) to 13 * sky.unit * sqrt(sin(part * Math.PI.toFloat()).coerceAtLeast(0f)) } }
                .clip(CircleShape).border(3.dp, if (i == 1) colors.accent else colors.line, CircleShape),
        ) { if (transfer.art != null) Cover(transfer.art, Covers.Size.TINY) else MoonDisc(null, Covers.Size.TINY, Modifier.fillMaxSize(), 0.5f) }
    }
}

/** Below each phone, as long as they are beside each other. */
@Composable
private fun Names(own: String, other: String?, pair: State<Float>, union: State<Float>, side: Float, slot: (Meeting) -> Offset?) {
    val colors = Nour.colors
    val measurer = rememberTextMeasurer()
    val style = Nour.type.small
    // The other name stays while its phone goes away.
    var last by remember { mutableStateOf(other) }
    if (other != null) last = other
    val name = last
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val sky = Meeting(size, side)
        fun write(text: String) = measurer.measure(text, style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (Meeting.NAME * sky.unit).roundToInt()))
        val texts = listOf(write(own), name?.let(::write))
        onDrawBehind {
            val alpha = pair.value * (1 - 2.6f * union.value).coerceIn(0f, 1f)
            if (alpha <= 0f) return@onDrawBehind
            texts.forEachIndexed { i, text ->
                if (text == null) return@forEachIndexed
                val middle = if (i == 0) sky.own(pair.value, union.value) else sky.other(pair.value, union.value, slot(sky))
                val radius = if (i == 0) sky.ownRadius(pair.value, union.value) else sky.otherRadius(pair.value, union.value)
                drawText(text, if (i == 0) colors.muted else colors.text, Offset(middle.x - text.size.width / 2f, middle.y + radius + 10 * sky.unit), alpha = alpha)
            }
        }
    })
}

/** A tap on a moon calls that phone. */
@Composable
private fun Modifier.taps(state: NearState, slots: Map<String, Int>, side: Float, onCall: (Phone) -> Unit): Modifier {
    val now by rememberUpdatedState(state)
    val call by rememberUpdatedState(onCall)
    if (state.peer != null || state.calling != null || state.radio.power != RadioState.Power.ON) return this
    return pointerInput(side) {
        detectTapGestures { at ->
            val sky = Meeting(size.toSize(), side)
            fun away(phone: Phone) = slots[phone.address]?.let { (sky.slot(it, Meeting.near(phone.signal)) - at).getDistance() } ?: Float.MAX_VALUE
            now.radio.phones.minByOrNull(::away)?.takeIf { away(it) < 34.dp.toPx() }?.let(call)
        }
    }
}
