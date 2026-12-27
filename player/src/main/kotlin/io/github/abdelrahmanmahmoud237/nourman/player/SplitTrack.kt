// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRouting
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.roundToInt

/** A device that sound is to be sent to. */
internal class Target(val key: String, val place: Place, val device: AudioDeviceInfo)

/**
 * The audio output of mpv, which makes it by itself: native/patches says how. Nobody else calls the constructor.
 *
 * With one output it hands everything on as it is. With more of them it is the first output of a [Split]. Changing between the two
 * does not interrupt the music. It also corrects how AudioTrack ends a write that is interrupted: by a pause, the rest follows later;
 * by a jump, nothing of it is played.
 */
internal class SplitTrack(private val attributes: AudioAttributes, private val format: AudioFormat, private val bufferBytes: Int, mode: Int, session: Int) :
    AudioTrack(attributes, format, bufferBytes, mode, session) {

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val frameBytes = format.channelCount * when (format.encoding) {
        AudioFormat.ENCODING_PCM_FLOAT -> 4
        AudioFormat.ENCODING_PCM_8BIT -> 1
        else -> 2
    }
    private val canSplit = format.encoding.let { it == AudioFormat.ENCODING_PCM_FLOAT || it == AudioFormat.ENCODING_PCM_16BIT || it == AudioFormat.ENCODING_PCM_8BIT }

    /** Counts how often everything was thrown away. */
    private var era = 0
    private var writing = false
    /** Somebody waits for the end of a write. mpv begins the next one sooner than another thread can wake up, so it has to be held up for that. */
    private var asked = false
    /** Frames that went straight to this track since then. */
    private var passed = 0L
    @Volatile private var split: Split? = null
    @Volatile private var followed: List<Target> = emptyList()
    private var released = false
    /** mpv only stops a track to get rid of it. Its thread may still come with one more piece then, and nobody will ever play that. */
    @Volatile private var over = false
    private val here = Here()
    private val outputs = Outputs.current
    private val routed = AudioRouting.OnRoutingChangedListener { outputs?.onRouted(this, it.routedDevice?.id) }
    private val following = Any()

    init {
        if (state == STATE_INITIALIZED && outputs != null) {
            addOnRoutingChangedListener(routed, Handler(Looper.getMainLooper()))
            outputs.tracks += this
            follow()
        }
    }

    // Which outputs there are.

    /** Lets the music come out where the user wants it now. */
    fun follow(): Unit = synchronized(following) {
        val plan = outputs?.plan ?: return
        if (released || over || plan === followed || state != STATE_INITIALIZED) return
        if (plan.size > 1 && canSplit) {
            if (!spread(plan)) return
        } else {
            split?.run { keys.drop(1).forEach(::remove) }
            val only = plan.firstOrNull()
            if (only?.device?.id != preferredDevice?.id) { setPreferredDevice(only?.device); split?.moved() }
            here.target = only
            split?.look()
        }
        followed = plan
    }

    private fun spread(plan: List<Target>): Boolean {
        val running = split
        // Best where it plays already. If all others are taken, one of them ends and this track takes its place.
        val now = here.target?.key.takeIf { running != null }
        val main = plan.find { it.key == now } ?: plan.find { it.device.id == routedDevice?.id && it.key !in running?.keys.orEmpty().drop(1) }
            ?: plan.find { it.key !in running?.keys.orEmpty() } ?: plan.first()
        val others = plan - main
        val split = running ?: Split(here, sampleRate, channelCount, bufferSizeInFrames, Learning(), prepare = {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        })
        if (running == null && !handOver(split)) return false
        split.keys.drop(1).filter { key -> others.none { it.key == key } }.forEach(split::remove)
        // Naming the device interrupts a track that plays, so that is left out where the system chose the same one.
        if (routedDevice?.id != main.device.id) setPreferredDevice(main.device)
        if (here.target?.key != main.key) { here.target = main; if (running != null) split.moved() }
        for (other in others) if (other.key !in split.keys) add(split, other, fast = false)
        split.look()
        return true
    }

    /**
     * From now on everything goes through the [split]. False if something waits in a paused track, because that can only go on there. Then
     * [follow] is called again when it plays.
     */
    private fun handOver(split: Split): Boolean = lock.withLock {
        asked = true
        try { while (writing) changed.await() } finally { asked = false; changed.signalAll() }
        val plays = playState == PLAYSTATE_PLAYING
        if (passed > 0 && !plays) return false
        // Nobody starts a track again that plays already, even if nothing was written yet.
        if (plays) split.takeOver(passed)
        this.split = split
        return true
    }

    private fun add(split: Split, target: Target, fast: Boolean) {
        val sink = try { Far(target, fast) } catch (e: Exception) { // no more tracks, or a format that this device does not take
            Log.w(TAG, "No track for ${target.place}: ${e.javaClass.simpleName}")
            outputs?.tuning?.onLost(target.key, refused = true)
            return
        }
        split.add(sink)
    }

    /** Some phones send a track to another device only if it is one of the quick ones. That is tried before an output is given up. */
    private inner class Learning : Tuning by outputs!!.tuning {
        private val tried = HashSet<String>()
        override fun onLost(key: String, refused: Boolean) {
            val target = followed.find { it.key == key }
            if (!refused || target == null || !tried.add(key)) return outputs!!.tuning.onLost(key, refused)
            outputs!!.later {
                synchronized(following) {
                    val running = split
                    if (released || running == null || target !in followed) return@synchronized
                    // Something else was connected, and the system sent the first track there.
                    if (key == here.key) { setPreferredDevice(target.device); running.moved() } else add(running, target, fast = true)
                }
            }
        }
    }

    fun look() { split?.look() }
    override fun toString() = split?.toString() ?: "one output"

    // What mpv calls.

    override fun write(audioData: ByteBuffer, sizeInBytes: Int, writeMode: Int): Int {
        // mpv has nothing to play and would ask again at once.
        if (sizeInBytes <= 0) { Thread.sleep(IDLE_MS); return 0 }
        val mine = lock.withLock { if (over) return 0 else era }
        var done = 0
        while (done < sizeInBytes) {
            split?.let {
                val went = it.write(samples(audioData, sizeInBytes - done), (sizeInBytes - done) / frameBytes)
                // mpv makes a new track then.
                return if (it.broken) ERROR_DEAD_OBJECT else if (went && lock.withLock { era == mine }) sizeInBytes else 0
            }
            lock.withLock {
                while (era == mine && (asked || playState != PLAYSTATE_PLAYING)) changed.await(WAIT_MS, TimeUnit.MILLISECONDS)
                if (era != mine) return 0
                if (split == null) writing = true
            }
            if (!writing) continue
            var n = 0
            try { n = super.write(audioData, sizeInBytes - done, writeMode) } finally {
                // Both at once: whoever takes over counts on from here.
                lock.withLock { writing = false; if (n > 0 && era == mine) passed += n / frameBytes; changed.signalAll() }
            }
            if (n < 0) return n
            if (lock.withLock { era != mine }) return 0
            done += n
            if (n == 0) Thread.sleep(IDLE_MS)
        }
        return sizeInBytes
    }

    override fun play() {
        // An output that was switched off meanwhile must not be heard for a moment first.
        if (split != null) follow()
        // Nobody may hand over while it starts or stops, or the split would think that it plays when it does not.
        lock.withLock { split?.play() ?: super.play(); changed.signalAll() }
        if (outputs != null && outputs.plan !== followed) outputs.later(::follow)
    }

    override fun pause() = lock.withLock { split?.pause() ?: super.pause() }

    override fun flush() = lock.withLock {
        era++
        changed.signalAll()
        settle()
        passed = 0
        split?.flush() ?: super.flush()
    }

    override fun stop() {
        lock.withLock { over = true; era++; changed.signalAll() }
        split?.release()
        if (state == STATE_INITIALIZED) super.stop()
    }

    /** A write into a paused track comes back at once, so this is short. */
    private fun settle() {
        var left = TimeUnit.MILLISECONDS.toNanos(WAIT_MS)
        while (writing && left > 0) left = changed.awaitNanos(left)
    }

    override fun release() {
        lock.withLock { era++; changed.signalAll() }
        synchronized(following) {
            if (!released && outputs != null) { removeOnRoutingChangedListener(routed); outputs.tracks -= this; outputs.onRouted(this, null) }
            released = true
        }
        split?.release()
        super.release()
    }

    override fun getTimestamp(timestamp: AudioTimestamp): Boolean {
        if (!super.getTimestamp(timestamp)) return false
        val running = split ?: return true
        if (!running.isRecent(timestamp.nanoTime)) return false
        timestamp.framePosition = running.source(timestamp.framePosition)
        return true
    }

    override fun getPlaybackHeadPosition(): Int = super.getPlaybackHeadPosition().let { split?.source(it.toLong() and 0xFFFFFFFFL)?.toInt() ?: it }

    // The outputs of a split.

    private var decoded = FloatArray(0)
    private fun samples(data: ByteBuffer, bytes: Int): FloatArray {
        val count = bytes / (frameBytes / channelCount)
        if (decoded.size < count) decoded = FloatArray(count)
        val source = data.slice().order(ByteOrder.nativeOrder())
        when (format.encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> source.asFloatBuffer().get(decoded, 0, count)
            AudioFormat.ENCODING_PCM_16BIT -> source.asShortBuffer().let { for (i in 0 until count) decoded[i] = it[i] / 32768f }
            else -> for (i in 0 until count) decoded[i] = ((source[i].toInt() and 0xFF) - 128) / 128f
        }
        return decoded
    }

    /** Turns samples back into what mpv gave. Without a move in between they are exactly the same. */
    private abstract inner class Device : Sink {
        private val stamp = AudioTimestamp()
        private val shorts = ShortArray(if (format.encoding == AudioFormat.ENCODING_PCM_16BIT) sampleRate * channelCount / 10 else 0)
        private val bytes = ByteArray(if (format.encoding == AudioFormat.ENCODING_PCM_8BIT) sampleRate * channelCount / 10 else 0)
        private var playedAt = 0L

        abstract fun floats(samples: FloatArray, offset: Int, count: Int): Int
        abstract fun shorts(samples: ShortArray, count: Int): Int
        abstract fun bytes(samples: ByteArray, count: Int): Int
        abstract fun ask(stamp: AudioTimestamp): Boolean
        abstract val place: Place

        override fun play() { playedAt = System.nanoTime() }

        override fun write(samples: FloatArray, offset: Int, frames: Int): Int {
            val from = offset * channelCount
            val n = when (format.encoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> floats(samples, from, frames * channelCount)
                AudioFormat.ENCODING_PCM_16BIT -> {
                    val count = minOf(frames * channelCount, shorts.size)
                    for (i in 0 until count) shorts[i] = (samples[from + i] * 32768f).roundToInt().coerceIn(-32768, 32767).toShort()
                    shorts(shorts, count)
                }
                else -> {
                    val count = minOf(frames * channelCount, bytes.size)
                    for (i in 0 until count) bytes[i] = ((samples[from + i] * 128f).roundToInt().coerceIn(-128, 127) + 128).toByte()
                    bytes(bytes, count)
                }
            }
            return if (n < 0) n else n / channelCount
        }

        override fun stamp(): Sink.Stamp? {
            if (ask(stamp) && stamp.framePosition > 0 && stamp.nanoTime > 0) return Sink.Stamp(stamp.framePosition, stamp.nanoTime)
            // Some devices never say it. Then the place in the buffer and the usual delay have to do.
            val now = System.nanoTime()
            val head = head()
            return if (now - playedAt < PATIENCE_NS || head <= 0) null else Sink.Stamp(head, now + place.usualDelayMs * 1_000_000L)
        }
    }

    /** This track itself, under a split. */
    private inner class Here : Device() {
        @Volatile var target: Target? = null
        override val key get() = target?.key.orEmpty()
        override val place get() = target?.place ?: Place.PHONE
        override fun play() { super.play(); this@SplitTrack.playHere() }
        override fun pause() = this@SplitTrack.pauseHere()
        override fun flush() = this@SplitTrack.flushHere()
        override fun release() = Unit
        override fun floats(samples: FloatArray, offset: Int, count: Int) = this@SplitTrack.write(samples, offset, count, WRITE_BLOCKING)
        override fun shorts(samples: ShortArray, count: Int) = this@SplitTrack.write(samples, 0, count, WRITE_BLOCKING)
        override fun bytes(samples: ByteArray, count: Int) = this@SplitTrack.write(samples, 0, count, WRITE_BLOCKING)
        override fun ask(stamp: AudioTimestamp) = this@SplitTrack.stampHere(stamp)
        override fun head() = this@SplitTrack.headHere().toLong() and 0xFFFFFFFFL
        override fun setVolume(volume: Float) { this@SplitTrack.setVolume(volume) }
        override fun arrived(): Boolean? = target?.let { wanted -> routedDevice?.let { it.id == wanted.device.id } }
    }

    private fun playHere() = super.play()
    private fun pauseHere() = super.pause()
    private fun flushHere() = super.flush()
    private fun stampHere(stamp: AudioTimestamp) = super.getTimestamp(stamp)
    private fun headHere() = super.getPlaybackHeadPosition()

    /** A track of its own for one more device. */
    private inner class Far(private val target: Target, fast: Boolean) : Device() {
        private val track = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format).setBufferSizeInBytes(bufferBytes).setTransferMode(MODE_STREAM)
            .setPerformanceMode(if (fast) PERFORMANCE_MODE_LOW_LATENCY else PERFORMANCE_MODE_NONE).build().apply { setPreferredDevice(target.device) }
        override val key get() = target.key
        override val place get() = target.place
        override fun play() { super.play(); track.play() }
        override fun pause() { if (track.playState == PLAYSTATE_PLAYING) track.pause() }
        override fun flush() = track.flush()
        override fun release() = track.release()
        override fun floats(samples: FloatArray, offset: Int, count: Int) = track.write(samples, offset, count, WRITE_BLOCKING)
        override fun shorts(samples: ShortArray, count: Int) = track.write(samples, 0, count, WRITE_BLOCKING)
        override fun bytes(samples: ByteArray, count: Int) = track.write(samples, 0, count, WRITE_BLOCKING)
        override fun ask(stamp: AudioTimestamp) = track.getTimestamp(stamp)
        override fun head() = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        override fun setVolume(volume: Float) { track.setVolume(volume) }
        override fun arrived(): Boolean? = track.routedDevice?.let { it.id == target.device.id }
    }

    private companion object {
        const val TAG = "nourman"
        const val WAIT_MS = 300L
        const val IDLE_MS = 2L
        const val PATIENCE_NS = 2_000_000_000L
    }
}
