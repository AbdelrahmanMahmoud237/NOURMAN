// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** The colors of a [Look]. By default those of Eclipse: moonlit grays, with one coral accent for whatever is playing or changing. */
@Immutable
class Palette(look: Look = Look()) {
    val surface = Color(look.surface)
    val raised = Color(look.raised)
    val line = Color(look.line)
    val text = Color(look.text)
    val muted = Color(look.muted)
    val accent = Color(look.accent)
    val fog = Color(look.fogColor)
    val brandGray = Color(0xFF8A8D91)
    /** The shadow of the eclipse, a little darker than the surface. */
    val shadow = Color(mix(look.surface, 0xFF000000.toInt(), 0.35f))
    /** The inside of round charts. Text stands on it, so it is as dark or as light as the page. */
    val disc = if (Contrast.luminance(look.surface) > Contrast.luminance(look.text)) raised else shadow
}

@OptIn(ExperimentalTextApi::class)
private fun grotesk(weight: Int) = Font(
    R.font.hanken_grotesk, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Names and numbers. Scripts these fonts lack, such as Arabic, come from the system font. */
private val Grotesk = FontFamily(grotesk(300), grotesk(400), grotesk(500), grotesk(600))
private val DmMono = FontFamily(Font(R.font.dm_mono))

/** The app's own fonts for text the user designs. */
object Fonts {
    val mono: FontFamily get() = DmMono
    /** Any weight from 100 to 900. */
    fun grotesk(weight: Int) = FontFamily(io.github.abdelrahmanmahmoud237.nourman.theme.grotesk(weight))
}

/** Text sizes. Colors are left out on purpose: a style without one takes [Palette.text] in [Text]. */
@Immutable
data class Typography(
    val display: TextStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight(300), fontSize = 42.sp, lineHeight = 44.sp, letterSpacing = (-0.02).em),
    val brand: TextStyle = TextStyle(fontFamily = Grotesk, fontWeight = FontWeight(600), fontSize = 17.sp),
    val large: TextStyle = TextStyle(fontFamily = Grotesk, fontSize = 17.sp, lineHeight = 24.sp),
    val body: TextStyle = TextStyle(fontFamily = Grotesk, fontSize = 16.sp, lineHeight = 22.sp),
    val small: TextStyle = TextStyle(fontFamily = Grotesk, fontSize = 14.sp, lineHeight = 19.sp),
    // Values with units, such as "1 kHz" or "+3", keep their order in right-to-left layouts, unless the unit is written that way.
    val mono: TextStyle = TextStyle(fontFamily = DmMono, fontSize = 14.sp, lineHeight = 19.sp, textDirection = TextDirection.ContentOrLtr),
) {
    /**
     * A text runs in the direction it is written in, whatever the language of the app is, but it begins on the side where the
     * app's own texts begin. So names in other scripts keep their brackets and full stops in the right places.
     */
    internal fun on(direction: LayoutDirection): Typography {
        val align = if (direction == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right
        fun TextStyle.set() = copy(textAlign = align, textDirection = if (textDirection == TextDirection.Unspecified) TextDirection.Content else textDirection)
        // Old Android versions also count the space between the letters that "…" stands for, and push the end of the text out of sight.
        val title = if (direction == LayoutDirection.Ltr) display else display.copy(letterSpacing = TextUnit.Unspecified)
        return Typography(title.set(), brand.set(), large.set(), body.set(), small.set(), mono.set())
    }

    /** The same sizes in another font, given in three weights: 300, 400 and 600. Numbers stay as they are. */
    fun with(light: FontFamily, normal: FontFamily, strong: FontFamily) = copy(
        display.copy(fontFamily = light), brand.copy(fontFamily = strong), large.copy(fontFamily = normal), body.copy(fontFamily = normal), small.copy(fontFamily = normal),
    )
}

private val LocalLook = staticCompositionLocalOf { Look() }
private val LocalPicture = staticCompositionLocalOf<ImageBitmap?> { null }
internal val LocalPalette = staticCompositionLocalOf { Palette() }
private val Shapes = Look.CORNERS.map { RoundedCornerShape(it.dp) }
private val LocalTypography = staticCompositionLocalOf { Typography() }

object Nour {
    val look: Look @Composable @ReadOnlyComposable get() = LocalLook.current
    /** The background picture of [look], once it is loaded. */
    val picture: ImageBitmap? @Composable @ReadOnlyComposable get() = LocalPicture.current
    /** The corners of everything that has an outline: square, or just broken. */
    val shape: RoundedCornerShape @Composable @ReadOnlyComposable get() = Shapes[LocalLook.current.corner]
    /** The least height of a row in a list. */
    val row: Dp @Composable @ReadOnlyComposable get() = when (LocalLook.current.density) { Density.COMPACT -> 50.dp; Density.NORMAL -> 60.dp; Density.ROOMY -> 74.dp }
    val colors: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    val type: Typography @Composable @ReadOnlyComposable get() = LocalTypography.current

    /** Low-power mode, for the whole process: everything is at its place at once, and nothing is drawn for every frame. */
    var calm by mutableStateOf(false)

    /** For anything that settles after a gesture. It slows down and stops; it never bounces. */
    fun <T> settle(millis: Int = 280, after: Int = 0): TweenSpec<T> = tween(if (calm) 0 else millis, if (calm) 0 else after, CubicBezierEasing(0.2f, 0f, 0f, 1f))

    /** For what a finger let go of while it moved: it keeps its speed, slows down and stops. It is damped so strongly that it cannot bounce. */
    fun <T> glide(): FiniteAnimationSpec<T> = if (calm) snap() else spring(Spring.DampingRatioNoBouncy, 380f)
}

/** Lays [content] out in this direction, for what runs from left to right in every language, such as time. */
@Composable
fun Directed(direction: LayoutDirection, content: @Composable () -> Unit) {
    val type = LocalTypography.current
    CompositionLocalProvider(LocalLayoutDirection provides direction, LocalTypography provides remember(type, direction) { type.on(direction) }, content = content)
}

@Composable
fun NourTheme(look: Look = Look(), typography: Typography = Typography(), picture: ImageBitmap? = null, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalLook provides look, LocalPicture provides picture, LocalPalette provides remember(look) { Palette(look) },
        LocalTypography provides LocalLayoutDirection.current.let { remember(typography, it) { typography.on(it) } }, LocalIndication provides TiltIndication, LocalOverscrollFactory provides if (Nour.calm) null else TableFactory,
        content = content,
    )
}
