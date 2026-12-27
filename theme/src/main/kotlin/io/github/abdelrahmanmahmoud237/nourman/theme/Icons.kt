// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.unit.dp

/** A drawing that comes in every [IconStyle]. Each is made when it is first shown. */
class Glyph internal constructor(private val path: String, internal val mirror: Boolean, internal val solid: Boolean) {
    private val made = arrayOfNulls<ImageVector>(IconStyle.entries.size)

    /** The same drawing as a path of 24 by 24, for icons that move. */
    internal val outline: Path by lazy { addPathNodes(path).toPath() }

    /** The width of its lines in [style]. 0 is a plain shape without lines around it. */
    internal fun width(style: IconStyle) = when {
        solid -> if (style == IconStyle.ROUND) 1.6f else 0f
        style == IconStyle.FINE -> 1f
        style == IconStyle.BOLD -> 2.4f
        else -> 1.6f
    }

    fun vector(style: IconStyle): ImageVector = made[style.ordinal] ?: ImageVector.Builder(path, 24.dp, 24.dp, 24f, 24f, autoMirror = mirror).apply {
        val white = SolidColor(Color.White)
        val round = style == IconStyle.ROUND
        val width = width(style)
        addPath(
            addPathNodes(path), fill = if (solid) white else null, stroke = if (width > 0) white else null, strokeLineWidth = width,
            strokeLineCap = if (round) StrokeCap.Round else StrokeCap.Square, strokeLineJoin = if (round) StrokeJoin.Round else StrokeJoin.Miter,
        )
    }.build().also { made[style.ordinal] = it }
}

