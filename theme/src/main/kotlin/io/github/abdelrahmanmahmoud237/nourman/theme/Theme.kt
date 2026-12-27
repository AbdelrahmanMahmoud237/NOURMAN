// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** The Eclipse colors: moonlit grays, with one coral accent for whatever is playing or changing. */
@Immutable
data class Palette(
    val surface: Color = Color(0xFF08090A),
    val raised: Color = Color(0xFF0F1113),
    val line: Color = Color(0xFF2A2E33),
    val text: Color = Color(0xFFF2F3F4),
    val muted: Color = Color(0xFFA0A5AC),
    val accent: Color = Color(0xFFFF6B57),
    val fog: Color = Color(0xFFCDD4DE),
    val brandGray: Color = Color(0xFF8A8D91),
)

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
)

private val LocalPalette = staticCompositionLocalOf { Palette() }
private val LocalTypography = staticCompositionLocalOf { Typography() }

object Nour {
    val colors: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    val type: Typography @Composable @ReadOnlyComposable get() = LocalTypography.current

    /** For anything that settles after a gesture. It slows down and stops; it never bounces. */
    fun <T> settle(): TweenSpec<T> = tween(280, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))
}

@Composable
fun NourTheme(palette: Palette = Palette(), typography: Typography = Typography(), content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalPalette provides palette, LocalTypography provides typography, LocalIndication provides TouchIndication, content = content,
    )
}
