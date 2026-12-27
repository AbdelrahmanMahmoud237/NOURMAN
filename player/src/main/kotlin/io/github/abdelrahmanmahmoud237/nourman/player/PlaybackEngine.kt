// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.sin

/**
 * Drives one mpv instance. mpv holds only the current track and the next one, which is enough
 * for gapless playback without giving it the whole queue.
 *
 * Methods return at once and run on a control thread. Listener calls arrive on the main thread.
 */
internal class PlaybackEngine(
    private val context: Context,
    private val listener: Listener,
    private val extraOptions: Map<String, String> = emptyMap(),
    /** Looks up where a song lies now. A memory card that was put back gives its files new addresses. Null leaves it at what the queue says. */
    private val relocate: (mediaId: String) -> Uri? = { null },
) {
    /**
     * [startMs] and [endMs] pick one song out of a longer file. All other positions here count from [startMs].
     * [beginMs] is where to begin when this source follows another one.
     */
    data class Source(val id: Long, val uri: Uri, val startMs: Long = 0, val endMs: Long? = null, val beginMs: Long = 0, val mediaId: String = "")

    /** Where playback was at a moment in time, so the position can be calculated without asking mpv. */
    data class Anchor(val positionMs: Long, val atRealtimeMs: Long, val rate: Float)

    /** What is heard [at] a time of [SystemClock.elapsedRealtimeNanos]. Just after a change of songs the position can lie before the beginning. */
    class Heard(val id: Long, val positionMs: Double, val at: Long)

    interface Listener {
        /** [entry] identifies this one playing of the source, for [setNext]. */
        fun onStarted(id: Long, entry: Long)
        fun onLoaded(id: Long, durationMs: Long?)
        fun onReady()
        fun onAnchor(anchor: Anchor)
        fun onError(id: Long, message: String)
        fun onQueueFinished()
        fun onFatal(message: String)
    }

    private class Entry(val source: Source, val generation: Int)

    private val main = Handler(Looper.getMainLooper())
    private val controlThread = HandlerThread("nourman-control").apply { start() }
    private val control = Handler(controlThread.looper)
    private val sources = ConcurrentHashMap<Long, Uri>()
    /** Where the files that mpv has open lie. */
    private val paths = ConcurrentHashMap<Long, String>()

    // Control thread only.
    @Volatile private var handle = 0L
    private val entries = HashMap<Long, Entry>()
    private var playing: Entry? = null
    private var successor: Successor? = null
    private var seeksSent = 0
    private var target: Target? = null
    // Opened when the control thread is done with the handle, so that it can be freed.
    private val finished = CountDownLatch(1)
    private var filters = emptyList<SoundFilter>()
    private var volume = 1f
    private var mix = 1f
    private var fading: Runnable? = null
    private var starting: Runnable? = null

    /** Where the last seek goes, in the file, and when it was sent. */
    private class Target(val positionMs: Long, val at: Long)

    /** The source that was queued to follow a playlist entry. */
    private data class Successor(val after: Long, val sourceId: Long?)

    // Main thread only. Events from before the latest load are dropped.
    private var generation = 0
    private var seeks = 0

    init { control.post(::start) }

    private fun start() {
        val h = Mpv.create(::openDescriptor)
        if (h == 0L) return main { listener.onFatal("mpv could not be created") }
        (DEFAULT_OPTIONS + extraOptions).forEach { (name, value) ->
            val error = Mpv.setOption(h, name, value)
            if (error < 0) Log.e(TAG, "Option $name=$value: ${Mpv.errorString(error)}")
        }
        val error = Mpv.initialize(h)
        if (error < 0) {
            Mpv.destroy(h)
            return main { listener.onFatal(Mpv.errorString(error)) }
        }
        handle = h
        Mpv.observe(h, "core-idle")
        Mpv.observe(h, "speed")
        Thread({ eventLoop(h) }, "nourman-events").start()
    }

    fun load(current: Source, next: Source?, startMs: Long, paused: Boolean) {
        val gen = ++generation
        onControl {
            forgetStart()
            Mpv.setProperty(handle, "pause", if (paused) "yes" else "no")
            forgetPending()
            successor = Successor(append(current, gen, "replace", startMs), next?.id)
            next?.let { append(it, gen, "append+play", it.beginMs) }
        }
    }

    /**
     * Queues [next] to follow the playlist entry [after], or starts it at once if that has ended.
     * Does nothing if it was queued there before: mpv may have played it already, and would repeat it.
     */
    fun setNext(after: Long, next: Source?) {
        val gen = generation
        onControl {
            val wanted = Successor(after, next?.id)
            if (wanted == successor) return@onControl
            successor = wanted
            Mpv.command(handle, arrayOf("playlist-clear"))
            // mpv may have moved on already, so ask which entry it kept.
            forgetPending(keep = Mpv.getProperty(handle, "playlist/0/id")?.toLongOrNull())
            next?.let { append(it, gen, "append+play", it.beginMs) }
        }
    }

    fun stop() {
        generation++
        onControl {
            forgetStart()
            Mpv.command(handle, arrayOf("stop"))
            forgetPending()
        }
    }

    /** True if the source is being read from the storage that Android calls [volume], such as 1A2B-3C4D. */
    fun reads(id: Long, volume: String) = paths[id]?.contains("/$volume/") == true

    fun setPaused(paused: Boolean) = onControl { forgetStart(); Mpv.setProperty(handle, "pause", if (paused) "yes" else "no") }

    /** Goes on [at] a time of [SystemClock.elapsedRealtimeNanos], or at once if that has passed. [done] learns when that was. */
    fun startAt(at: Long, done: (Long) -> Unit) {
        val gen = generation
        onControl {
            forgetStart()
            val start = Runnable {
                starting = null
                if (handle == 0L) return@Runnable
                Mpv.setProperty(handle, "pause", "no")
                val now = SystemClock.elapsedRealtimeNanos()
                publish(gen) { done(now) }
            }
            starting = start
            control.postDelayed(start, ((at - SystemClock.elapsedRealtimeNanos()) / 1_000_000).coerceAtLeast(0))
        }
    }

    private fun forgetStart() { starting?.let(control::removeCallbacks); starting = null }

    fun setSpeed(speed: Float) = property("speed", speed.toString())
    fun setSpeed(speed: Double) = property("speed", speed.toString())
    /** Without it a change of the speed also changes the pitch. Tiny changes are smoother that way. */
    fun setPitchCorrection(on: Boolean) = property("audio-pitch-correction", if (on) "yes" else "no")
    fun setPitch(pitch: Float) = property("pitch", pitch.toString())
    fun setVolume(volume: Float) = onControl { this.volume = volume; applyVolume() }

    /** How much of this engine is heard while two of them play together, 0 to 1. */
    fun setMix(level: Float) = onControl { stopFading(); mix = level; applyVolume() }

    /** Moves the mix to [to] within [ms]. Of two engines that fade against each other, the sum stays equally loud. */
    fun fade(to: Float, ms: Long) = onControl {
        stopFading()
        val from = mix
        val start = SystemClock.uptimeMillis()
        fading = object : Runnable {
            override fun run() {
                val part = if (ms <= 0) 1f else ((SystemClock.uptimeMillis() - start).toFloat() / ms).coerceAtMost(1f)
                mix = from + (to - from) * part
                if (handle != 0L) applyVolume()
                if (part < 1f) control.postDelayed(this, FADE_STEP_MS) else fading = null
            }
        }.also(Runnable::run)
    }

    private fun stopFading() { fading?.let(control::removeCallbacks); fading = null }

    /** mpv's volume is not the factor for the samples but its cube root. */
    private fun applyVolume() {
        Mpv.setProperty(handle, "volume", (100 * cbrt(volume * sin(mix * PI / 2))).toString())
    }

    fun setLeveling(leveling: Leveling, gain: Int, untagged: Int) = onControl {
        Mpv.setProperty(handle, "replaygain", when (leveling) { Leveling.OFF -> "no"; Leveling.SONG -> "track"; Leveling.ALBUM -> "album" })
        Mpv.setProperty(handle, "replaygain-preamp", "$gain")
        Mpv.setProperty(handle, "replaygain-fallback", if (leveling == Leveling.OFF) "0" else "$untagged")
    }

    fun adjust(sound: Sound) {
        setLeveling(sound.leveling, sound.levelingGain, sound.untaggedGain)
        setEqualizer(sound.equalizer)
    }

    /** Adjusts the filters that run already where possible, because new ones interrupt the sound for a moment. */
    fun setEqualizer(equalizer: Equalizer) = onControl {
        val new = equalizer.filters()
        val old = filters
        if (new == old) return@onControl
        filters = new
        val adjusted = old.isNotEmpty() && old.map { it.name } == new.map { it.name } && new.zip(old).all { (now, before) ->
            now.values.all { (key, value) ->
                value == before.values[key] || Mpv.command(handle, arrayOf("af-command", EQUALIZER, key, value, now.name)) >= 0
            }
        }
        if (adjusted) return@onControl
        val error = Mpv.setProperty(handle, "af", new.graph())
        if (error < 0) Log.e(TAG, "Equalizer: ${Mpv.errorString(error)}")
    }

    fun seek(positionMs: Long) {
        val seek = ++seeks
        onControl {
            seeksSent = seek
            val from = playing?.source?.startMs ?: 0
            target = Target(from + positionMs, SystemClock.elapsedRealtime())
            Mpv.command(handle, arrayOf("seek", ((from + positionMs) / 1000.0).toString(), "absolute+exact"))
        }
    }

    /** Asks mpv directly, on the calling thread. For tests. */
    fun property(name: String): String? = if (handle == 0L) null else Mpv.getProperty(handle, name)

    fun requestAnchor() = onControl(::publishAnchor)

    /** Tells what is heard right now, or null if mpv does not know that at the moment. */
    fun measure(done: (Heard?) -> Unit) {
        val gen = generation
        onControl {
            val heard = playing?.takeIf { it.generation == gen }?.let { heard(it.source) }
            main { if (gen == generation) done(heard) }
        }
    }

    private fun heard(source: Source): Heard? {
        if (Mpv.getProperty(handle, "seeking") == "yes") return null
        val before = SystemClock.elapsedRealtimeNanos()
        val position = Mpv.getProperty(handle, "audio-pts")?.toDoubleOrNull() ?: return null
        val at = SystemClock.elapsedRealtimeNanos()
        // mpv was busy with something else, so the moment is not certain. The next one will do.
        if (at - before > MEASURE_NANOS || isBeforeSeek(position)) return null
        return Heard(source.id, position * 1000 - source.startMs, at)
    }

    /** mpv only notes a seek at first and still says it is not seeking. Then [position], in seconds, is the one from before. */
    private fun isBeforeSeek(position: Double): Boolean {
        val target = target ?: return false
        val passed = SystemClock.elapsedRealtime() - target.at
        if (passed <= SEEK_WAIT_MS) return abs(position * 1000 - target.positionMs) > SEEK_NEAR_MS + 2 * passed
        this.target = null
        return false
    }

    fun release() {
        generation++
        // The event loop sees the shutdown and frees the handle.
        onControl {
            stopFading()
            Mpv.command(handle, arrayOf("quit"))
            handle = 0
            finished.countDown()
        }
        controlThread.quitSafely()
    }

    /** Entries dropped before they start never get an end event, so they must be forgotten explicitly. */
    private fun forgetPending(keep: Long? = null) {
        entries.entries.removeAll { (id, entry) -> id != keep && entry !== playing }
        forgetSources()
    }

    private fun forgetSources() {
        val used = entries.values.mapTo(HashSet()) { it.source.id }
        sources.keys.retainAll(used)
        paths.keys.retainAll(used)
    }

    private fun append(source: Source, gen: Int, flag: String, startMs: Long): Long {
        // Also when there is something at the old address: Android may have given that to another file.
        val uri = relocate(source.mediaId) ?: source.uri
        sources[source.id] = uri
        val url = "nourman://${source.id}/${Uri.encode(displayName(uri) ?: uri.lastPathSegment ?: "audio")}"
        val start = "start=${(source.startMs + startMs) / 1000.0}" + source.endMs?.let { ",end=${it / 1000.0}" }.orEmpty()
        val id = Mpv.command(handle, arrayOf("loadfile", url, flag, "-1", start))
        if (id > 0) entries[id] = Entry(source, gen)
        else publish(gen) { listener.onError(source.id, Mpv.errorString(id.toInt())) }
        return id
    }

    private fun eventLoop(h: Long) {
        var running = true
        val sink = object : Mpv.Sink {
            override fun onEvent(event: Int, entryId: Long, reason: Int, error: Int) {
                if (event == Mpv.EVENT_SHUTDOWN) running = false
                // Handled on the control thread, after the loadfile call that registered the entry.
                else control.post { if (handle != 0L) handle(event, entryId, reason, error) }
            }
            override fun onProperty(name: String, value: String?) {
                control.post { if (handle != 0L) publishAnchor() }
            }
        }
        while (running) Mpv.poll(h, -1.0, sink)
        // The quit command may still be returning on the control thread. Freeing the handle under it crashes the app.
        control.post { handle = 0; finished.countDown() }
        finished.await()
        Mpv.destroy(h)
    }

    private fun handle(event: Int, entryId: Long, reason: Int, error: Int) {
        when (event) {
            Mpv.EVENT_START_FILE -> {
                val entry = entries[entryId] ?: return
                playing = entry
                target = null
                publish(entry.generation) { listener.onStarted(entry.source.id, entryId) }
            }
            Mpv.EVENT_FILE_LOADED -> {
                val entry = playing ?: return
                val duration = Mpv.getProperty(handle, "duration")?.toDoubleOrNull()
                    ?.let { minOf((it * 1000).toLong(), entry.source.endMs ?: Long.MAX_VALUE) - entry.source.startMs }
                publish(entry.generation) { listener.onLoaded(entry.source.id, duration) }
            }
            Mpv.EVENT_PLAYBACK_RESTART -> {
                publishAnchor()
                playing?.let { publish(it.generation, listener::onReady) }
            }
            Mpv.EVENT_END_FILE -> {
                val entry = entries.remove(entryId) ?: return
                if (playing === entry) playing = null
                forgetSources()
                if (reason == Mpv.END_ERROR)
                    publish(entry.generation) { listener.onError(entry.source.id, Mpv.errorString(error)) }
                if (entries.isEmpty()) publish(entry.generation, listener::onQueueFinished)
            }
        }
    }

    private val askAgain = Runnable { if (handle != 0L) publishAnchor() }

    private fun publishAnchor() {
        val entry = playing ?: return
        // Until a seek is done the position may be the old one. PLAYBACK_RESTART follows and brings the new one.
        if (Mpv.getProperty(handle, "seeking") == "yes") return
        val seek = seeksSent
        val position = Mpv.getProperty(handle, "time-pos")?.toDoubleOrNull() ?: return
        val moving = Mpv.getProperty(handle, "core-idle") == "no"
        if (isBeforeSeek(position)) {
            control.removeCallbacks(askAgain)
            control.postDelayed(askAgain, SEEK_RETRY_MS)
            return
        }
        val speed = Mpv.getProperty(handle, "speed")?.toFloatOrNull() ?: 1f
        val anchor = Anchor(((position * 1000).toLong() - entry.source.startMs).coerceAtLeast(0), SystemClock.elapsedRealtime(), if (moving) speed else 0f)
        // Another seek may have been asked for since. The position before it must not win over it.
        publish(entry.generation) { if (seek == seeks) listener.onAnchor(anchor) }
    }

    private fun openDescriptor(id: Long): Int = try {
        sources[id]?.let { context.contentResolver.openFileDescriptor(it, "r")?.detachFd() }?.also { fd ->
            try { paths[id] = Os.readlink("/proc/self/fd/$fd") } catch (_: ErrnoException) { }
        } ?: -1
    } catch (e: Exception) { // missing file, revoked permission or a misbehaving provider
        Log.w(TAG, "Cannot open source $id: ${e.javaClass.simpleName}")
        -1
    }

    /** Some formats are recognized by extension, which content URIs do not carry. Null if there is nothing at this address. */
    private fun displayName(uri: Uri): String? {
        if (uri.scheme != "content") return uri.lastPathSegment
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0)?.let { name -> return name }
            }
        } catch (e: Exception) {
            Log.w(TAG, "No display name: ${e.javaClass.simpleName}")
        }
        return null
    }

    private fun property(name: String, value: String) = onControl { Mpv.setProperty(handle, name, value) }
    private fun onControl(block: () -> Unit) { control.post { if (handle != 0L) block() } }
    private fun publish(gen: Int, block: () -> Unit) = main { if (gen == generation) block() }
    private fun main(block: () -> Unit) { main.post(block) }

    companion object {
        private const val TAG = "nourman"
        private const val FADE_STEP_MS = 15L
        /** A position this far from where a seek went is not believed, until the seek is this old. */
        private const val SEEK_NEAR_MS = 300
        private const val SEEK_WAIT_MS = 1000L
        private const val SEEK_RETRY_MS = 50L
        private const val MEASURE_NANOS = 6_000_000L
        val DEFAULT_OPTIONS = mapOf(
            "config" to "no",
            "terminal" to "no",
            "idle" to "yes",
            "vid" to "no",
            "sid" to "no",
            "audio-display" to "no",
            "audio-file-auto" to "no",
            "sub-auto" to "no",
            "cover-art-auto" to "no",
            "ao" to "audiotrack,aaudio,opensles",
            "gapless-audio" to "weak",
            "prefetch-playlist" to "yes",
            // Small demuxer buffers: files are local and memory is tight on 2 GB phones.
            "cache" to "no",
            "demuxer-max-bytes" to "4MiB",
            "demuxer-max-back-bytes" to "1MiB",
        )
    }
}
