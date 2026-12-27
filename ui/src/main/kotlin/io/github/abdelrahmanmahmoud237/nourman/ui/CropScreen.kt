// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import kotlin.math.roundToInt

/** Which part of a picture is kept. [x] and [y] go from 0, one edge, to 1, the other. */
internal data class Crop(val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f) {
    /** How many pixels of a [width] by [height] picture are kept. With a [zoom] of 1 as many as have the proportions of [aspect]. */
    fun size(width: Int, height: Int, aspect: Float): IntSize {
        val full = if (width > height * aspect) height * aspect to height.toFloat() else width.toFloat() to width / aspect
        return IntSize((full.first / zoom).roundToInt().coerceIn(1, width), (full.second / zoom).roundToInt().coerceIn(1, height))
    }

    fun area(width: Int, height: Int, aspect: Float): IntRect =
        size(width, height, aspect).let { IntRect(IntOffset(((width - it.width) * x).roundToInt(), ((height - it.height) * y).roundToInt()), it) }

    /** Moves the picture under the frame by a part of the frame's size and scales it. */
    fun moved(width: Int, height: Int, aspect: Float, dx: Float, dy: Float, scale: Float): Crop {
        val next = copy(zoom = (zoom * scale).coerceIn(ZOOMS))
        val before = area(width, height, aspect)
        val size = next.size(width, height, aspect)
        // The middle of the frame stays where it is on the picture, apart from what the fingers moved.
        fun place(from: Int, old: Int, new: Int, all: Int, by: Float) = if (all <= new) 0.5f else ((from + old / 2f - new / 2f - by * new) / (all - new)).coerceIn(0f, 1f)
        return next.copy(x = place(before.left, before.width, size.width, width, dx), y = place(before.top, before.height, size.height, height, dy))
    }

    companion object { val ZOOMS = 1f..5f }
}

/** The picture lies under a frame. Move it with one finger and scale it with two, or use the sliders. */
@Composable
internal fun CropScreen(picture: Bitmap, aspect: Float, onCancel: () -> Unit, onDone: (Rect) -> Unit) {
    var crop by remember(picture) { mutableStateOf(Crop()) }
    val image = remember(picture) { picture.asImageBitmap() }
    val label = stringResource(R.string.crop)
    val colors = Nour.colors
    Column(
        Modifier.fillMaxSize().background(colors.surface).pointerInput(Unit) { detectTransformGestures { _, _, _, _ -> } } // nothing below may react
            .statusBarsPadding().navigationBarsPadding().sidesPadding(),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(20.dp), Alignment.Center) {
            Canvas(
                Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = label }.pointerInput(picture, aspect) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val frame = frame(Size(size.width.toFloat(), size.height.toFloat()), aspect)
                        crop = crop.moved(picture.width, picture.height, aspect, pan.x / frame.width, pan.y / frame.height, zoom)
                    }
                },
            ) {
                val frame = frame(size, aspect)
                val area = crop.area(picture.width, picture.height, aspect)
                val scale = frame.width / area.width
                val corner = Offset((size.width - frame.width) / 2, (size.height - frame.height) / 2)
                val place = IntOffset((corner.x - area.left * scale).roundToInt(), (corner.y - area.top * scale).roundToInt())
                drawImage(image, dstOffset = place, dstSize = IntSize((picture.width * scale).roundToInt(), (picture.height * scale).roundToInt()))
                // What will be cut off is darkened.
                val veil = colors.surface.copy(alpha = 0.72f)
                drawRect(veil, size = Size(size.width, corner.y))
                drawRect(veil, Offset(0f, corner.y + frame.height), Size(size.width, size.height - corner.y - frame.height))
                drawRect(veil, Offset(0f, corner.y), Size(corner.x, frame.height))
                drawRect(veil, Offset(corner.x + frame.width, corner.y), Size(size.width - corner.x - frame.width, frame.height))
                drawRect(colors.text, corner, frame, style = Stroke(1.dp.toPx()))
            }
        }
        fun percent(value: Float) = (value * 100).roundToInt()
        Slider(R.string.crop_zoom, percent(crop.zoom), 100..500, 10, "%") { crop = crop.moved(picture.width, picture.height, aspect, 0f, 0f, it / 100f / crop.zoom) }
        Slider(R.string.crop_sideways, percent(crop.x), 0..100, 5, "%") { crop = crop.copy(x = it / 100f) }
        Slider(R.string.crop_height, percent(crop.y), 0..100, 5, "%") { crop = crop.copy(y = it / 100f) }
        Row(Modifier.padding(20.dp), Arrangement.spacedBy(8.dp)) {
            TextButton(stringResource(R.string.crop_done)) { onDone(crop.area(picture.width, picture.height, aspect).let { Rect(it.left, it.top, it.right, it.bottom) }) }
            TextButton(stringResource(R.string.cancel), onClick = onCancel)
        }
    }
}

/** The largest frame of these proportions, with some of the picture showing around it. */
private fun frame(space: Size, aspect: Float): Size {
    val width = minOf(space.width, space.height * aspect) * 0.86f
    return Size(width, width / aspect)
}
