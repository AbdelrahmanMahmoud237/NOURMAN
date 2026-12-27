// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

/**
 * Knows how far the clock of the other phone is ahead of this one. Each question for the time gives an answer that is wrong by at most half
 * of the time that the question took, so the quickest answers count. They get worse with time, because no two clocks run equally fast.
 */
internal class PeerClock {
    private class Answer(val at: Long, val ahead: Long, val trip: Long)

    private val answers = ArrayList<Answer>()

    /** A question left at [sent], was [received] and [answered] by the other phone, and the answer was [back] here. */
    fun add(sent: Long, received: Long, answered: Long, back: Long) {
        val trip = (back - sent) - (answered - received)
        if (trip < 0 || back < sent) return // not possible, so somebody made it up
        answers += Answer(back, ((received - sent) + (answered - back)) / 2, trip)
        // While files are sent, all answers are slow. Then a good one from before is worth more than many new ones.
        while (answers.size > KEPT) answers -= answers.maxBy { it.doubt(back) }
    }

    private fun Answer.doubt(now: Long) = trip / 2.0 + (now - at) * DRIFT

    /** Nanoseconds to add to the time here to get the time there. Null before the first answers. */
    fun ahead(now: Long): Long? {
        if (answers.size < ENOUGH) return null
        val best = answers.sortedBy { it.doubt(now) }.take(maxOf(ENOUGH, answers.size / 4)).map { it.ahead }.sorted()
        return best[best.size / 2]
    }

    /** How wrong it can be, in milliseconds. */
    fun doubtMs(now: Long): Double? = answers.minOfOrNull { it.doubt(now) }?.let { it / 1e6 }

    private companion object {
        const val KEPT = 40
        const val ENOUGH = 3
        /** The worst case for two ordinary clocks: this many nanoseconds per nanosecond. */
        const val DRIFT = 80e-6
    }
}