/** Thin square-ended lines for tools, solid shapes for playback. Drawn on a 24 by 24 grid. Arc flags need spaces around them here. */
object Icons {
    val Down = line("M5 9l7 7 7-7")
    val Up = line("M5 15l7-7 7 7")
    val Back = line("M15 5l-7 7 7 7", mirror = true)
    val Forward = line("M9 5l7 7-7 7", mirror = true)
    val Queue = line("M4 6h16M4 12h16M4 18h10")
    val Shuffle = line("M3 7h4l10 10h4M18 14l3 3-3 3M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3")
    val Repeat = line("M4 11V7h15M16 4l3 3-3 3M20 13v4H5M8 20l-3-3 3-3")
    val RepeatOne = line("M4 11V7h15M16 4l3 3-3 3M20 13v4H5M8 20l-3-3 3-3M11 10.5l1.5-1v5.5")
    val Heart = line("M12 20L4 12a5 5 0 0 1 8 -6a5 5 0 0 1 8 6z")
    val HeartFilled = solid("M12 21L3.4 12.6a5.8 5.8 0 0 1 8.6 -7.6a5.8 5.8 0 0 1 8.6 7.6z")
    val Search = line("M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0 -13zM15.5 15.5L21 21")
    val Sort = line("M7 4v16M3 16l4 4 4-4M14 6h7M14 12h5M14 18h3")
    val More = solid("M5 11h2v2H5zM11 11h2v2h-2zM17 11h2v2h-2z")
    val Close = line("M6 6l12 12M18 6L6 18")
    val Add = line("M12 5v14M5 12h14")
    val Remove = line("M5 12h14")
    val Handle = line("M4 9h16M4 15h16")
    val PlayNext = line("M4 6h16M4 12h7M4 18h7M15 11v8l6-4z")
    val AddToQueue = line("M4 6h16M4 12h16M4 18h8M18 15v6M15 18h6")
    val SelectAll = line("M4 4h16v16H4zM8 12l3 3 5-6")
    val Lyrics = line("M4 6h10M4 11h7M4 16h5M17 17a2.5 2.5 0 1 1 -5 0a2.5 2.5 0 1 1 5 0zM17 17V6l4 2")
    val Edit = line("M4 20h4L20 8l-4-4L4 16z")
    val Appearance = line("M4 19L10 5l6 14M6 14h8M18 9v10M15 12h6")
    val Filter = line("M4 6h16M7 12h10M10 18h4")
    val Undo = line("M8 5L4 9l4 4M4 9h11a5 5 0 0 1 0 10h-5", mirror = true)
    val Redo = line("M16 5l4 4-4 4M20 9H9a5 5 0 0 0 0 10h5", mirror = true)
    val Sound = line("M6 4v6M6 14v6M3.5 12h5M12 4v2M12 10v10M9.5 8h5M18 4v10M18 18v2M15.5 16h5")
    val Layout = line("M4 4h16v16H4zM4 10h16M10 10v10")
    val Gesture = line("M9 13V5a1.5 1.5 0 0 1 3 0v6h5a2 2 0 0 1 2 2v3a5 5 0 0 1 -5 5h-2L6 15l1.5 -1.5z")
    val Picture = line("M4 5h16v14H4zM4 16l5-5 4 4 3-3 4 4M15.5 8.5h.5")
    val Backup = line("M4 4h13l3 3v13H4zM8 4v5h7V4M8 20v-6h8v6")
    val Hidden = line("M4 4l16 16M9.5 6.5A9 9 0 0 1 21 12a11 11 0 0 1 -2.5 3.2M6 8.5A11 11 0 0 0 3 12a10 10 0 0 0 11.5 5.2")
    val Shown = line("M3 12a10 10 0 0 1 18 0a10 10 0 0 1 -18 0zM12 10a2 2 0 1 0 0 4a2 2 0 1 0 0 -4z")
    val SeekBack = line("M11 6l-6 6 6 6M19 6l-6 6 6 6")
    val SeekForward = line("M5 6l6 6-6 6M13 6l6 6-6 6")
    val Vibe = line("M4 10v4M8 6v12M12 9v6M16 4v16M20 10v4")
    val Playlist = line("M6 4h12M4 8h16v12H4zM10.5 11.5v5l4-2.5z")
    val Folder = line("M3 6h6l2 2h10v11H3z")
    val Smart = line("M4 6h16M4 12h6M4 18h6M16.5 10l1.4 3.6 3.6 1.4-3.6 1.4-1.4 3.6-1.4-3.6-3.6-1.4 3.6-1.4z")
    val Home = line("M3 20h18M5 16a7 7 0 0 1 14 0M12 3v2.5M4.5 6.5l1.8 1.8M19.5 6.5l-1.8 1.8")
    val Statistics = line("M4 20h16M6 16v-4M10 16V5M14 16v-7M18 16v-2")
    val Orbit = line("M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0 -6zM19 5.5A9.5 9.5 0 1 0 21.3 14M20.5 7.5h.01")
    val Clock = line("M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0 -17zM12 7.5V12l3 2")
    val Share = line("M12 15V4M8 8l4-4 4 4M5 12v8h14v-8")
    val Radio = line("M12 11a1 1 0 1 0 0 2a1 1 0 1 0 0 -2zM8.5 15.5a5 5 0 0 1 0 -7M15.5 8.5a5 5 0 0 1 0 7M5.6 18.4a9 9 0 0 1 0 -12.8M18.4 5.6a9 9 0 0 1 0 12.8")
    val Outputs = line("M4 3.5h9v17H4zM8.5 11a3 3 0 1 0 0 6a3 3 0 1 0 0 -6zM8.5 7h.01M16.5 8.5a6.5 6.5 0 0 1 0 7M19.5 6a11 11 0 0 1 0 12")
    val Near = line("M9 6a6 6 0 1 0 0 12a6 6 0 1 0 0 -12zM12 6.8a6 6 0 1 1 0 10.4")
    val Phone = line("M7 3h10v18H7zM10.5 18h3")
    val Headphones = line("M4 15v-3a8 8 0 0 1 16 0v3M4 14h4v6H4zM16 14h4v6h-4z")
    val Screen = line("M3 5h18v12H3zM8 20.5h8")
    val Usb = line("M12 20.5V3.5M9.5 6L12 3.5 14.5 6M12 17.5l-5-3V12M5.5 9h3v3h-3zM12 14.5l5-3V9M15.5 6h3v3h-3z")
    val Bluetooth = line("M7 7.5l10 9-5 4.5V3l5 4.5-10 9")
    val Album = line("M4 4h16v16H4zM12 8.5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0 -7z")
    val Artist = line("M12 4a4 4 0 1 0 0 8a4 4 0 1 0 0 -8zM4.5 20a7.5 7.5 0 0 1 15 0")
    val Song = line("M9 17.5a2.5 2.5 0 1 1 -5 0a2.5 2.5 0 1 1 5 0zM9 17.5V5l10-2v12M19 15.5a2.5 2.5 0 1 1 -5 0a2.5 2.5 0 1 1 5 0z")
    val Play = solid("M7 4v16l13-8z")
    val Pause = solid("M6 4h4v16H6zM14 4h4v16h-4z")
    val Previous = solid("M19 5v14L8 12zM5 5h2v14H5z")
    val Next = solid("M5 5v14l11-7zM17 5h2v14h-2z")

    private fun line(path: String, mirror: Boolean = false) = Glyph(path, mirror, solid = false)
    private fun solid(path: String) = Glyph(path, mirror = false, solid = true)
}
