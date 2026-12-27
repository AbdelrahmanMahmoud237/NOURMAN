// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import io.github.abdelrahmanmahmoud237.nourman.player.SoundAnalysis
import kotlin.math.ln
import kotlin.math.roundToInt

/** Turns what was measured in a song into numbers people can use. All of them are estimates. */
internal object Estimates {
    /** Raise this when the numbers change their meaning. Every song is then heard again. */
    const val VERSION = 1
    /** Below this the peaks repeat no better than by chance. */
    const val CLEAR = 0.2f

    fun of(song: SongToHear, measured: SoundAnalysis.Measures?): AnalysisRow {
        if (measured == null || measured.loudness <= -69) return AnalysisRow(song.id, song.hash, VERSION, null, null, null, null, null)
        val brightness = brightness(measured.centroid)
        return AnalysisRow(
            song.id, song.hash, VERSION, measured.tempo.takeIf { measured.clarity >= CLEAR && it > 0 }?.roundToInt(),
            energy(measured.loudness, measured.onsets, brightness), measured.loudness.roundToInt(), brightness, measured.dynamics.roundToInt(),
        )
    }

    /** From 300 Hz to 6 kHz, in steps that sound equally large. */
    fun brightness(centroid: Float): Int = (100 * ln(centroid.coerceAtLeast(1f) / 300) / ln(20f)).coerceIn(0f, 100f).roundToInt()

    /** Mostly how loud a song is made, then how much happens in it, then how bright it is. */
    fun energy(loudness: Float, onsets: Float, brightness: Int): Int =
        (50 * ((loudness + 28) / 22).coerceIn(0f, 1f) + 30 * (onsets / 7).coerceIn(0f, 1f) + 0.2f * brightness).roundToInt()
}
