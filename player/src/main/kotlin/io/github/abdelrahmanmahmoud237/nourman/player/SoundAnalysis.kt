// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import java.util.function.BooleanSupplier

/** Listens to a song and measures it. */
object SoundAnalysis {
    init { System.loadLibrary("nourman_player") }

    /**
     * @property tempo beats per minute, 0 if there is no sound that repeats
     * @property clarity how sure the tempo is, from 0 to about 1
     * @property loudness in LUFS, usually between -30 and -5
     * @property dynamics dB between quiet and loud passages
     * @property centroid the middle of the spectrum in Hz
     * @property onsets how many notes or drums begin in a second
     */
    data class Measures(val tempo: Float, val clarity: Float, val loudness: Float, val dynamics: Float, val centroid: Float, val onsets: Float)

    /**
     * Measures the part of a file from [startMs] to [endMs], where 0 is the end of the file. From long songs it hears only parts.
     * Null if there is nothing to hear, or if [stop], which is asked about once per second of sound, said so.
     * Takes seconds: never call on the main thread.
     */
    fun measure(fd: Int, name: String, startMs: Long, endMs: Long, stop: () -> Boolean): Measures? =
        measure(fd, name, startMs, endMs, BooleanSupplier { stop() })?.let { Measures(it[0], it[1], it[2], it[3], it[4], it[5]) }

    @JvmStatic private external fun measure(fd: Int, name: String, startMs: Long, endMs: Long, stop: BooleanSupplier): FloatArray?
}
