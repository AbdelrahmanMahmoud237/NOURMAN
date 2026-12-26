// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture

/**
 * Plays what another phone plays, at the same moment. Its buttons only pass on what the user would like: the other phone decides, and then it
 * happens on both. Main thread only.
 */
@OptIn(UnstableApi::class)
internal class FollowPlayer(
    private val context: Context, engineOptions: Map<String, String>, private val host: PlaybackHost?, private val listener: Listener,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    interface Listener {
        fun onWish(wish: Wish)
        /** [phase], [lateMs] or the songs may have changed. */
        fun onProgress()
        /** Somebody wants to hear something else here. From then on this player does nothing but note in [wantsMusic] whether to play. */
        fun onOwnMusic(items: List<MediaItem>, index: Int, positionMs: Long)
        fun onEnough()
    }
    var wantsMusic = false; private set
    private var isOver = false

    private val handler = Handler(Looper.getMainLooper())
    private val outputs = host?.playerSettings?.outputs
    private var nextUid = 1L
    private var volume = 1f
    private var released = false
    /** Another app has the sound for a moment, for example a call. */
    private var suspended = false
    /** What was asked for and did not happen yet. Until then the screens show it as done. */
    private val open = ArrayList<SettableFuture<Void?>>()

    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nourman:together").apply { setReferenceCounted(false) }

    private val engine: PlaybackEngine = PlaybackEngine(context, object : PlaybackEngine.Listener {
        /** The first start after a load is what was asked for. Every other one follows by itself. */
        override fun onStarted(id: Long, entry: Long) {
            this@FollowPlayer.entry = entry
            if (asked == id) { asked = null; pushNext() } else follower.onMovedOn(id)
        }
        override fun onLoaded(id: Long, durationMs: Long?) {
            val part = follower.parts.find { it.uid == id } ?: return
            if (durationMs != null) part.durationMs = durationMs
            changed()
        }
        override fun onReady() = follower.onReady()
        override fun onAnchor(anchor: PlaybackEngine.Anchor) = Unit
        override fun onError(id: Long, message: String) { follower.onFailed(id) }
        override fun onQueueFinished() { entry = null; follower.onFinished() }
        override fun onFatal(message: String) { entry = null; follower.onStopped() }
    }, engineOptions) { host?.relocate(it) }

    private var entry: Long? = null
    private var asked: Long? = null
    private var following: Part? = null

    private fun Part.source() = requireNotNull(media).let {
        PlaybackEngine.Source(
            uid, requireNotNull(it.localConfiguration).uri, it.clippingConfiguration.startPositionMs,
            it.clippingConfiguration.endPositionMs.takeIf { end -> end != C.TIME_END_OF_SOURCE }, 0, it.mediaId,
        )
    }
    private fun pushNext() { entry?.let { if (asked == null) engine.setNext(it, following?.source()) } }

    private val instrument = object : Instrument {
        override val output: String get() = outputs?.first?.key ?: ""
        override val usualStartMs: Int get() = (outputs?.first?.place ?: Place.PHONE).usualDelayMs + 60
        override val trimMs: Int get() = outputs?.trimMs ?: 0
        override fun load(part: Part, next: Part?, positionMs: Long) {
            entry = null
            asked = part.uid
            following = next
            engine.load(part.source(), next?.source(), positionMs, paused = true)
        }
        override fun seek(positionMs: Long) { engine.setPaused(true); engine.seek(positionMs) }
        override fun setNext(next: Part?) { following = next; pushNext() }
        override fun start(at: Long) { outputs?.onPlaying(true); engine.startAt(at, follower::onStarted) }
        override fun pause() = engine.setPaused(true)
        override fun stop() { entry = null; asked = null; engine.stop() }
        override fun setSpeed(speed: Float, pitch: Float, pace: Double) {
            engine.setPitchCorrection(speed != 1f)
            engine.setPitch(pitch)
            engine.setSpeed(speed * pace)
        }
        override fun fade(to: Float, ms: Long) = if (ms == 0L) engine.setMix(to) else engine.fade(to, ms)
        override fun measure() = engine.measure { heard -> if (heard != null) { follower.onHeard(heard.id, heard.positionMs, heard.at); listener.onProgress() } }
    }

    private val follower: Follower = Follower(instrument, SystemClock::elapsedRealtimeNanos, ::changed)
    val phase get() = follower.phase
    val lateMs get() = follower.lateMs
    val current: Part? get() = follower.parts.getOrNull(follower.place)
    /** Entries of the other phone that it will play, but that are not here. */
    val missing: List<Long> get() = follower.parts.drop(follower.place.coerceAtLeast(0)).filter { !it.isHere }.map { it.key }.distinct()

    private val focus = AudioFocus(context, object : AudioFocus.Callback {
        override fun onFocusLost() { suspended = false; follower.leave(); changed() }
        override fun onFocusSuspended() { suspended = true; follower.leave(); changed() }
        override fun onFocusRestored() { if (suspended) { suspended = false; follower.comeBack(); changed() } }
        // Only this phone falls silent when somebody pulls out its headphones.
        override fun onBecomingNoisy() { if (outputs?.survivesLoss != true) onFocusLost() }
    })

    private val ticks = object : Runnable {
        override fun run() {
            follower.tick()
            handler.postDelayed(this, if (follower.phase == Phase.IN_STEP) CALM_TICK_MS else TICK_MS)
        }
    }

    private val ejection = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val volume = intent.data?.lastPathSegment ?: return
            if (follower.parts.none { engine.reads(it.uid, volume) }) return
            engine.stop()
            follower.parts.filter { it.isHere && engine.reads(it.uid, volume) }.forEach { follower.onFailed(it.uid) }
            follower.onStopped()
        }
    }

    init {
        ContextCompat.registerReceiver(
            context, ejection, IntentFilter(Intent.ACTION_MEDIA_EJECT).apply { addDataScheme("file") }, ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    fun apply(sound: Sound) = engine.adjust(sound)

    /** What the other phone plays now and next. A song without an address is not on this phone. */
    fun program(songs: List<Pair<Long, MediaItem>>) {
        if (released) return
        follower.program(songs.map { (key, media) -> Part(nextUid++, key, media.localConfiguration != null, media.mediaMetadata.durationMs, media) })
        listener.onProgress()
    }

    /** What the other phone says about its music, in the time of this phone. */
    fun beat(beat: Beat) {
        if (released) return
        val turned = follower.lead?.round != beat.round
        if (beat.playing && !follower.away && !focus.request()) follower.leave()
        follower.beat(beat)
        if (turned) settle()
        if (!beat.playing && !follower.away) focus.abandon()
        update()
        listener.onProgress()
    }

    private fun changed() { if (!released) { update(); invalidateState(); listener.onProgress() } }

    @SuppressLint("WakelockTimeout") // Held only while the other phone plays, for as long as the music lasts.
    private fun update() {
        val active = follower.lead?.playing == true && !follower.away
        if (active == wakeLock.isHeld) return
        handler.removeCallbacks(ticks)
        if (active) { wakeLock.acquire(); handler.post(ticks) } else { wakeLock.release(); outputs?.onPlaying(false) }
    }

    /** What was asked for has happened, or never will. */
    private fun settle() { open.toList().also { open.clear() }.forEach { it.set(null) } }

    private fun wish(wish: Wish): ListenableFuture<*> {
        if (isOver) return done()
        val answer = SettableFuture.create<Void?>()
        open += answer
        handler.postDelayed({ if (open.remove(answer)) answer.set(null) }, ANSWER_MS)
        listener.onWish(wish)
        return answer
    }

    private fun positionMs(): Long {
        val part = current ?: return 0
        val beat = follower.lead ?: return 0
        val length = part.durationMs ?: Long.MAX_VALUE
        // One of the two phones is in the next song already.
        if (beat.key != part.key) return if (follower.parts.indexOfFirst { it.key == beat.key } > follower.place && length != Long.MAX_VALUE) length else 0
        return follower.leadAt(SystemClock.elapsedRealtimeNanos()).toLong().coerceIn(0, length)
    }

    override fun getState(): State {
        val beat = follower.lead
        val parts = follower.parts.takeIf { follower.place >= 0 }.orEmpty()
        return State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlaylist(
                parts.map {
                    MediaItemData.Builder(it.uid).setMediaItem(it.media ?: MediaItem.EMPTY)
                        .setDurationUs(it.durationMs?.let { ms -> ms * 1000 } ?: C.TIME_UNSET).setIsSeekable(true).build()
                },
            )
            .setCurrentMediaItemIndex(if (parts.isEmpty()) C.INDEX_UNSET else follower.place)
            .setPlaybackState(if (parts.isEmpty()) Player.STATE_IDLE else Player.STATE_READY)
            .setPlayWhenReady(
                beat?.playing == true && (suspended || !follower.away),
                if (follower.away) Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS else Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE,
            )
            .setPlaybackSuppressionReason(
                if (suspended) Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS else Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            )
            .setPlaybackParameters(beat?.let { PlaybackParameters(it.speed, it.pitch) } ?: PlaybackParameters.DEFAULT)
            .setVolume(volume)
            .setAudioAttributes(MpvPlayer.ATTRIBUTES)
            .setContentPositionMs(::positionMs)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (isOver) { wantsMusic = playWhenReady; return done() }
        if (!playWhenReady || !follower.away) return wish(if (playWhenReady) Wish.Play else Wish.Pause)
        // Only this phone was silent.
        if (follower.lead?.playing != true) { follower.comeBack(); return wish(Wish.Play) }
        if (focus.request()) { suspended = false; follower.comeBack() }
        update()
        return done()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val part = follower.parts.getOrNull(mediaItemIndex)
        return when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> wish(Wish.Next)
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> wish(Wish.Previous)
            else -> when {
                part == null -> done()
                mediaItemIndex == follower.place -> wish(Wish.Seek(part.key, if (positionMs == C.TIME_UNSET) 0 else positionMs))
                else -> wish(Wish.Go(part.key))
            }
        }
    }

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        isOver = true
        listener.onOwnMusic(mediaItems, startIndex, startPositionMs)
        return done()
    }

    // The queue is that of the other phone. Only names and covers may change here.
    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>) = done()
    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int) = done()
    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) = done()
    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        follower.parts.subList(fromIndex, toIndex).zip(mediaItems).forEach { (part, media) -> if (part.media?.mediaId == media.mediaId) part.media = media }
        return done()
    }

    override fun handlePrepare() = done()
    override fun handleStop(): ListenableFuture<*> { listener.onEnough(); return done() }

    override fun handleSetVolume(volume: Float, volumeOperationType: @C.VolumeOperationType Int): ListenableFuture<*> {
        this.volume = volume.coerceIn(0f, 1f)
        engine.setVolume(this.volume)
        return done()
    }

    override fun handleRelease(): ListenableFuture<*> {
        released = true
        settle()
        handler.removeCallbacksAndMessages(null)
        context.unregisterReceiver(ejection)
        focus.abandon()
        if (wakeLock.isHeld) { wakeLock.release(); outputs?.onPlaying(false) }
        engine.release()
        return done()
    }

    /** What mpv says. For tests. */
    internal fun engineProperty(name: String) = engine.property(name)

    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    private companion object {
        const val TICK_MS = 100L
        const val CALM_TICK_MS = 250L
        /** Longer than any answer takes. Then the screen shows again how it is. */
        const val ANSWER_MS = 1500L
        val COMMANDS: Player.Commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA, Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_GET_AUDIO_ATTRIBUTES, Player.COMMAND_GET_VOLUME,
            Player.COMMAND_SET_VOLUME,
        ).build()
    }
}
