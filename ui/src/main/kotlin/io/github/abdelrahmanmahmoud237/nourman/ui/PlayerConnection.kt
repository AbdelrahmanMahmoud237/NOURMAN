// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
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
import io.github.abdelrahmanmahmoud237.nourman.player.Feel
import io.github.abdelrahmanmahmoud237.nourman.player.MpvPlayer
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackService
import io.github.abdelrahmanmahmoud237.nourman.player.RepeatMode
import io.github.abdelrahmanmahmoud237.nourman.player.ShuffleFacts
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class PlayerState(
    val count: Int = 0,
    val currentIndex: Int = -1,
    val current: QueueItem? = null,
    val isPlaying: Boolean = false,
    val showPlay: Boolean = true,
    val durationMs: Long? = null,
    val shuffled: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val error: String? = null,
    /** Goes up when entries of the queue change, so that lists read them again. */
    val queueVersion: Int = 0,
    /** Goes up when the position jumps, so that a paused screen reads it again. */
    val positionVersion: Int = 0,
    /** Another phone decides what plays here. It can be asked to go on or jump, but not to change its queue. */
    val follows: Boolean = false,
) {
    /** The queue is kept in play order, shuffled or not. */
    val nextIndex: Int? get() = when {
        count == 0 -> null
        currentIndex < count - 1 -> currentIndex + 1
        else -> 0.takeIf { repeat == RepeatMode.ALL }
    }
    val previousIndex: Int? get() = when {
        count == 0 -> null
        currentIndex > 0 -> currentIndex - 1
        else -> (count - 1).takeIf { repeat == RepeatMode.ALL }
    }
}

/** An entry of the queue. A song can be queued twice, so each entry has a [key] of its own. */
data class QueueItem(val key: Long, val songId: Long?, val title: String?, val artist: String?, val art: String?, val durationMs: Long?)

sealed interface PlayerAction {
    /** Replaces the queue and starts at [index], [positionMs] into the song. With [inOrder] it is not shuffled, even if that was on. */
    data class PlaySongs(val songs: List<Song>, val index: Int = 0, val positionMs: Long = 0, val inOrder: Boolean = false) : PlayerAction
    /** Replaces the queue and plays it in random order. */
    data class ShuffleSongs(val songs: List<Song>) : PlayerAction
    data class QueueSongs(val songs: List<Song>, val next: Boolean) : PlayerAction
    data class AddFiles(val uris: List<Uri>) : PlayerAction
    data class PlayItem(val index: Int) : PlayerAction
    /** Goes to another entry, but stays paused if paused. */
    data class SkipTo(val index: Int) : PlayerAction
    data class Move(val from: Int, val to: Int) : PlayerAction
    data class Remove(val index: Int) : PlayerAction
    data object Clear : PlayerAction
    data object Undo : PlayerAction
    data object PlayPause : PlayerAction
    data object Previous : PlayerAction
    data object Next : PlayerAction
    data object ToggleShuffle : PlayerAction
    data object ChangeRepeat : PlayerAction
    data class SeekTo(val positionMs: Long) : PlayerAction
    data class SeekBy(val deltaMs: Long) : PlayerAction
}

/** What was just taken out of the queue and can be put back. [title] is null when it was everything. */
data class Removed internal constructor(
    val title: String?, internal val items: List<MediaItem>, internal val index: Int, internal val positionMs: Long,
)

