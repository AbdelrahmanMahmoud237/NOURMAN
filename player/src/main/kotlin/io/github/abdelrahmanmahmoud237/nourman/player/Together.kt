// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import kotlin.math.abs

/**
 * What a phone says about its music: [positionMs] of the song [key] is heard [at] this time. Times are those of
 * [android.os.SystemClock.elapsedRealtimeNanos], because that clock goes on while a phone sleeps.
 */
data class Beat(
    val key: Long, val positionMs: Double, val at: Long, val playing: Boolean, val speed: Float = 1f, val pitch: Float = 1f,
    /** Measured while the music had been running for a while. Just after a start, phones are not sure themselves how late their sound is. */
    val exact: Boolean = true,
    /** Stays the same as long as the music just goes on, so that beats can be compared. */
    val round: Int = 0,
)

/** What somebody would like whose phone follows another one. That one decides. */
sealed interface Wish {
    data object Play : Wish
    data object Pause : Wish
    data object Next : Wish
    data object Previous : Wish
    /** To another place in the song [key]. */
    data class Seek(val key: Long, val positionMs: Long) : Wish
    /** To another song in the queue of the phone that leads. */
    data class Go(val key: Long) : Wish
}

/** How a phone that follows is getting on. */
enum class Phase {
    /** On its way to the right place in the song. */
    JOINING,
    IN_STEP,
    PAUSED,
    /** The song is not on this phone, or cannot be played here. */
    MISSING,
    /** A call or another app has the sound. */
    AWAY,
}

/** Turns what is measured on the phone that leads into beats. A [Beat] only comes when the measurements make sense. */
internal class Pulse {
    private var round = 0
    private var since = 0L
    private var key = 0L
    private var last: Beat? = null

    /** The music jumped, stopped or went on. */
    fun turn(now: Long) { round++; since = now; last = null }

    fun paused(key: Long, positionMs: Double, now: Long, speed: Float, pitch: Float): Beat =
        Beat(key, positionMs, now, playing = false, speed, pitch, exact = false, round)

    /** Null as long as the sound is not really running yet: then ask again soon. */
    fun playing(key: Long, positionMs: Double, at: Long, speed: Float, pitch: Float): Beat? {
        if (key != this.key) { this.key = key; last = null }
        val beat = Beat(key, positionMs, at, playing = true, speed, pitch, exact = at - since > SETTLED, round)
        val before = last ?: run { last = beat; return null }
        if (at - before.at < APART) return null
        val moved = positionMs - before.positionMs
        val expected = (at - before.at) / 1e6 * speed
        last = beat
        return beat.takeIf { abs(moved - expected) < MAX_JITTER_MS || at - since > GIVE_UP }
    }

    private companion object {
        const val APART = 40_000_000L
        const val MAX_JITTER_MS = 12.0
        const val SETTLED = 1_200_000_000L
        const val GIVE_UP = 3_000_000_000L
    }
}
