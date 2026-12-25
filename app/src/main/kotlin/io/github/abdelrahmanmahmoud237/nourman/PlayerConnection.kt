// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlayerState(
    val count: Int = 0,
    val currentIndex: Int = -1,
    val title: String? = null,
    val artist: String? = null,
    val isPlaying: Boolean = false,
    val showPlay: Boolean = true,
    val durationMs: Long? = null,
    val error: String? = null,
)

sealed interface PlayerAction {
    /** Replaces the queue and starts at [index]. */
    data class PlaySongs(val songs: List<Song>, val index: Int = 0) : PlayerAction
    data class QueueSongs(val songs: List<Song>, val next: Boolean) : PlayerAction
    data class AddFiles(val uris: List<Uri>) : PlayerAction
    data class PlayItem(val index: Int) : PlayerAction
    data object PlayPause : PlayerAction
    data object Previous : PlayerAction
    data object Next : PlayerAction
    data class SeekBy(val deltaMs: Long) : PlayerAction
}

/** The UI's only link to playback: actions go in, one immutable state comes out. */
class PlayerConnection(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val mutableState = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = mutableState

    private val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
        .buildAsync()
    private var controller: MediaController? = null
    private var early: PlayerAction? = null

    init {
        future.addListener({
            if (future.isCancelled) return@addListener
            controller = future.get().also { c ->
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) = publish(player)
                })
                publish(c)
            }
            early?.let(::send)
            early = null
        }, ContextCompat.getMainExecutor(app))
    }

    fun positionMs(): Long = controller?.currentPosition ?: 0

    fun send(action: PlayerAction) {
        // Connecting takes a moment after the app starts. The last tap in that time must not get lost.
        val c = controller ?: run { early = action; return }
        when (action) {
            is PlayerAction.PlaySongs -> scope.launch {
                val items = withContext(Dispatchers.Default) { action.songs.map(::mediaItem) }
                c.setMediaItems(items, action.index, C.TIME_UNSET)
                c.prepare()
                c.play()
            }
            is PlayerAction.QueueSongs -> scope.launch {
                val items = withContext(Dispatchers.Default) { action.songs.map(::mediaItem) }
                c.addMediaItems(if (action.next && c.mediaItemCount > 0) c.currentMediaItemIndex + 1 else c.mediaItemCount, items)
                c.prepare()
            }
            is PlayerAction.AddFiles -> scope.launch { add(c, action.uris) }
            is PlayerAction.PlayItem -> { c.seekToDefaultPosition(action.index); c.prepare(); c.play() }
            PlayerAction.PlayPause -> Util.handlePlayPauseButtonAction(c)
            PlayerAction.Previous -> c.seekToPrevious()
            PlayerAction.Next -> c.seekToNext()
            is PlayerAction.SeekBy -> c.seekTo((c.currentPosition + action.deltaMs).coerceAtLeast(0))
        }
    }

    fun release() = MediaController.releaseFuture(future)

    private suspend fun add(c: MediaController, uris: List<Uri>) {
        val items = withContext(Dispatchers.IO) { uris.map(::mediaItem) }
        val wasEmpty = c.mediaItemCount == 0
        c.addMediaItems(items)
        c.prepare()
        if (wasEmpty) c.play()
    }

    /** Title of a queue entry. Read per visible row, because copying 10,000 titles on every change is slow. */
    fun titleAt(index: Int): String? = controller?.takeIf { index < it.mediaItemCount }?.getMediaItemAt(index)?.mediaMetadata?.title?.toString()

    private fun mediaItem(song: Song): MediaItem = MediaItem.Builder().setMediaId(song.id.toString())
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse(song.uri)).build())
        .setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(song.startMs)
                .setEndPositionMs(song.endMs ?: C.TIME_END_OF_SOURCE).build(),
        )
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(song.title).setArtist(song.artist).setAlbumTitle(song.album)
                .setDurationMs(song.durationMs).build(),
        ).build()

    private fun mediaItem(uri: Uri): MediaItem {
        val name = runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return MediaItem.Builder().setMediaId(uri.toString())
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build())
            .build()
    }

    private fun publish(p: Player) {
        mutableState.value = PlayerState(
            count = p.mediaItemCount,
            title = p.mediaMetadata.title?.toString(),
            artist = p.mediaMetadata.artist?.toString(),
            currentIndex = if (p.mediaItemCount == 0) -1 else p.currentMediaItemIndex,
            isPlaying = p.isPlaying,
            showPlay = Util.shouldShowPlayButton(p),
            durationMs = p.duration.takeIf { it >= 0 },
            error = p.playerError?.message,
        )
    }
}
