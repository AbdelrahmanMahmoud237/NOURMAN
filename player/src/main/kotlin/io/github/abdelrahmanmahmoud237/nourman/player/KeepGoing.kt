// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Adds songs as soon as the last one of the queue plays, so that the music does not end. A queue that begins again by itself is left alone,
 * and so is one that is paused or over: switching this on never starts music.
 */
internal class KeepGoing(private val player: Player, private val scope: CoroutineScope, private val find: suspend (List<String>) -> List<MediaItem>) : Player.Listener {
    var on = false
        set(value) { field = value; look() }

    /** The last song, for which others are being looked for or were not found. */
    private var last: String? = null
    private var search: Job? = null

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(
                Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED,
            )
        ) look()
    }

    private fun look() {
        val count = player.mediaItemCount
        val isLast = on && player.playWhenReady && player.repeatMode == Player.REPEAT_MODE_OFF && count > 0 && player.currentMediaItemIndex == count - 1
        val song = if (isLast) player.currentMediaItem?.mediaId else null
        if (song == last) return
        if (song != null && player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING) return
        search?.cancel()
        last = song
        if (song == null) return
        val queued = (maxOf(0, count - MEMORY) until count).map { player.getMediaItemAt(it).mediaId }
        search = scope.launch {
            val more = find(queued).mapNotNull(MediaItem::addressed).ifEmpty { return@launch }
            // A short song, or one that cannot be opened, can be over by now.
            val isOver = player.playbackState == Player.STATE_ENDED
            player.addMediaItems(more)
            if (isOver) player.seekToDefaultPosition(count)
        }
    }

    private companion object {
        /** So many songs back nothing is repeated, if there are others. */
        const val MEMORY = 200
    }
}
