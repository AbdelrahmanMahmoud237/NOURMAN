// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/** Counts a song as played once enough of it was really heard. Seeking to the end does not count. */
internal class PlayCounter(private val player: Player, private val host: PlaybackHost) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val reached = Runnable { counted = true; player.currentMediaItem?.let { host.onPlayed(it.mediaId) } }
    private var counted = false
    private var heardMs = 0L
    private var since: Long? = null

    override fun onIsPlayingChanged(isPlaying: Boolean) { pause(); if (isPlaying) resume() }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        pause()
        counted = false
        heardMs = 0
        if (player.isPlaying) resume()
    }

    private fun resume() {
        if (counted) return
        since = SystemClock.elapsedRealtime()
        val needed = player.duration.takeIf { it > 0 }?.let { minOf(it / 2, MAX_MS) } ?: UNKNOWN_MS
        handler.postDelayed(reached, (needed - heardMs).coerceAtLeast(0))
    }

    private fun pause() {
        handler.removeCallbacks(reached)
        since?.let { heardMs += SystemClock.elapsedRealtime() - it }
        since = null
    }

    private companion object {
        const val MAX_MS = 4 * 60_000L
        const val UNKNOWN_MS = 30_000L
    }
}
