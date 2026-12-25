// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import kotlin.math.abs
import kotlin.math.log2
import kotlin.random.Random

/** Estimates of how a song sounds. [tempo] is 0 if it has no steady beat, and [energy] is null if nobody heard the song yet. */
data class Feel(val tempo: Int, val energy: Int?)

/** Puts songs in an order in which tempo and energy change little from one to the next. */
internal object SmartMix {
    /**
     * What follows [current]. Each time one of the closest songs comes next. Some songs are passed over by chance, so that the order is
     * another one each time. Songs nobody heard yet come last, in any order.
     */
    fun <T> order(current: T, rest: List<T>, feel: (T) -> Feel, random: Random): List<T> {
        val (known, unknown) = rest.partition { feel(it).energy != null }
        val count = known.size
        val octave = FloatArray(count) { octave(feel(known[it]).tempo) }
        val energy = FloatArray(count) { feel(known[it]).energy!!.toFloat() }
        val left = IntArray(count) { it }
        // Looking at every song each time takes too long for thousands. A good part of them is enough then.
        val looks = (BUDGET / count.coerceAtLeast(1)).coerceAtLeast(MIN_LOOKS)
        val first = feel(current)
        var lastOctave = octave(first.tempo)
        var lastEnergy = first.energy?.toFloat() ?: Float.NaN
        return buildList(rest.size) {
            for (size in count downTo 1) {
                var best = random.nextInt(size)
                if (!lastEnergy.isNaN()) {
                    var least = Float.MAX_VALUE
                    val all = size <= looks
                    for (i in 0 until if (all) size else looks) {
                        val at = if (all) i else random.nextInt(size)
                        if (all && random.nextInt(4) == 0) continue
                        val d = distance(lastOctave, lastEnergy, octave[left[at]], energy[left[at]])
                        if (d < least) { least = d; best = at }
                    }
                }
                val chosen = left[best]
                left[best] = left[size - 1]
                lastOctave = octave[chosen]
                lastEnergy = energy[chosen]
                add(known[chosen])
            }
            addAll(unknown.shuffled(random))
        }
    }

    private fun octave(tempo: Int) = if (tempo > 0) log2(tempo.toFloat()) else Float.NaN

    /** 1 is a change people notice: a tenth of the tempo, or a fifth of the energy. */
    fun distance(a: Feel, b: Feel) = distance(octave(a.tempo), a.energy!!.toFloat(), octave(b.tempo), b.energy!!.toFloat())

    private fun distance(octaveA: Float, energyA: Float, octaveB: Float, energyB: Float): Float {
        val tempo = when {
            octaveA.isNaN() && octaveB.isNaN() -> 0f
            octaveA.isNaN() || octaveB.isNaN() -> 1.5f
            else -> {
                // Twice the tempo still fits, and the estimate is sometimes off by just that.
                val apart = abs(octaveA - octaveB)
                minOf(apart, abs(apart - 1) + 0.05f) / 0.1375f
            }
        }
        return tempo + abs(energyA - energyB) / 20
    }

    private const val BUDGET = 600_000
    private const val MIN_LOOKS = 60
}
