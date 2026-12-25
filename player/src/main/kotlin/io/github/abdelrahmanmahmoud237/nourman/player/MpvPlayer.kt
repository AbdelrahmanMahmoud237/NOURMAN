// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlin.math.abs

/** Presents [PlaybackEngine] as a Media3 player. Main thread only. */
@OptIn(UnstableApi::class)
class MpvPlayer internal constructor(context: Context, engineOptions: Map<String, String>) :
    SimpleBasePlayer(Looper.getMainLooper()) {

    constructor(context: Context) : this(context, emptyMap())

    private class Item(val id: Long, val media: MediaItem, var durationMs: Long? = null)

    private val queue = PlayQueue<Item>()
    private var nextId = 1L
    private var prepared = false
    private var loadedInEngine = false
    private var status = Player.STATE_IDLE
    private var playWhenReady = false
    private var playReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
    private var suspended = false
    private var error: PlaybackException? = null
    private var failures = 0
    private var parameters = PlaybackParameters.DEFAULT
    private var volume = 1f
    private var anchor = PlaybackEngine.Anchor(0, 0, 0f)
    private var autoAdvanced = false
    private var engineEntry = 0L

    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nourman:playback").apply { setReferenceCounted(false) }

    private val focus = AudioFocus(context, object : AudioFocus.Callback {
        override fun onFocusLost() = pauseBecause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
        override fun onFocusSuspended() { suspended = true; applyPause(); invalidateState() }
        override fun onFocusRestored() { suspended = false; applyPause(); invalidateState() }
        override fun onBecomingNoisy() = pauseBecause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
    })

    private val engine = PlaybackEngine(context, object : PlaybackEngine.Listener {
        override fun onStarted(id: Long, entry: Long) {
            val index = queue.items.indexOfFirst { it.id == id }
            if (index < 0) return
            if (loadedInEngine) {
                autoAdvanced = true
                anchor = PlaybackEngine.Anchor(0, 0, 0f)
            } else {
                status = Player.STATE_BUFFERING
            }
            loadedInEngine = true
            engineEntry = entry
            queue.moveTo(index)
            pushNext()
            invalidateState()
        }
        override fun onLoaded(id: Long, durationMs: Long?) {
            val item = queue.items.firstOrNull { it.id == id } ?: return
            // A length from the library is close enough. Changing it would resend the whole queue to every controller.
            val known = item.durationMs
            if (durationMs != null && (known == null || abs(known - durationMs) > 1000)) {
                item.durationMs = durationMs
                queueChanged()
            }
            invalidateState()
        }
        override fun onReady() {
            failures = 0
            status = Player.STATE_READY
            invalidateState()
        }
        override fun onAnchor(anchor: PlaybackEngine.Anchor) {
            this@MpvPlayer.anchor = anchor
            invalidateState()
        }
        override fun onError(id: Long, message: String) {
            failures++
            lastFailure = message
            // mpv moves on to the next track by itself. Stop once nothing in the queue plays.
            if (failures >= queue.items.size) fail(message)
        }
        override fun onQueueFinished() {
            if (status == Player.STATE_IDLE) return
            // The track ended before its successor was queued. The engine starts that one by itself.
            if (nextItem() != null) return
            loadedInEngine = false
            if (failures > 0) return fail(lastFailure)
            status = Player.STATE_ENDED
            anchor = PlaybackEngine.Anchor(current()?.durationMs ?: position(), 0, 0f)
            focus.abandon()
            updateResources()
            invalidateState()
        }
        override fun onFatal(message: String) = fail(message)
    }, engineOptions)

    private var lastFailure = ""

    /** Asks mpv for the exact position again. */
    internal fun resync() = engine.requestAnchor()

    private fun current(): Item? = queue.items.getOrNull(queue.currentIndex)
    private fun Item.source() = PlaybackEngine.Source(
        id, requireNotNull(media.localConfiguration).uri, media.clippingConfiguration.startPositionMs,
        media.clippingConfiguration.endPositionMs.takeIf { it != C.TIME_END_OF_SOURCE },
    )

    /** The part of the state that holds the queue. Kept, because building it for 10,000 songs takes long. */
    private var queueState: State? = null
    private fun queueChanged() { queueState = null }

    private fun queueState(): State = queueState ?: State.Builder()
        .setAvailableCommands(COMMANDS)
        .setPlaylist(
            queue.items.map { item ->
                MediaItemData.Builder(item.id)
                    .setMediaItem(item.media)
                    .setDurationUs(item.durationMs?.let { it * 1000 } ?: C.TIME_UNSET)
                    .setIsSeekable(true)
                    .build()
            },
        ).build().also { queueState = it }

    private fun position(): Long {
        val a = anchor
        val moved = if (a.rate == 0f) 0 else ((SystemClock.elapsedRealtime() - a.atRealtimeMs) * a.rate).toLong()
        return (a.positionMs + moved).coerceIn(0, current()?.durationMs ?: Long.MAX_VALUE)
    }

    private fun fail(message: String) {
        engine.stop()
        loadedInEngine = false
        prepared = false
        status = Player.STATE_IDLE
        error = PlaybackException(message, null, PlaybackException.ERROR_CODE_DECODING_FAILED)
        focus.abandon()
        updateResources()
        invalidateState()
    }

    private fun pauseBecause(reason: Int) {
        playWhenReady = false
        playReason = reason
        suspended = false
        applyPause()
        invalidateState()
    }

    private fun applyPause() {
        engine.setPaused(!playWhenReady || suspended)
        updateResources()
    }

    @SuppressLint("WakelockTimeout") // Held only while audio is playing, for as long as the music lasts.
    private fun updateResources() {
        val active = playWhenReady && !suspended && (status == Player.STATE_READY || status == Player.STATE_BUFFERING)
        if (active) wakeLock.acquire() else if (wakeLock.isHeld) wakeLock.release()
    }

    private fun loadCurrent(positionMs: Long) {
        val item = current()
        if (item == null || !prepared) {
            anchor = PlaybackEngine.Anchor(positionMs, 0, 0f)
            return
        }
        if (playWhenReady && !focus.request()) playWhenReady = false
        loadedInEngine = false
        error = null
        status = Player.STATE_BUFFERING
        anchor = PlaybackEngine.Anchor(positionMs, 0, 0f)
        engine.load(item.source(), nextItem()?.source(), positionMs, !playWhenReady || suspended)
        updateResources()
    }

    private fun nextItem(): Item? = queue.nextIndex(auto = true)?.let(queue.items::get)
    private fun pushNext() { if (loadedInEngine) engine.setNext(engineEntry, nextItem()?.source()) }

    override fun getState(): State {
        return queueState().buildUpon()
            .setCurrentMediaItemIndex(queue.currentIndex.takeIf { it >= 0 } ?: C.INDEX_UNSET)
            .setPlaybackState(if (queue.items.isEmpty() && status != Player.STATE_IDLE) Player.STATE_ENDED else status)
            .setPlayWhenReady(playWhenReady, playReason)
            .setPlaybackSuppressionReason(
                if (suspended) Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
                else Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            )
            .setPlayerError(error)
            .setRepeatMode(
                when (queue.repeat) {
                    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
                    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
                    RepeatMode.ALL -> Player.REPEAT_MODE_ALL
                },
            )
            .setShuffleModeEnabled(queue.shuffled)
            .setPlaybackParameters(parameters)
            .setVolume(volume)
            .setAudioAttributes(ATTRIBUTES)
            .setContentPositionMs(::position)
            .apply {
                if (autoAdvanced) setPositionDiscontinuity(Player.DISCONTINUITY_REASON_AUTO_TRANSITION, 0)
                autoAdvanced = false
            }
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady && !focus.request()) return done()
        if (!playWhenReady) focus.abandon()
        this.playWhenReady = playWhenReady
        playReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
        suspended = false
        applyPause()
        return done()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        if (prepared) return done()
        prepared = true
        failures = 0
        if (current() == null) status = Player.STATE_ENDED else loadCurrent(position())
        return done()
    }

    override fun handleStop(): ListenableFuture<*> {
        val at = position()
        engine.stop()
        prepared = false
        loadedInEngine = false
        status = Player.STATE_IDLE
        anchor = PlaybackEngine.Anchor(at, 0, 0f)
        focus.abandon()
        updateResources()
        return done()
    }

    override fun handleRelease(): ListenableFuture<*> {
        status = Player.STATE_IDLE
        updateResources()
        focus.abandon()
        engine.release()
        return done()
    }

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        queue.set(mediaItems.map(::item), if (startIndex == C.INDEX_UNSET) 0 else startIndex)
        queueChanged()
        failures = 0
        if (queue.items.isEmpty()) clearPlayback() else loadCurrent(startPositionMs.orZero())
        return done()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        val wasEmpty = queue.items.isEmpty()
        queue.add(index, mediaItems.map(::item))
        queueChanged()
        if (wasEmpty) loadCurrent(0) else pushNext()
        return done()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        val removedCurrent = queue.remove(fromIndex, toIndex)
        queueChanged()
        when {
            queue.items.isEmpty() -> clearPlayback()
            removedCurrent -> loadCurrent(0)
            else -> pushNext()
        }
        return done()
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        queue.move(fromIndex, toIndex, newIndex)
        queueChanged()
        pushNext()
        return done()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        queue.repeat = when (repeatMode) {
            Player.REPEAT_MODE_ONE -> RepeatMode.ONE
            Player.REPEAT_MODE_ALL -> RepeatMode.ALL
            else -> RepeatMode.OFF
        }
        pushNext()
        return done()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        queue.setShuffled(shuffleModeEnabled)
        queueChanged()
        pushNext()
        return done()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        parameters = PlaybackParameters(
            playbackParameters.speed.coerceIn(0.25f, 4f), playbackParameters.pitch.coerceIn(0.25f, 4f),
        )
        engine.setSpeed(parameters.speed)
        engine.setPitch(parameters.pitch)
        return done()
    }

    override fun handleSetVolume(volume: Float, volumeOperationType: @C.VolumeOperationType Int): ListenableFuture<*> {
        this.volume = volume.coerceIn(0f, 1f)
        engine.setVolume(this.volume)
        return done()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        // Next and previous are resolved here, so that they always agree with the engine.
        val index = when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> queue.nextIndex(auto = false)
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> queue.previousIndex()
            Player.COMMAND_SEEK_TO_PREVIOUS ->
                if (position() > RESTART_THRESHOLD_MS) queue.currentIndex else queue.previousIndex() ?: queue.currentIndex
            else -> mediaItemIndex.takeIf { it != C.INDEX_UNSET }
        } ?: return done()
        if (index !in queue.items.indices) return done()
        val target = if (index == mediaItemIndex) positionMs.orZero() else 0
        if (index == queue.currentIndex && loadedInEngine) {
            anchor = PlaybackEngine.Anchor(target, 0, 0f)
            engine.seek(target)
        } else {
            queue.moveTo(index)
            failures = 0
            loadCurrent(target)
        }
        return done()
    }

    private fun clearPlayback() {
        engine.stop()
        loadedInEngine = false
        anchor = PlaybackEngine.Anchor(0, 0, 0f)
        if (prepared) status = Player.STATE_ENDED
        updateResources()
    }

    private fun item(media: MediaItem) = Item(nextId++, media, media.mediaMetadata.durationMs)
    private fun Long.orZero() = if (this == C.TIME_UNSET) 0 else this
    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    private companion object {
        const val RESTART_THRESHOLD_MS = 3000L
        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val COMMANDS: Player.Commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SET_SPEED_AND_PITCH,
            Player.COMMAND_SET_SHUFFLE_MODE, Player.COMMAND_SET_REPEAT_MODE, Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA, Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_GET_AUDIO_ATTRIBUTES, Player.COMMAND_GET_VOLUME,
            Player.COMMAND_SET_VOLUME,
        ).build()
    }
}
