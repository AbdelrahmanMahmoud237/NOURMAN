// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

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
    val Playlist = line("M6 4h12M4 8h16v12H4zM10.5 11.5v5l4-2.5z")
    val Folder = line("M3 6h6l2 2h10v11H3z")
    val Smart = line("M4 6h16M4 12h6M4 18h6M16.5 10l1.4 3.6 3.6 1.4-3.6 1.4-1.4 3.6-1.4-3.6-3.6-1.4 3.6-1.4z")
    val Play = solid("M7 4v16l13-8z")
    val Pause = solid("M6 4h4v16H6zM14 4h4v16h-4z")
    val Previous = solid("M19 5v14L8 12zM5 5h2v14H5z")
    val Next = solid("M5 5v14l11-7zM17 5h2v14h-2z")

    private fun line(path: String, mirror: Boolean = false) = icon(path, mirror) { nodes ->
        addPath(nodes, stroke = SolidColor(Color.White), strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Square)
    }
    private fun solid(path: String) = icon(path, false) { nodes -> addPath(nodes, fill = SolidColor(Color.White)) }

    private fun icon(
        path: String, mirror: Boolean, draw: ImageVector.Builder.(List<androidx.compose.ui.graphics.vector.PathNode>) -> Unit,
    ) = ImageVector.Builder(path, 24.dp, 24.dp, 24f, 24f, autoMirror = mirror).apply { draw(addPathNodes(path)) }.build()
}
