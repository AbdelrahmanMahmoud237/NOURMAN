// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * Measures how long songs are really heard, and counts a song as played once that is enough. Jumping to the end does not count.
 * A song is reported when at least [least] of it was heard, then every [again], and when it pauses or ends. After a pause longer than
 * [rest] the same song counts as heard at another time.
 */
internal class PlayCounter(
    private val player: Player, private val host: PlaybackHost,
    private val least: Long = 5_000, private val again: Long = 60_000, private val rest: Long = 30 * 60_000,
) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val reached = Runnable { counted = true; countedNow = true; song?.let(host::onPlayed); report() }
    private val minute = object : Runnable { override fun run() { report(); handler.postDelayed(this, again) } }

    /** What is heard. At a change of songs the player already names the next one. */
    private var song: String? = null
    private var counted = false
    /** Heard since the song began, but before [startedAt]. */
    private var earlierMs = 0L
    // One time of being heard.
    private var startedAt = 0L
    private var heardMs = 0L
    private var countedNow = false
    private var reported: Pair<Long, Boolean>? = null
    /** Since when it plays, and when it last stopped. */
    private var since: Long? = null
    private var stopped = 0L

    override fun onIsPlayingChanged(isPlaying: Boolean) { pause(); if (isPlaying) resume() }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        pause()
        song = null
        if (player.isPlaying) resume()
    }

    /** Reports what was heard last. */
    fun close() = pause()

    private fun resume() {
        val now = SystemClock.elapsedRealtime()
        if (song == null) {
            song = player.currentMediaItem?.mediaId ?: return
            counted = false
            earlierMs = 0
            begin()
        } else if (now - stopped > rest) {
            earlierMs += heardMs
            begin()
        }
        since = now
        if (!counted) {
            val needed = player.duration.takeIf { it > 0 }?.let { minOf(it / 2, MAX_MS) } ?: UNKNOWN_MS
            handler.postDelayed(reached, (needed - earlierMs - heardMs).coerceAtLeast(0))
        }
        handler.postDelayed(minute, again)
    }

    private fun begin() { startedAt = System.currentTimeMillis(); heardMs = 0; countedNow = false; reported = null }

    private fun pause() {
        handler.removeCallbacks(reached)
        handler.removeCallbacks(minute)
        val from = since ?: return
        stopped = SystemClock.elapsedRealtime()
        heardMs += stopped - from
        since = null
        report()
    }

    private fun report() {
        val ms = heardMs + (since?.let { SystemClock.elapsedRealtime() - it } ?: 0)
        val now = ms / 1000 to countedNow
        // Jumping back and forth in a song pauses it for a moment each time.
        if (ms < least || reported == now) return
        reported = now
        song?.let { host.onHeard(it, startedAt, ms, countedNow) }
    }

    private companion object {
        const val MAX_MS = 4 * 60_000L
        const val UNKNOWN_MS = 30_000L
    }
}
