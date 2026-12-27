// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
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
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Presents [PlaybackEngine] as a Media3 player. Main thread only.
 *
 * Songs follow each other without a gap inside one engine. To mix them, a second engine starts the next song while the
 * first one still plays, and the two change roles. If the second one is not ready in time, nothing is lost: the change
 * is then without a gap as usual.
 */
@OptIn(UnstableApi::class)
class MpvPlayer internal constructor(
    private val context: Context, private val engineOptions: Map<String, String>,
    private val host: PlaybackHost? = context.applicationContext as? PlaybackHost,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    constructor(context: Context) : this(context, emptyMap())

    private class Item(val id: Long, var media: MediaItem, var durationMs: Long? = null) {
        val facts by lazy(LazyThreadSafetyMode.NONE) { ShuffleFacts.unpack(media.requestMetadata.extras?.getLong(EXTRA_FACTS) ?: 0) }
    }

    private sealed interface Mix {
        /** The spare engine gets [item] ready. */
        class Coming(val item: Item) : Mix
        /** The spare engine plays the end of the song before. */
        data object Going : Mix
    }

    private val handler = Handler(Looper.getMainLooper())
    private val queue = PlayQueue<Item>()
    private var nextId = 1L
    private var prepared = false
    private var status = Player.STATE_IDLE
    private var playWhenReady = false
    private var playReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
    private var suspended = false
    private var error: PlaybackException? = null
    private var failures = 0
    /** The first of the songs that failed in a row. */
    private var firstFailed = 0L
    private var parameters = PlaybackParameters.DEFAULT
    private var volume = 1f
    private var autoAdvanced = false
    private var sound = Sound()
    private var soundIsKnown = false
    private var mix: Mix? = null
    private val timeToMix = Runnable { startMix() }
    private val mixIsOver = Runnable { cancelMix() }

    private val wakeLock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nourman:playback").apply { setReferenceCounted(false) }

    private val outputs = host?.playerSettings?.outputs

    private val focus = AudioFocus(context, object : AudioFocus.Callback {
        override fun onFocusLost() = pauseBecause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
        override fun onFocusSuspended() { suspended = true; applyPause(); invalidateState() }
        override fun onFocusRestored() { suspended = false; applyPause(); invalidateState() }
        override fun onBecomingNoisy() {
            // With several outputs the others go on. If none is left, it is told separately.
            if (outputs?.survivesLoss != true) pauseBecause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        }
    })

    /**
     * A memory card is about to go. Android ends apps that keep a file on it open, so everything there is closed first.
     * The place in the song stays, for when the card is back.
     */
    private val ejection = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { onEject(intent.data?.lastPathSegment ?: return) }
    }

    internal fun onEject(volume: String) {
        val coming = (mix as? Mix.Coming)?.item
        when {
            current()?.let { active.engine.reads(it.id, volume) } == true -> {
                pauseBecause(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                handleStop()
                invalidateState()
            }
            coming != null && spare?.engine?.reads(coming.id, volume) == true || nextItem()?.let { active.engine.reads(it.id, volume) } == true -> {
                cancelMix()
                if (active.loaded) active.engine.setNext(active.entry, null)
                handler.postDelayed({ pushNext() }, EJECT_MS)
            }
            // The end of the song before.
            queue.items.any { spare?.engine?.reads(it.id, volume) == true } -> cancelMix()
        }
    }

    /** An engine and what it plays. */
    private inner class Deck : PlaybackEngine.Listener {
        val engine = PlaybackEngine(context, this, engineOptions, ::relocate)
        /** False until the engine started what it was told to load. */
        var loaded = false
        var entry = 0L
        var anchor = PlaybackEngine.Anchor(0, 0, 0f)
        /** As the engine measured it, which is more exact than what the library knows. */
        var durationMs: Long? = null

        fun positionMs(): Long {
            val moved = if (anchor.rate == 0f) 0 else ((SystemClock.elapsedRealtime() - anchor.atRealtimeMs) * anchor.rate).toLong()
            return anchor.positionMs + moved
        }

        override fun onStarted(id: Long, entry: Long) {
            val index = queue.items.indexOfFirst { it.id == id }
            if (index < 0) return
            this.entry = entry
            durationMs = null
            if (this !== active) { loaded = true; return }
            if (loaded) {
                autoAdvanced = true
                current()?.let { remember(it, null) }
                anchor = PlaybackEngine.Anchor(queue.items[index].beginMs(), 0, 0f)
            } else {
                status = Player.STATE_BUFFERING
            }
            loaded = true
            queue.moveTo(index)
            pushNext()
            invalidateState()
        }

        override fun onLoaded(id: Long, durationMs: Long?) {
            this.durationMs = durationMs
            val item = queue.items.firstOrNull { it.id == id } ?: return
            // A length from the library is close enough. Changing it would resend the whole queue to every controller.
            val known = item.durationMs
            if (durationMs != null && (known == null || abs(known - durationMs) > 1000)) {
                item.durationMs = durationMs
                queueChanged()
            }
            if (this === active) invalidateState()
        }

        override fun onReady() {
            if (this !== active) return swap()
            failures = 0
            status = Player.STATE_READY
            planMix()
            invalidateState()
        }

        override fun onAnchor(anchor: PlaybackEngine.Anchor) {
            this.anchor = anchor
            if (this !== active) return
            planMix()
            invalidateState()
        }

        override fun onError(id: Long, message: String) {
            // Without a mix the next song starts the usual way, which also deals with files that do not play.
            if (this !== active) { if (mix is Mix.Coming) { cancelMix(); pushNext() }; return }
            if (failures++ == 0) firstFailed = id
            lastFailure = message
            // mpv moves on to the next track by itself. Stop once nothing in the queue plays.
            if (failures >= queue.items.size) return fail(message)
            // So many in a row means that the storage is gone, not the songs. Wait where it began instead of running through the whole queue.
            if (failures >= MAX_FAILURES) {
                queue.items.indexOfFirst { it.id == firstFailed }.takeIf { it >= 0 }?.let(queue::moveTo)
                anchor = PlaybackEngine.Anchor(current()?.beginMs() ?: 0, 0, 0f)
                fail(message)
            }
        }

        override fun onQueueFinished() {
            if (this !== active) { if (mix == Mix.Going) cancelMix(); return }
            if (status == Player.STATE_IDLE) return
            // The track ended before its successor was queued, or the other engine is about to take over.
            if (nextItem() != null) return
            loaded = false
            if (failures > 0) return fail(lastFailure)
            current()?.let { remember(it, null) }
            anchor = PlaybackEngine.Anchor(current()?.durationMs ?: position(), 0, 0f)
            if (sleep == Sleep.AfterThisSong) return sleepNow()
            status = Player.STATE_ENDED
            focus.abandon()
            updateResources()
            invalidateState()
        }

        override fun onFatal(message: String) = if (this === active) fail(message) else cancelMix()
    }

    private var active = Deck()
    /** Exists only while songs are mixed, because it takes memory. */
    private var spare: Deck? = null

    private var lastFailure = ""

    init {
        ContextCompat.registerReceiver(
            context, ejection, IntentFilter(Intent.ACTION_MEDIA_EJECT).apply { addDataScheme("file") }, ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        outputs?.onAllGone = { pauseBecause(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) }
    }

    /** What mpv says about the engine that is heard as the current one, and about the other. For tests. */
    internal fun engineProperty(name: String, ofSpare: Boolean = false) = (if (ofSpare) spare else active)?.engine?.property(name)

    /** Asks mpv for the exact position again. */
    internal fun resync() = active.engine.requestAnchor()

    private fun relocate(mediaId: String): Uri? = host?.relocate(mediaId)

    private fun current(): Item? = queue.items.getOrNull(queue.currentIndex)
    private fun Item.source() = PlaybackEngine.Source(
        id, requireNotNull(media.localConfiguration).uri, media.clippingConfiguration.startPositionMs,
        media.clippingConfiguration.endPositionMs.takeIf { it != C.TIME_END_OF_SOURCE }, beginMs(), media.mediaId,
    )

    // Where long recordings were left.

    /** Called when a long recording is left at a position worth keeping, or with 0 when it was heard to the end. */
    var onRemember: ((mediaId: String, positionMs: Long) -> Unit)? = null
    /** What was left in this process. It is newer than what the queue entries say. */
    private val left = HashMap<String, Long>()

    private fun Item.isLong() = sound.continueLong && (durationMs ?: 0) >= LONG_MS
    private fun Item.beginMs(): Long =
        if (!isLong()) 0 else left[media.mediaId] ?: media.requestMetadata.extras?.getLong(EXTRA_LEFT_AT) ?: 0

    /** [positionMs] is null when the item was played to its end. */
    private fun remember(item: Item, positionMs: Long?) {
        if (!item.isLong()) return
        val at = positionMs?.takeIf { it > 30_000 && it < item.durationMs!! - 60_000 } ?: 0
        if (left.put(item.media.mediaId, at) != at) onRemember?.invoke(item.media.mediaId, at)
    }

    private fun rememberCurrent() { if (active.loaded) current()?.let { remember(it, position()) } }

    // Playing together with other phones. See [Ensemble].

    /** True while other phones follow this one. They change songs by themselves and could not mix them at the same moment. */
    internal var leads = false
        set(value) {
            if (field == value) return
            field = value
            val coming = mix is Mix.Coming
            if (value) cancelMix()
            if (coming) pushNext()
            planMix()
        }

    /** The entry that plays and those that follow by themselves, at most [count], each with a number that stays the same. */
    internal fun upcoming(count: Int): List<Pair<Long, MediaItem>> =
        (if (sleep == Sleep.AfterThisSong) queue.ahead(1) else queue.ahead(count)).map { it.id to it.media }

    internal val currentKey: Long? get() = current()?.id
    internal fun indexOf(key: Long): Int = queue.items.indexOfFirst { it.id == key }

    /** What is heard of the current entry right now. Null if that is not certain. */
    internal fun measure(done: (PlaybackEngine.Heard?) -> Unit) {
        if (!active.loaded) return done(null)
        active.engine.measure { heard -> done(heard?.takeIf { it.id == current()?.id }) }
    }

    // Mixing.

    /** How long [from] and [to] play together. */
    private fun mixMs(from: Item, to: Item): Long {
        if (sound.crossfade == 0 || from === to || leads) return 0
        val albums = from.media.mediaMetadata.albumTitle to to.media.mediaMetadata.albumTitle
        val sameFile = from.media.localConfiguration?.uri == to.media.localConfiguration?.uri
        if (sound.keepAlbums && !queue.shuffled && (sameFile || albums.first != null && albums.first.toString() == albums.second.toString())) return 0
        val shorter = minOf(active.durationMs ?: from.durationMs ?: return 0, to.durationMs ?: Long.MAX_VALUE)
        return minOf(sound.crossfade * 1000L, shorter / 3)
    }

    private fun remainingMs(): Long? =
        (active.durationMs ?: current()?.durationMs)?.let { ((it - active.positionMs()) / parameters.speed).toLong() }

    /** Looks again when the next mix has to start. Called whenever anything it depends on changes. */
    private fun planMix() {
        handler.removeCallbacks(timeToMix)
        if (mix != null || fadingToSleep || status != Player.STATE_READY || !playWhenReady || suspended || active.anchor.rate == 0f) return
        val length = mixMs(current() ?: return, nextItem() ?: return)
        if (length > 0) handler.postDelayed(timeToMix, ((remainingMs() ?: return) - length - GET_READY_MS).coerceAtLeast(0))
    }

    private fun startMix() {
        val next = nextItem() ?: return
        // Too close to the end, for example after a jump. The change without a gap takes over.
        if (mix != null || (remainingMs() ?: 0) < 2 * GET_READY_MS) return
        val deck = spare ?: Deck().also { spare = it; it.engine.adjust() }
        mix = Mix.Coming(next)
        active.engine.setNext(active.entry, null)
        deck.loaded = false
        deck.anchor = PlaybackEngine.Anchor(next.beginMs(), 0, 0f)
        deck.engine.setMix(0f)
        deck.engine.load(next.source(), null, next.beginMs(), paused = false)
    }

    /** The next song is heard from now on: it becomes the current one while the other fades out. */
    private fun swap() {
        val coming = mix as? Mix.Coming ?: return
        val index = queue.items.indexOfFirst { it === coming.item }
        if (index < 0) return cancelMix()
        val old = active
        val overlap = (remainingMs() ?: 0).coerceIn(0, sound.crossfade * 1000L)
        current()?.let { remember(it, null) }
        active = spare!!
        spare = old
        mix = Mix.Going
        active.engine.fade(1f, overlap)
        old.engine.fade(0f, overlap)
        handler.postDelayed(mixIsOver, overlap + 500)
        queue.moveTo(index)
        autoAdvanced = true
        failures = 0
        status = Player.STATE_READY
        pushNext()
        invalidateState()
    }

    /** Leaves only the current song playing. After that [pushNext] has to say again what follows. */
    private fun cancelMix() {
        handler.removeCallbacks(timeToMix)
        handler.removeCallbacks(mixIsOver)
        val was = mix ?: return
        mix = null
        spare?.engine?.stop()
        spare?.loaded = false
        if (was == Mix.Going) { active.engine.setMix(1f); planMix() }
    }

    private fun PlaybackEngine.adjust() {
        setVolume(volume)
        setSpeed(parameters.speed)
        setPitch(parameters.pitch)
        adjust(sound)
    }

    fun apply(sound: Sound) {
        val old = this.sound
        if (sound == old) return
        this.sound = sound
        parameters = PlaybackParameters(sound.speed / 100f, 2.0.pow(sound.pitch / 12.0).toFloat())
        queue.weight = System.currentTimeMillis().let { now -> { it.facts.weight(sound.shuffle, now) } }
        queue.feel = if (sound.shuffle == ShuffleStyle.SMOOTH) { item -> item.facts.feel } else null
        // The first call only brings the settings of last time, which the queue follows already.
        if (soundIsKnown && sound.shuffle != old.shuffle && queue.shuffled) { queue.reshuffleRest(); queueChanged(); pushNext() }
        soundIsKnown = true
        for (deck in listOfNotNull(active, spare)) deck.engine.adjust()
        if (sound.crossfade == 0 && old.crossfade != 0) {
            val coming = mix is Mix.Coming
            cancelMix()
            spare?.engine?.release()
            spare = null
            if (coming) pushNext()
        }
        planMix()
        invalidateState()
    }

    // Sleeping.

    var onSlept: (() -> Unit)? = null
    /** Another app or device changed the speed in percent or the pitch in half tones. */
    var onParameters: ((speed: Int, pitch: Int) -> Unit)? = null
    private var fadingToSleep = false
    private val fallAsleep = Runnable {
        val at = (sleep as? Sleep.At)?.atMs ?: return@Runnable
        val left = at - SystemClock.elapsedRealtime()
        when {
            left <= 0 -> sleepNow()
            !isPlayingNow() -> planSleep(left)
            else -> {
                if (mix is Mix.Coming) { cancelMix(); pushNext() }
                fadingToSleep = true
                active.engine.fade(0f, left)
                planSleep(left)
            }
        }
    }
    var sleep: Sleep? = null
        set(value) {
            if (field == value) return
            field = value
            handler.removeCallbacks(fallAsleep)
            wakeUp()
            if (value is Sleep.At) planSleep((value.atMs - SystemClock.elapsedRealtime() - SLEEP_FADE_MS).coerceAtLeast(0))
            pushNext()
            planMix()
        }

    private fun planSleep(delayMs: Long) { handler.postDelayed(fallAsleep, delayMs) }
    private fun isPlayingNow() = playWhenReady && !suspended && status == Player.STATE_READY
    private fun wakeUp() { if (fadingToSleep) { fadingToSleep = false; active.engine.setMix(1f) } }

    /** Pauses. After a whole song the next one waits at its beginning. */
    private fun sleepNow() {
        val songEnded = sleep == Sleep.AfterThisSong
        sleep = null
        playWhenReady = false
        playReason = Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
        focus.abandon()
        applyPause()
        if (songEnded) {
            queue.nextIndex(auto = true)?.let(queue::moveTo)
            loadCurrent(current()?.beginMs() ?: 0)
        }
        onSlept?.invoke()
        invalidateState()
    }

    // Saving and bringing back the queue.

    /** [order] is as in [PlayQueue.originalOrder]. */
    internal class Snapshot(val mediaIds: List<String>, val order: IntArray?, val index: Int, val positionMs: Long, val repeat: RepeatMode)

    internal fun snapshot() = Snapshot(queue.items.map { it.media.mediaId }, queue.originalOrder(), queue.currentIndex, place().second, queue.repeat)
    /** Where to go on another time. A song that was heard to its end begins again: from its very end nothing can be played. */
    internal fun place(): Pair<Int, Long> = queue.currentIndex to if (status == Player.STATE_ENDED) 0 else position()

    /** Shows a saved queue. Nothing is loaded before the user plays it. Does nothing if there is a queue already. */
    internal fun restore(items: List<MediaItem>, order: IntArray?, index: Int, positionMs: Long, repeat: RepeatMode) {
        if (queue.items.isNotEmpty() || items.isEmpty()) return
        queue.repeat = repeat
        queue.restore(items.map(::item), order, index)
        queueChanged()
        loadCurrent(positionMs)
        pushNext()
        invalidateState()
    }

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

    private fun position(): Long = active.positionMs().coerceIn(0, current()?.durationMs ?: Long.MAX_VALUE)

    private fun fail(message: String) {
        cancelMix()
        active.engine.stop()
        active.loaded = false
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
        val paused = !playWhenReady || suspended
        if (paused) {
            rememberCurrent()
            val coming = mix is Mix.Coming
            cancelMix()
            if (coming) pushNext()
            if (!playWhenReady) wakeUp()
        }
        if (!paused) outputs?.onPlaying(true)
        active.engine.setPaused(paused)
        updateResources()
        planMix()
    }

    @SuppressLint("WakelockTimeout") // Held only while audio is playing, for as long as the music lasts.
    private fun updateResources() {
        val active = playWhenReady && !suspended && (status == Player.STATE_READY || status == Player.STATE_BUFFERING)
        if (!active && wakeLock.isHeld) outputs?.onPlaying(false)
        if (active) wakeLock.acquire() else if (wakeLock.isHeld) wakeLock.release()
    }

    private fun loadCurrent(positionMs: Long) {
        cancelMix()
        val item = current()
        if (item == null || !prepared) {
            active.anchor = PlaybackEngine.Anchor(positionMs, 0, 0f)
            return
        }
        if (playWhenReady && !focus.request()) playWhenReady = false
        active.loaded = false
        error = null
        status = Player.STATE_BUFFERING
        active.anchor = PlaybackEngine.Anchor(positionMs, 0, 0f)
        if (playWhenReady && !suspended) outputs?.onPlaying(true)
        active.engine.load(item.source(), nextItem()?.source(), positionMs, !playWhenReady || suspended)
        updateResources()
    }

    /** What follows by itself. Nothing does when the music is to stop after this song. */
    private fun nextItem(): Item? = if (sleep == Sleep.AfterThisSong) null else queue.nextIndex(auto = true)?.let(queue.items::get)

    private fun pushNext() {
        if (!active.loaded) return
        val next = nextItem()
        (mix as? Mix.Coming)?.let { if (it.item === next) return; cancelMix() }
        active.engine.setNext(active.entry, next?.source())
        planMix()
    }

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
        rememberCurrent()
        cancelMix()
        active.engine.stop()
        prepared = false
        active.loaded = false
        status = Player.STATE_IDLE
        active.anchor = PlaybackEngine.Anchor(at, 0, 0f)
        focus.abandon()
        updateResources()
        return done()
    }

    override fun handleRelease(): ListenableFuture<*> {
        context.unregisterReceiver(ejection)
        outputs?.onAllGone = null
        rememberCurrent()
        status = Player.STATE_IDLE
        updateResources()
        focus.abandon()
        handler.removeCallbacksAndMessages(null)
        active.engine.release()
        spare?.engine?.release()
        return done()
    }

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        rememberCurrent()
        queue.set(mediaItems.map(::item), if (startIndex == C.INDEX_UNSET) 0 else startIndex)
        queueChanged()
        failures = 0
        if (queue.items.isEmpty()) clearPlayback() else loadCurrent(startPositionMs.orBegin())
        return done()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        val wasEmpty = queue.items.isEmpty()
        queue.add(index, mediaItems.map(::item))
        queueChanged()
        if (wasEmpty) loadCurrent(C.TIME_UNSET.orBegin()) else pushNext()
        return done()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        if (queue.currentIndex in fromIndex until toIndex) rememberCurrent()
        val removedCurrent = queue.remove(fromIndex, toIndex)
        queueChanged()
        when {
            queue.items.isEmpty() -> clearPlayback()
            removedCurrent -> loadCurrent(C.TIME_UNSET.orBegin())
            else -> pushNext()
        }
        return done()
    }

    /** The same songs with other names or covers do not disturb what plays. */
    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<MediaItem>): ListenableFuture<*> {
        val old = queue.items.subList(fromIndex, toIndex)
        if (old.map { it.media.mediaId } != mediaItems.map { it.mediaId }) return super.handleReplaceMediaItems(fromIndex, toIndex, mediaItems)
        old.forEachIndexed { i, item -> item.media = mediaItems[i] }
        queueChanged()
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
        onParameters?.invoke((parameters.speed * 100).roundToInt(), (12 * log2(parameters.pitch)).roundToInt())
        for (deck in listOfNotNull(active, spare)) { deck.engine.setSpeed(parameters.speed); deck.engine.setPitch(parameters.pitch) }
        planMix()
        return done()
    }

    override fun handleSetVolume(volume: Float, volumeOperationType: @C.VolumeOperationType Int): ListenableFuture<*> {
        this.volume = volume.coerceIn(0f, 1f)
        for (deck in listOfNotNull(active, spare)) deck.engine.setVolume(this.volume)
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
        val target = if (index == mediaItemIndex) positionMs else C.TIME_UNSET
        if (index == queue.currentIndex && active.loaded) {
            val coming = mix is Mix.Coming
            if (coming) cancelMix()
            active.anchor = PlaybackEngine.Anchor(target.orZero(), 0, 0f)
            active.engine.seek(target.orZero())
            if (coming) pushNext()
        } else {
            rememberCurrent()
            queue.moveTo(index)
            failures = 0
            loadCurrent(target.orBegin())
        }
        return done()
    }

    private fun clearPlayback() {
        cancelMix()
        active.engine.stop()
        active.loaded = false
        active.anchor = PlaybackEngine.Anchor(0, 0, 0f)
        if (prepared) status = Player.STATE_ENDED
        updateResources()
    }

    private fun item(media: MediaItem) = Item(nextId++, media, media.mediaMetadata.durationMs)
    private fun Long.orZero() = if (this == C.TIME_UNSET) 0 else this
    /** Where the current item begins if nobody said where. */
    private fun Long.orBegin() = if (this == C.TIME_UNSET) current()?.beginMs() ?: 0 else this
    private fun done(): ListenableFuture<*> = Futures.immediateVoidFuture()

    companion object {
        /** Keys in the extras of a queue entry's request: packed [ShuffleFacts], and where a long recording was left. */
        const val EXTRA_FACTS = "facts"
        const val EXTRA_LEFT_AT = "left_at"
        /** From this length on, a recording is one that people listen to in parts. */
        const val LONG_MS = 15 * 60_000L

        private const val MAX_FAILURES = 20
        /** Until then a card that is taken out is gone. */
        private const val EJECT_MS = 3000L
        private const val RESTART_THRESHOLD_MS = 3000L
        /** The time an engine gets to open a file and make its first sound. */
        private const val GET_READY_MS = 300L
        private const val SLEEP_FADE_MS = 10_000L
        internal val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        private val COMMANDS: Player.Commands = Player.Commands.Builder().addAll(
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
