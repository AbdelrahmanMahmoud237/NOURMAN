// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.abdelrahmanmahmoud237.nourman.theme.Moon
import io.github.abdelrahmanmahmoud237.nourman.theme.Night
import io.github.abdelrahmanmahmoud237.nourman.theme.Palette
import io.github.abdelrahmanmahmoud237.nourman.theme.moonlight
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Pictures for widgets. The launcher only shows them, so they are drawn here, by the same code as in the app. */
internal class WidgetArt(private val dpi: Int) {
    /**
     * A picture that is [size] large on the screen. It gets fewer points if there would be more than [MOST], because it goes to the
     * launcher again and again while a song plays.
     */
    fun picture(size: DpSize, draw: DrawScope.() -> Unit): Bitmap {
        val screen = dpi / 160f
        val points = size.width.value * size.height.value * screen * screen
        val scale = if (points > MOST) sqrt(MOST / points) else 1f
        val density = Density(screen * scale)
        val pixels = with(density) { IntSize(size.width.roundToPx().coerceAtLeast(1), size.height.roundToPx().coerceAtLeast(1)) }
        val image = ImageBitmap(pixels.width, pixels.height)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), Size(pixels.width.toFloat(), pixels.height.toFloat()), draw)
        return image.asAndroidBitmap().also { it.density = (dpi * scale).roundToInt() }
    }

    /** The cover in the shadow of the eclipse, or an empty moon. Null leaves out the shadow. */
    fun cover(cover: ImageBitmap?, size: DpSize, colors: Palette, corner: Int, played: Float?): Bitmap = picture(size) {
        if (cover == null) noCover(colors) else fill(cover)
        if (played != null) shade(played, colors.accent, colors.shadow)
        cutCorners(corner)
    }

    /** The cover as a moon. Null for [light] lets it fill the picture, otherwise there is room for this light around it. */
    fun disc(cover: ImageBitmap?, size: DpSize, colors: Palette, played: Float?, light: Color? = null, isDim: Boolean = false): Bitmap = picture(size) {
        val room = if (light == null) 0f else size.width.toPx() * GLOW
        val r = this.size.minDimension / 2 - room
        val scope = CanvasDrawScope()
        val disc = ImageBitmap((2 * r).roundToInt(), (2 * r).roundToInt())
        scope.draw(this, layoutDirection, Canvas(disc), Size(disc.width.toFloat(), disc.height.toFloat())) {
            if (cover == null) noCover(colors) else fill(cover)
            if (isDim) drawRect(colors.shadow, alpha = 0.5f)
            if (played != null) shade(played, colors.accent, colors.shadow)
            cut(Path().apply { addOval(Rect(Offset.Zero, this@draw.size)) })
        }
        if (light != null && light.alpha > 0) drawCircle(
            Brush.radialGradient((1 - GLOW * 2.2f) to light.copy(alpha = 0.6f), (1 - GLOW) to light.copy(alpha = 0.18f), 1f to Color.Transparent), this.size.minDimension / 2,
        )
        drawImage(disc, Offset(center.x - disc.width / 2f, center.y - disc.height / 2f))
    }

    /** The light a cover throws on what is around it. A few points are enough, the launcher stretches them. */
    fun light(size: DpSize, middle: Offset, reach: Float, color: Color, strength: Float): Bitmap = picture(DpSize(size.width / LIGHT, size.height / LIGHT)) {
        val at = Offset(middle.x.dp.toPx(), middle.y.dp.toPx()) / LIGHT
        drawRect(Brush.radialGradient(0f to color.copy(alpha = strength), 0.45f to color.copy(alpha = strength * 0.42f), 1f to Color.Transparent, center = at, radius = reach.dp.toPx() / LIGHT))
    }

    /** The moon at [phase] in its sky. [middle] and [radius] are in dp. Stars stand where [free] leaves room, and can only be seen while the moon is dark. */
    fun sky(size: DpSize, moon: ImageBitmap, phase: Float, middle: Offset, radius: Float, colors: Palette, corner: Int, calm: Boolean, free: (Offset) -> Boolean): Bitmap = picture(size) {
        val unit = 1.dp.toPx()
        val at = middle * unit
        if (!calm) {
            val light = Moon.lit(phase)
            val stars = Moonshine.stars(70, this.size.width, this.size.height) { (it - at).getDistance() > radius * unit * 1.08f && free(it / unit) }
            Moonshine(stars, at, radius * unit, lerp(colors.text, colors.fog, 0.4f)).run {
                glow(0.25f + 0.75f * light)
                stars((1 - 0.8f * light).coerceAtLeast(0.25f))
            }
        }
        moonlight(moon, at, radius * unit, Night(colors.surface), phase)
        cutCorners(corner)
    }

    /** A day as a moon. */
    fun day(size: DpSize, phase: Float, colors: Palette): Bitmap = picture(size) { dayMoon(this.size, phase, colors)() }

    /** The middle of [image], as large as fits. */
    private fun DrawScope.fill(image: ImageBitmap) {
        val scale = maxOf(size.width / image.width, size.height / image.height)
        val part = IntSize((size.width / scale).roundToInt().coerceIn(1, image.width), (size.height / scale).roundToInt().coerceIn(1, image.height))
        drawImage(
            image, IntOffset((image.width - part.width) / 2, (image.height - part.height) / 2), part, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
    }

    private fun DrawScope.cutCorners(corner: Int) { if (corner > 0) cut(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(corner.dp.toPx()))) }) }

    /** Takes away everything outside of [shape]. Clipping would leave rough edges here. */
    private fun DrawScope.cut(shape: Path) {
        shape.fillType = PathFillType.EvenOdd
        shape.addRect(Rect(Offset(-2f, -2f), Size(size.width + 4, size.height + 4)))
        drawPath(shape, Color.Black, blendMode = BlendMode.Clear)
    }

    private companion object {
        const val MOST = 420_000f
        const val LIGHT = 8f
        /** How wide the light around a disc is, as a part of the picture. */
        const val GLOW = 0.09f
    }
}