/** The UI's only link to playback: actions go in, one immutable state comes out. */
class PlayerConnection(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val mutableState = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = mutableState
    private val mutableRemoved = MutableStateFlow<Removed?>(null)
    val removed: StateFlow<Removed?> = mutableRemoved

    private val mutableDeclined = MutableStateFlow(0)
    /** Goes up when something was wanted that only the phone this one follows can do. */
    val declined: StateFlow<Int> = mutableDeclined

    private val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
        .buildAsync()
    private var controller: MediaController? = null
    private var early: PlayerAction? = null

    init {
        future.addListener({
            if (future.isCancelled) return@addListener
            controller = future.get().also { c ->
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) =
                        publish(player, events.contains(Player.EVENT_TIMELINE_CHANGED), events.contains(Player.EVENT_POSITION_DISCONTINUITY))
                })
                publish(c, queue = true)
            }
            early?.let(::send)
            early = null
        }, ContextCompat.getMainExecutor(app))
    }

    fun positionMs(): Long = controller?.currentPosition ?: 0

    /** An entry of the queue. Read per visible row, because copying 10,000 entries on every change is slow. */
    fun itemAt(index: Int): QueueItem? = controller?.takeIf { index in 0 until it.mediaItemCount }?.getMediaItemAt(index)?.let(::queueItem)

    // The queue remembers which cover a song had when it was added.
    private var newCovers = emptyMap<Long, String?>()
    /** Shows these covers from now on for songs that are queued already. */
    fun setCovers(covers: Map<Long, String?>) {
        newCovers = newCovers + covers
        controller?.let { publish(it, queue = true) }
    }

    /** The notification takes the cover from the player itself, so the current song gets it there, too. */
    private fun giveCover(p: Player) {
        val item = p.currentMediaItem ?: return
        val song = item.mediaId.toLongOrNull()?.takeIf { it in newCovers } ?: return
        val uri = newCovers[song]?.let(Covers::uri)
        if (item.mediaMetadata.artworkUri != uri)
            p.replaceMediaItem(p.currentMediaItemIndex, item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setArtworkUri(uri).build()).build())
    }

    fun forgetRemoved() { mutableRemoved.value = null }

    fun send(action: PlayerAction) {
        // Connecting takes a moment after the app starts. The last tap in that time must not get lost.
        val c = controller ?: run { early = action; return }
        if (state.value.follows && changesQueue(action)) { mutableDeclined.value++; return }
        when (action) {
            is PlayerAction.PlaySongs -> scope.launch { play(c, action.songs, action.index, action.positionMs, if (action.inOrder) false else null) }
            is PlayerAction.ShuffleSongs -> scope.launch { play(c, action.songs, action.songs.indices.random(), shuffled = true) }
            is PlayerAction.QueueSongs -> scope.launch {
                val items = withContext(Dispatchers.Default) { action.songs.map(Song::toMediaItem) }
                c.addMediaItems(if (action.next && c.mediaItemCount > 0) c.currentMediaItemIndex + 1 else c.mediaItemCount, items)
                c.prepare()
            }
            is PlayerAction.AddFiles -> scope.launch { add(c, action.uris) }
            is PlayerAction.PlayItem -> { skip(c, action.index); c.play() }
            is PlayerAction.SkipTo -> skip(c, action.index)
            is PlayerAction.Move -> c.moveMediaItem(action.from, action.to)
            is PlayerAction.Remove -> {
                val item = c.getMediaItemAt(action.index)
                mutableRemoved.value = Removed(item.mediaMetadata.title?.toString().orEmpty(), listOf(item), action.index, 0)
                c.removeMediaItem(action.index)
            }
            PlayerAction.Clear -> {
                mutableRemoved.value =
                    Removed(null, List(c.mediaItemCount, c::getMediaItemAt), c.currentMediaItemIndex, c.currentPosition)
                c.pause()
                c.clearMediaItems()
            }
            PlayerAction.Undo -> removed.value?.let {
                if (it.title != null) c.addMediaItem(it.index.coerceAtMost(c.mediaItemCount), it.items.single())
                else c.setMediaItems(it.items, it.index, it.positionMs)
                mutableRemoved.value = null
            }
            PlayerAction.PlayPause -> Util.handlePlayPauseButtonAction(c)
            // Resolved here and not by the controller, which would shuffle in an order of its own.
            PlayerAction.Next -> state.value.nextIndex?.let { skip(c, it) }
            PlayerAction.Previous ->
                if (c.currentPosition > RESTART_MS) c.seekTo(0) else state.value.previousIndex?.let { skip(c, it) } ?: c.seekTo(0)
            PlayerAction.ToggleShuffle -> c.shuffleModeEnabled = !c.shuffleModeEnabled
            PlayerAction.ChangeRepeat -> c.repeatMode = when (c.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            is PlayerAction.SeekTo -> c.seekTo(action.positionMs)
            is PlayerAction.SeekBy -> c.seekTo((c.currentPosition + action.deltaMs).coerceIn(0, c.duration.takeIf { it >= 0 } ?: Long.MAX_VALUE))
        }
        // The controller already shows the outcome. Passing it on now lets a gesture end where the finger left it.
        publish(c, queue = action is PlayerAction.Move || action is PlayerAction.Remove, position = true)
    }

    /** Plays if it is paused. */
    fun play() { controller?.play() }

    fun release() = MediaController.releaseFuture(future)

    private fun skip(c: MediaController, index: Int) { c.seekToDefaultPosition(index); c.prepare() }

    /** What the player of this phone does with its own queue. Playing other songs is not one of these, because that ends following. */
    private fun changesQueue(action: PlayerAction) = when (action) {
        is PlayerAction.QueueSongs, is PlayerAction.AddFiles, is PlayerAction.Move, is PlayerAction.Remove, PlayerAction.Clear, PlayerAction.ToggleShuffle, PlayerAction.ChangeRepeat -> true
        PlayerAction.Undo -> removed.value?.title != null
        else -> false
    }

    /** The ids of the songs in the queue, in its order. */
    fun songIds(): List<Long> = controller?.run { List(mediaItemCount) { getMediaItemAt(it).mediaId.toLongOrNull() } }.orEmpty().filterNotNull().distinct()

    /** [shuffled] turns that on or off. Null leaves it as it is. */
    private suspend fun play(c: MediaController, songs: List<Song>, index: Int, positionMs: Long = 0, shuffled: Boolean? = null) {
        val followed = state.value.follows
        if (shuffled != null && !followed) c.shuffleModeEnabled = shuffled
        val items = withContext(Dispatchers.Default) { songs.map(Song::toMediaItem) }
        c.setMediaItems(items, index, if (positionMs > 0) positionMs else C.TIME_UNSET)
        c.prepare()
        c.play()
        mutableRemoved.value = null
        // A phone that followed another one gets its own player back with this. Only that one can shuffle.
        if (shuffled != null && followed) {
            withTimeoutOrNull(BACK_MS) { state.first { !it.follows } }
            c.shuffleModeEnabled = shuffled
        }
    }

    private suspend fun add(c: MediaController, uris: List<Uri>) {
        val items = withContext(Dispatchers.IO) { uris.map(::mediaItem) }
        val wasEmpty = c.mediaItemCount == 0
        c.addMediaItems(items)
        c.prepare()
        if (wasEmpty) c.play()
    }

    private fun mediaItem(uri: Uri): MediaItem {
        val name = runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return MediaItem.Builder().setMediaId(uri.toString()).setRequestMetadata(request(uri))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build())
            .build()
    }

    private fun queueItem(item: MediaItem) = QueueItem(
        key = item.requestMetadata.extras?.getLong(KEY) ?: 0,
        songId = item.mediaId.toLongOrNull(),
        title = item.mediaMetadata.title?.toString(),
        artist = item.mediaMetadata.artist?.toString(),
        art = item.mediaId.toLongOrNull().let { id -> if (id in newCovers) newCovers[id] else item.mediaMetadata.artworkUri?.let(Covers::art) },
        durationMs = item.mediaMetadata.durationMs,
    )

    private fun publish(p: Player, queue: Boolean = false, position: Boolean = false) {
        if (newCovers.isNotEmpty()) giveCover(p)
        val old = mutableState.value
        mutableState.value = PlayerState(
            count = p.mediaItemCount,
            currentIndex = if (p.mediaItemCount == 0) -1 else p.currentMediaItemIndex,
            current = p.currentMediaItem?.let(::queueItem),
            isPlaying = p.isPlaying,
            showPlay = Util.shouldShowPlayButton(p),
            durationMs = p.duration.takeIf { it >= 0 },
            shuffled = p.shuffleModeEnabled,
            repeat = when (p.repeatMode) {
                Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                else -> RepeatMode.OFF
            },
            error = p.playerError?.message,
            queueVersion = old.queueVersion + if (queue) 1 else 0,
            positionVersion = old.positionVersion + if (position) 1 else 0,
            follows = !p.isCommandAvailable(Player.COMMAND_SET_SHUFFLE_MODE),
        )
    }

    private companion object {
        const val RESTART_MS = 3000L
        const val BACK_MS = 3000L
    }
}

private const val KEY = "key"
private val nextKey = AtomicLong(1)

/** Every entry of the queue gets a key of its own. */
private fun request(uri: Uri, more: Bundle.() -> Unit = {}) = MediaItem.RequestMetadata.Builder().setMediaUri(uri)
    .setExtras(Bundle().apply { putLong(KEY, nextKey.getAndIncrement()); more() }).build()

/** A new entry for the queue with everything the player needs to know. */
fun Song.toMediaItem(): MediaItem = MediaItem.Builder().setMediaId(id.toString())
    .setRequestMetadata(
        request(Uri.parse(uri)) {
            putLong(MpvPlayer.EXTRA_FACTS, ShuffleFacts(favorite, plays, lastPlayed, Feel(tempo ?: 0, energy)).pack())
            if (leftAtMs > 0) putLong(MpvPlayer.EXTRA_LEFT_AT, leftAtMs)
        },
    )
    .setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs ?: C.TIME_END_OF_SOURCE).build(),
    )
    .setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).setDurationMs(durationMs)
            .setArtworkUri(art?.let(Covers::uri)).build(),
    ).build()
