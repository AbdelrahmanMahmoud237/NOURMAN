// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** How many of [count] buttons stand beside each other in [width]. Where that would make them too small, they need two rows. */
internal fun Density.inRow(count: Int, width: Int) = if (width >= count * 44.dp.roundToPx()) count else (count + 1) / 2

private val List<Placeable?>.height get() = sumOf { it?.height ?: 0 }

/**
 * Puts the parts of the player below each other, on a turned phone beside the cover. The cover gets the room that the others leave.
 *
 * [content] has one part for each of the [modules]. If there are [tools], so many buttons lie on the cover at the top. Otherwise a part with them
 * comes first. A part after the last module is the strip about another phone, which has come as far as [bond] says. The player itself is [open] so far.
 */
@Composable
internal fun PlayerParts(modules: List<Module>, tools: Int?, bond: () -> Float, open: () -> Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val bars = WindowInsets.statusBars
    Layout(content, modifier) { parts, size ->
        val first = if (tools != null) 0 else 1
        val coverAt = modules.indexOf(Module.COVER).let { if (it < 0) -1 else it + first }
        val split = size.maxWidth > size.maxHeight && coverAt >= 0
        val width = if (split) size.maxWidth / 2 else size.maxWidth
        val all = parts.mapIndexed { i, part -> if (i == coverAt) null else part.measure(Constraints(minWidth = width, maxWidth = width)) }
        val own = all.take(first + modules.size)
        val used = own.height
        val gap = 12.dp.roundToPx()

        // The cover has to stay large enough for the buttons on it, or to be seen at all.
        val least = when {
            coverAt < 0 || split -> 0
            tools == null -> 96.dp.roundToPx() + gap
            else -> bars.getTop(this) + (8 + if (inRow(tools, width - 2 * 2.dp.roundToPx() - 48.dp.roundToPx()) < tools) 96 else 48).dp.roundToPx() + gap
        }
        // The strips at the end go where they do not fit, the last one first. The buttons at the top lead to the same.
        val strips = modules.reversed().takeWhile { it == Module.LYRICS || it == Module.QUEUE }.size
        fun tooMany(more: Int) = (0..strips).find { used - own.takeLast(it).height + more + least <= size.maxHeight }
        val shown = own.dropLast(tooMany(0) ?: strips)
        // The strip about another phone counts more than they do and takes their place.
        val tie = all.getOrNull(own.size)?.takeIf { tooMany(it.height) != null }
        val stays = if (tie == null) shown else own.dropLast(tooMany(tie.height)!!)
        val replaced = shown.drop(stays.size)
        val come = if (tie == null) 0f else bond()
        val last = lerp(replaced.height, tie?.height ?: 0, come)
        val taken = stays.height + last

        // The proportions of the design, or less on short screens: everything else always fits.
        val coverHeight = when {
            coverAt < 0 -> 0
            split -> size.maxHeight
            else -> minOf(width * 430 / 390, size.maxHeight - taken - gap).coerceAtLeast(0)
        }
        val cover = if (coverAt < 0) null else parts[coverAt].measure(Constraints.fixed(width, coverHeight))
        val free = (size.maxHeight - taken - if (split) 0 else coverHeight).coerceAtLeast(0)
        layout(size.maxWidth, size.maxHeight) {
            // The parts below the cover follow it with a delay, the lower the later, while the player comes up.
            fun Placeable.put(i: Int, y: Int, alpha: Float = 1f) = placeRelativeWithLayer(if (split) width else 0, y) {
                val away = 1 - open()
                translationY = (26 + 20 * i).dp.toPx() * away * away
                this.alpha = alpha
            }
            var y = 0
            if (split) cover!!.placeRelative(0, 0)
            stays.forEachIndexed { i, part ->
                // Without a cover above them, the rest would stick to the top.
                if (i == first && (split || cover == null)) y += free / 2
                // Strips that come last lie at the bottom. Space that is left goes above them.
                if (i == own.size - strips) y = size.maxHeight - last - stays.drop(i).height
                if (part != null) { part.put(i, y); y += part.height }
                else if (!split) { cover!!.placeRelative(0, y); y += coverHeight }
            }
            y = size.maxHeight - last
            // First one of them fades away, then the other one comes.
            if (come < 0.5f) replaced.forEachIndexed { i, part -> part!!.put(stays.size + i, y, 1 - 2 * come); y += part.height }
            if (come > 0f) tie!!.put(own.size, size.maxHeight - last, if (replaced.isEmpty()) come else (2 * come - 1).coerceAtLeast(0f))
        }
    }
}
