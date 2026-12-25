// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import kotlin.math.pow

/** Tells whether text can be read, by the measure of the Web Content Accessibility Guidelines (WCAG). */
object Contrast {
    /** What the guidelines ask for text of normal size. */
    const val ENOUGH = 4.5f

    /** How light a color looks, from 0 to 1. */
    fun luminance(color: Int): Double {
        fun channel(shift: Int) = ((color shr shift and 0xFF) / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /** From 1, the same color, to 21, black on white. */
    fun ratio(a: Int, b: Int): Float {
        val (dark, light) = listOf(luminance(a), luminance(b)).sorted()
        return ((light + 0.05) / (dark + 0.05)).toFloat()
    }

    enum class Part { TEXT, MUTED, ACCENT }
    /** [part] is hard to read: its contrast is only [ratio] where the background is worst. */
    data class Problem(val part: Part, val ratio: Float)

    /** What is hard to read in [look]. [picture] has colors from all over its background picture, if it shows one. */
    fun check(look: Look, picture: List<Int> = emptyList()): List<Problem> {
        val behind = behind(look, picture) + look.raised
        return Part.entries.map { part -> Problem(part, behind.minOf { ratio(look.color(part), it) }) }.filter { it.ratio < ENOUGH }
    }

    /** The colors text can lie on. */
    private fun behind(look: Look, picture: List<Int>): List<Int> = when (look.backdrop) {
        Backdrop.PLAIN -> listOf(look.surface)
        // Between two stops there can be colors that are darker or lighter than both, so more than the stops counts.
        Backdrop.GRADIENT -> (0..20).map { look.gradient.colorAt(it * 5f) }
        Backdrop.IMAGE -> picture.map { mix(it, look.surface, look.dim / 100f) }.ifEmpty { listOf(look.surface) }
    }

    private fun Look.color(part: Part) = when (part) { Part.TEXT -> text; Part.MUTED -> muted; Part.ACCENT -> accent }

    /**
     * A look close to this one that can be read. The colors of the text change if that is enough, otherwise the background moves
     * towards the surface color, as little as needed. A page, [ofPage], has no text colors of its own: there only the accent
     * and the background change.
     */
    fun fix(look: Look, picture: List<Int> = emptyList(), ofPage: Boolean = false): Look {
        if (check(look, picture).isEmpty()) return look
        val away = if (luminance(look.text) > 0.18) BLACK else WHITE
        var best = look
        for (deeper in if (ofPage) 0..10 else 0..0) for (step in if (look.backdrop == Backdrop.PLAIN) 0..0 else 0..20) {
            val surface = mix(look.surface, away, deeper / 10f)
            val calmer = look.copy(
                surface = surface,
                dim = if (look.backdrop == Backdrop.IMAGE) look.dim + (100 - look.dim) * step / 20 else look.dim,
                gradient = if (look.backdrop != Backdrop.GRADIENT) look.gradient
                    else look.gradient.copy(stops = look.gradient.stops.map { it.copy(color = mix(it.color, surface, step / 20f)) }),
            )
            val behind = behind(calmer, picture) + calmer.raised
            best = calmer.copy(accent = readable(look.accent, behind))
            if (!ofPage) best = best.copy(text = readable(look.text, behind), muted = readable(look.muted, behind))
            if (check(best, picture).isEmpty()) return best
        }
        return best
    }

    /** The color closest to [color] that can be read on everything in [behind], or the best there is. */
    fun readable(color: Int, behind: List<Int>): Int {
        fun worst(color: Int) = behind.minOf { ratio(color, it) }
        val steps = (0..50).flatMap { step -> listOf(mix(color, WHITE, step / 50f), mix(color, BLACK, step / 50f)) }
        return steps.firstOrNull { worst(it) >= ENOUGH } ?: steps.maxBy(::worst)
    }

    private const val WHITE = -1
    private const val BLACK = 0xFF shl 24
}
