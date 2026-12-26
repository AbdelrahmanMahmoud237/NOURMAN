// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.animation.ValueAnimator
import android.app.Activity
import android.os.Build
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import kotlin.math.acos

/** Null where no app was started, as in tests of single pages. */
val LocalMoonrise = staticCompositionLocalOf<Moonrise?> { null }

/**
 * From Android 12 on, the moon of the icon stands in the middle of the screen while the app starts. It is the one of the first page,
 * too: it stays until that page is there, and then rises to its place while the shadow leaves it. If another page is the first one, it
 * fades. The page never waits for it.
 */
@Stable
class Moonrise {
    private enum class Phase {
        /** Nobody has taken it from Android. */
        NONE,
        /** Android shows the picture of the start, and nothing of the page can be seen. */
        AWAITED,
        /** The icon stands over the page. */
        HELD,
        RISING, OVER,
    }

    private var phase by mutableStateOf(Phase.NONE)
    /** Where the moon of the icon stands in the window. */
    private var start = Rect.Zero
    private var place by mutableStateOf(Rect.Zero)
    private val clock = Animatable(0f)
    private var letGo: (() -> Unit)? = null
    private var isExpected = false

    /** The icon stands over the page, or its moon is on the way. */
    internal val isUp get() = phase == Phase.HELD || phase == Phase.RISING

    /** What comes to lie on the moon has to wait until the moon has passed. */
    internal val isInTheWay by derivedStateOf { phase == Phase.AWAITED || isUp && way < 0.45f }

    /** The moon of the page was full and in eclipse before, so its light need not come over it. */
    internal var cameFull by mutableStateOf(false)
        private set

    /**
     * Takes the picture of the start over when Android wants to remove it. A page that comes [back], because the phone was turned for
     * example, does so as well, but nothing rises: after the first one has asked for the picture, Android may leave it to the second.
     */
    fun take(activity: Activity, back: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        phase = if (back) Phase.OVER else Phase.AWAITED
        activity.splashScreen.setOnExitAnimationListener { hold(it, it.iconView, it::remove) }
    }

    /** The page can be seen from now on, with the [icon] over it. */
    internal fun hold(screen: View, icon: View?, remove: () -> Unit) {
        letGo = {
            letGo = null
            screen.animate().alpha(0f).setDuration(FADE).withEndAction(remove).start()
        }
        if (phase == Phase.OVER || icon == null || icon.width == 0) return leave()
        ValueAnimator.ofInt(255, 0).setDuration(FADE).apply { addUpdateListener { screen.background?.alpha = it.animatedValue as Int } }.start()
        val corner = IntArray(2).also(icon::getLocationInWindow)
        phase = Phase.HELD
        start = Rect(Offset(corner[0] + icon.width / 2f, corner[1] + icon.height / 2f), icon.width * Drawn.PART / 2)
        // Whatever happens, it must not stay on the screen.
        screen.postDelayed(::leave, PATIENCE)
    }

    /** The first page says whether it will have a moon. */
    internal fun expect(moon: Boolean) {
        if (isExpected && !moon) leave()
        isExpected = moon
    }

    internal fun leaveUnlessExpected() { if (!isExpected) leave() }
    /** Not every start has a picture. */
    internal fun leaveUnlessHeld() { if (phase == Phase.AWAITED) leave() }

    /** There is no place for the moon of the icon. */
    internal fun leave() {
        if (phase == Phase.RISING) return
        phase = Phase.OVER
        letGo?.invoke()
    }

    /** Brings the moon to its place. The page draws it, exactly over the one of the icon at first. */
    internal suspend fun rise() {
        if (phase != Phase.HELD) return
        phase = Phase.RISING
        cameFull = true
        try {
            firstFrame()
            letGo?.invoke()
            clock.animateTo(1f, tween(RISE, easing = LinearEasing))
        } finally {
            letGo?.invoke()
            phase = Phase.OVER
        }
    }

    private val way get() = Way.transform(clock.value)
    private val scale get() = lerp(start.width / place.width, 1f, way)
    /** What is still missing to its place. It goes up first and then to the side, as a moon does. */
    private val missing get() = way.let { Offset((start.center.x - place.center.x) * (1 - it * it), (start.center.y - place.center.y) * (1 - it) * (1 - it * 0.4f)) }

    /** As long as the one of the icon stands still, there is no other. */
    private val waits get() = phase == Phase.HELD || phase == Phase.RISING && place.isEmpty

    /** For the moon of the page. It has to be the last one of the modifiers that decide about its size: the edge of the layout is the edge of the moon. */
    internal fun Modifier.rises(): Modifier = if (!isUp) this else onGloballyPositioned { place = Rect(it.positionInWindow(), it.size.toSize()) }.graphicsLayer {
        alpha = if (waits) 0f else 1f
        if (waits) return@graphicsLayer
        scaleX = scale
        scaleY = scaleX
        translationX = missing.x
        translationY = missing.y
    }

    /** Draws what belongs to the moon with the final [middle] where the moon is now. [block] is told how much of it can be seen. */
    internal fun DrawScope.along(middle: Offset, block: DrawScope.(Float) -> Unit) {
        if (!isUp) return block(1f)
        if (waits) return
        val missing = missing
        val scale = scale
        withTransform({ translate(missing.x, missing.y); scale(scale, scale, middle) }) { block((clock.value / 0.3f).coerceAtMost(1f)) }
    }

    /** Lays the look of the icon over the real moon, less and less of it. */
    internal fun DrawScope.eclipse(middle: Offset, radius: Float, rim: Color) {
        if (!isUp) return
        val clock = clock.value
        val white = 1 - clock / 0.4f
        if (white > 0) drawCircle(Color.White, radius, middle, white)
        val away = lerp(Drawn.AWAY, 2.2f, Leaving.transform((clock / 0.9f).coerceAtMost(1f)))
        // Everything is measured from the middle of the shadow. It and its rim end at the edge of the moon: a clip would do that, too,
        // but is slow to draw.
        translate(middle.x - away * radius, middle.y) {
            val moon = Offset(away * radius, 0f)
            val disc = Rect(moon, radius)
            val size = Drawn.SHADOW * radius
            val dark = onMoon(away, Drawn.SHADOW)
            shade.rewind()
            shade.arcTo(Rect(Offset.Zero, size), -onShadow(away, Drawn.SHADOW), 2 * onShadow(away, Drawn.SHADOW), true)
            shade.arcTo(disc, 180 - dark, 2 * dark, false)
            shade.close()
            drawPath(shade, Drawn.Dark, 1 - 0.055f * clock)
            drawPath(shade, glow?.takeIf { it.first == size && it.second == rim }?.third ?: Brush.radialGradient(
                0.536f to rim.copy(alpha = 0f), 0.8f to rim.copy(alpha = 0.17f), 1f to rim.copy(alpha = 0.55f), center = Offset.Zero, radius = size,
            ).also { glow = Triple(size, rim, it) })
            val (inner, outer) = Drawn.SHADOW - Drawn.RIM / 2 to Drawn.SHADOW + Drawn.RIM / 2
            val (near, far) = onMoon(away, inner) to onMoon(away, outer)
            shade.rewind()
            shade.arcTo(Rect(Offset.Zero, outer * radius), -onShadow(away, outer), 2 * onShadow(away, outer), true)
            shade.arcTo(disc, 180 - far, far - near, false)
            shade.arcTo(Rect(Offset.Zero, inner * radius), onShadow(away, inner), -2 * onShadow(away, inner), false)
            shade.arcTo(disc, 180 + near, far - near, false)
            shade.close()
            drawPath(shade, rim)
            // The edge of the moon in the dark.
            val edge = radius * (1 - Drawn.EDGE / 2)
            if (white > 0) drawArc(Drawn.Edge, 180 - dark, 2 * dark, false, moon - Offset(edge, edge), Size(2 * edge, 2 * edge), white, Stroke(Drawn.EDGE * radius))
        }
    }

    private var glow: Triple<Float, Color, Brush>? = null
    private val shade = Path()
    /** Where a circle of this [size] around the shadow, which is [away], meets the edge of the moon: seen from the shadow, in degrees from the middle line. */
    private fun onShadow(away: Float, size: Float) = degrees((away * away + size * size - 1) / (2 * away * size))
    /** The same point seen from the moon. */
    private fun onMoon(away: Float, size: Float) = degrees((away * away + 1 - size * size) / (2 * away))
    private fun degrees(cosine: Float) = Math.toDegrees(acos(cosine.coerceIn(-1f, 1f)).toDouble()).toFloat()

    /** The moon of the launcher icon, measured by its radius: see ic_launcher_foreground.xml. */
    private object Drawn {
        /** How much of the icon the moon takes: Android shows the inner two thirds. */
        const val PART = 54f / 72
        const val AWAY = 18f / 27
        const val SHADOW = 28f / 27
        const val RIM = 2.6f / 27
        const val EDGE = 1f / 27
        val Dark = Color(0xFF141518)
        val Edge = Color(0xFF5A5E63)
    }

    private companion object {
        const val RISE = 1050
        const val FADE = 140L
        const val PATIENCE = 2500L
        val Way = CubicBezierEasing(0.5f, 0f, 0.12f, 1f)
        val Leaving = CubicBezierEasing(0.4f, 0f, 0.4f, 1f)
    }
}
