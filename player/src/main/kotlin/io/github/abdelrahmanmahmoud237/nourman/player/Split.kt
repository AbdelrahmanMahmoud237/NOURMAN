// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs

/** The last seconds of sound. Its frames count up from 0. */
internal class Ring(val channels: Int, private val capacity: Int) {
    private val samples = FloatArray(capacity * channels)

    /** The oldest frame that is still here, and the one that comes next. */
    var start = 0L; private set
    var end = 0L; private set

    fun clear(at: Long = 0) { start = at; end = at }

    /** Older frames than [capacity] are lost. */
    fun write(from: FloatArray, offset: Int, frames: Int) {
        for (i in 0 until frames) {
            val to = ((end + i) % capacity).toInt() * channels
            System.arraycopy(from, (offset + i) * channels, samples, to, channels)
        }
        end += frames
        start = maxOf(start, end - capacity)
    }

    fun read(at: Long, into: FloatArray, offset: Int, frames: Int) {
        for (i in 0 until frames) System.arraycopy(samples, ((at + i) % capacity).toInt() * channels, into, (offset + i) * channels, channels)
    }

    operator fun get(frame: Long, channel: Int): Float = samples[(frame.coerceIn(start, maxOf(start, end - 1)) % capacity).toInt() * channels + channel]
}

/** Takes the sound for one output out of the [ring], and moves it in time while it plays. */
internal class Feed(private val ring: Ring, private val rate: Int) {
    private sealed interface Step {
        class Hush(var left: Long) : Step
        /** Fades the next [frames] in or out. */
        class Fade(val frames: Int, val away: Boolean) : Step { var done = 0 }
        class Skip(val frames: Long) : Step
        /** Plays [by] more frames of the sound, or fewer, within [frames]. */
        class Glide(val frames: Long, val by: Long) : Step { var done = 0L }
    }

    private val steps = ArrayDeque<Step>()

    /** The frame of the sound that comes next. */
    var position = 0L; private set
    /** How many frames were given out since the start, silence included. */
    var written = 0L; private set
    /** True while the sound is being moved. */
    val busy get() = steps.isNotEmpty()
    /** Whatever was given out before this was not yet where it belongs. It is heard later, because it lies in the buffer of the output. */
    var steadyFrom = 0L; private set

    /** Begins at frame [at] after [silence] frames. [written] is what the output has played already. */
    fun start(at: Long, silence: Long, written: Long = 0) {
        steps.clear()
        position = at
        this.written = written
        steadyFrom = written
        if (silence > 0) steps += Step.Hush(silence)
    }

    /** Makes the sound come [frames] sooner, or later if it is negative. Small moves cannot be heard but take seconds, unless they are [cut]. */
    fun move(frames: Long, cut: Boolean = false) {
        if (frames == 0L) return
        if (!cut && abs(frames) <= rate * GLIDE_MS / 1000) {
            steps += Step.Glide(abs(frames) * GLIDE_PART, frames)
            return
        }
        val edge = rate * EDGE_MS / 1000
        steps += Step.Fade(edge, away = true)
        steps += if (frames > 0) Step.Skip(frames) else Step.Hush(-frames)
        steps += Step.Fade(edge, away = false)
    }

    /** Fills [out] and returns how many frames it has now. 0 means that there is nothing to play yet. */
    fun fill(out: FloatArray, frames: Int): Int {
        // This output was away for so long that the sound went on without it.
        if (position < ring.start) position = ring.start
        val moves = busy
        var filled = 0
        while (filled < frames) {
            val step = steps.firstOrNull()
            val n = when (step) {
                null -> copy(out, filled, frames - filled)
                is Step.Hush -> hush(out, filled, minOf(step.left, (frames - filled).toLong()).toInt()).also { step.left -= it; if (step.left == 0L) steps.removeFirst() }
                is Step.Skip -> { position += step.frames; steps.removeFirst(); continue }
                is Step.Fade -> fade(step, out, filled, frames - filled)
                is Step.Glide -> glide(step, out, filled, frames - filled)
            }
            if (n == 0) break
            filled += n
        }
        written += filled
        if (moves) steadyFrom = written
        return filled
    }

    private fun copy(out: FloatArray, at: Int, frames: Int): Int {
        val n = (ring.end - position).coerceIn(0, frames.toLong()).toInt()
        ring.read(position, out, at, n)
        position += n
        return n
    }

    private fun hush(out: FloatArray, at: Int, frames: Int): Int {
        out.fill(0f, at * ring.channels, (at + frames) * ring.channels)
        return frames
    }

    private fun fade(step: Step.Fade, out: FloatArray, at: Int, frames: Int): Int {
        val n = copy(out, at, minOf(frames, step.frames - step.done))
        for (i in 0 until n) {
            val part = (step.done + i + 0.5f) / step.frames
            val gain = if (step.away) 1 - part else part
            for (c in 0 until ring.channels) out[(at + i) * ring.channels + c] *= gain
        }
        step.done += n
        if (step.done == step.frames) steps.removeFirst()
        return n
    }

    /** Reads between the frames, along a curve through the four around each place. */
    private fun glide(step: Step.Glide, out: FloatArray, at: Int, frames: Int): Int {
        val origin = position - offset(step, step.done).toLong()
        var n = 0
        while (n < frames && step.done < step.frames) {
            val exact = offset(step, step.done)
            val whole = exact.toLong()
            val frame = origin + whole
            if (frame + 2 >= ring.end) break
            val t = (exact - whole).toFloat()
            for (c in 0 until ring.channels) {
                val a = ring[frame - 1, c]; val b = ring[frame, c]; val d = ring[frame + 1, c]; val e = ring[frame + 2, c]
                out[(at + n) * ring.channels + c] = b + 0.5f * t * (d - a + t * (2 * a - 5 * b + 4 * d - e + t * (3 * (b - d) + e - a)))
            }
            step.done++
            n++
        }
        position = origin + offset(step, step.done).toLong()
        // At the very end of the sound there is nothing left to stretch.
        if (step.done == step.frames || n == 0 && position < ring.end) steps.removeFirst().also { if (n == 0) return copy(out, at, frames) }
        return n
    }

    private fun offset(step: Step.Glide, done: Long): Double = done + done.toDouble() * step.by / step.frames

    companion object {
        /** Up to here the sound is stretched, by one part in [GLIDE_PART]: seven hundredths of a half tone. What is further apart is heard twice. */
        const val GLIDE_MS = 20
        const val GLIDE_PART = 250
        const val EDGE_MS = 5
    }
}

/** Finds out when the first frame of an output was heard, from time stamps that jump about. */
internal class StartClock(private val rate: Int) {
    private val window = LongArray(SIZE)
    private var count = 0

    fun reset() { count = 0 }
    /** [frame] was or will be heard at [nanos]. */
    fun add(frame: Long, nanos: Long) { window[count++ % SIZE] = nanos - frame * SECOND / rate }

    private fun sorted() = window.copyOf(minOf(count, SIZE)).apply { sort() }

    /** Null until there are enough time stamps that agree. */
    val first: Long? get() {
        if (count < ENOUGH) return null
        val all = sorted()
        // The middle half of them. If even that does not agree, wait, but not forever.
        if (count < 3 * SIZE && all[all.size * 3 / 4] - all[all.size / 4] > AGREE_NS) return null
        return all[all.size / 2]
    }

    override fun toString() = sorted().let { if (it.isEmpty()) "no stamps" else "$count stamps within ${(it.last() - it.first()) / 1_000_000} ms" }

    companion object {
        const val SECOND = 1_000_000_000L
        private const val SIZE = 9
        private const val ENOUGH = 4
        private const val AGREE_NS = 8_000_000L
    }
}

/** One thing that sound is written to. Only [write] may block, and must come back when it is paused. */
internal interface Sink {
    /** Known by the user's settings for this output. */
    val key: String
    fun play()
    fun pause()
    /** Forgets what was not heard yet and counts from 0 again. Only while it is paused. */
    fun flush()
    fun release()
    /** Returns how many frames were taken, or less than 0 if this output is gone. */
    fun write(samples: FloatArray, offset: Int, frames: Int): Int
    /** How many frames the output has taken out of its buffer. */
    fun head(): Long
    /** Which frame was heard when, or null if it is not known yet. */
    fun stamp(): Stamp?
    fun setVolume(volume: Float)
    /** False if the system plays it somewhere else. Null if that is not known yet. */
    fun arrived(): Boolean?

    class Stamp(val frame: Long, val nanos: Long)
}

/** What the user set for an output, and what was learned about it. Read at any time from any thread. */
internal interface Tuning {
    fun volume(key: String): Float
    /** Positive lets this output play later. */
    fun trimMs(key: String): Int
    /** How long it takes from the start until the first sound is heard, as measured the last time. */
    fun startupMs(key: String): Int
    /** False if [startupMs] is only a guess. */
    fun isKnown(key: String): Boolean
    fun onMeasured(key: String, startupMs: Int)
    /** [lateMs] is how far it is from the others. Null while that is not known. */
    fun onPlaying(key: String, lateMs: Int?)
    fun onLost(key: String, refused: Boolean)
}

/**
 * Plays one stream of sound on several outputs so that they are heard at the same time.
 *
 * The sound lies in a [Ring]. Each output has a thread that takes it from there at a place of its own, because each needs a different
 * time until something is heard. The first output is never moved: it is the clock for the others and for mpv.
 */
internal class Split(
    first: Sink, private val rate: Int, channels: Int, private val bufferFrames: Int, private val tuning: Tuning,
    private val now: () -> Long = System::nanoTime, private val prepare: () -> Unit = {},
) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val ring = Ring(channels, rate * RING_MS / 1000)
    private val block = maxOf(1, rate * BLOCK_MS / 1000)
    private var playing = false
    private var ended = false
    /** Counts how often everything was thrown away. */
    private var flushes = 0
    /** The frame that was heard first after the last start, and when that start was. */
    private var from = 0L
    private var startedAt = 0L

    private inner class Line(val sink: Sink, var quiet: Boolean) {
        val feed = Feed(ring, rate)
        val clock = StartClock(rate)
        /** Silence before the first frame. */
        var lead = 0L
        var joinedAt = 0L
        var writing = false
        @Volatile var gone = false
        var lost = false
        var volume = -1f
        /** Set while the output fades in. */
        var rising = 1f
        var astray = 0
        val thread = Thread({ feedIt() }, "nourman-output").apply { isDaemon = true }

        private fun feedIt() {
            prepare()
            val samples = FloatArray(block * ring.channels)
            while (true) {
                var frames = 0
                var era = 0
                lock.withLock {
                    while (!ended && !gone) {
                        if (playing) frames = feed.fill(samples, block)
                        if (frames > 0) break
                        changed.await()
                    }
                    if (ended || gone) return
                    era = eras
                    writing = true
                    changed.signalAll()
                }
                var done = 0
                while (done < frames && era == eras && !gone) {
                    val n = sink.write(samples, done, frames - done)
                    if (n < 0) { if (this === main) broken = true; lose(this, refused = false) }
                    if (n <= 0) Thread.sleep(IDLE_MS) // just started, about to be paused, or gone
                    done += maxOf(n, 0)
                }
                lock.withLock { writing = false; changed.signalAll() }
            }
        }
    }

    /** Changes at every pause and flush, so that a thread notices that its frames are no longer wanted. */
    @Volatile private var eras = 0
    private val lines = ArrayList<Line>()
    private val main get() = lines[0]
    private val watcher = Thread(::watch, "nourman-outputs").apply { isDaemon = true }

    init { lines += Line(first, quiet = false) }

    val keys: List<String> get() = lock.withLock { lines.map { it.sink.key } }

    /** Goes on where the first output was fed directly until now. It plays, and got [written] frames so far. */
    fun takeOver(written: Long) = lock.withLock {
        ring.clear(written)
        main.feed.start(written, 0, written)
        playing = true
        startedAt = now()
        begin()
    }

    /** Before the first [play], if nothing was played yet. */
    fun begin() { lock.withLock { lines.forEach { if (it.thread.state == Thread.State.NEW) it.thread.start() }; if (watcher.state == Thread.State.NEW) watcher.start() } }

    /** Only outputs that were measured before can start together. With a guess one would hear an echo. */
    private fun isSure(sink: Sink) = tuning.isKnown(main.sink.key) && tuning.isKnown(sink.key)

    /**
     * Lets one more output play. It is silent until it is in step with the others, unless it starts together with them and the delays are
     * known from before: then nobody misses the first notes of a song.
     */
    fun add(sink: Sink) {
        lock.withLock {
            if (ended) return sink.release()
            val line = Line(sink, quiet = playing || !isSure(sink))
            line.joinedAt = now()
            line.feed.start(main.feed.position, 0)
            lines += line
            line.volume = if (line.quiet) 0f else tuning.volume(sink.key)
            sink.setVolume(line.volume)
            if (playing) sink.play()
            if (main.thread.state != Thread.State.NEW) line.thread.start()
            changed.signalAll()
        }
    }

    /** Ends an output, but never the first one. */
    fun remove(key: String) { lock.withLock { lines.drop(1).find { it.sink.key == key } }?.let(::end) }

    private fun lose(line: Line, refused: Boolean) {
        lock.withLock { if (line.lost) return; line.lost = true }
        // Without the first one there is no clock. It stays, and whoever hears of the loss lets it play somewhere else.
        if (line !== main) end(line)
        tuning.onLost(line.sink.key, refused)
    }

    /** The first output was sent to another device. */
    fun moved() = lock.withLock { main.run { clock.reset(); lost = false; astray = 0; joinedAt = now() } }

    private fun end(line: Line) {
        lock.withLock { line.gone = true; lines -= line; changed.signalAll() }
        line.sink.setVolume(0f)
        line.sink.pause()
        if (Thread.currentThread() !== line.thread) line.thread.join(JOIN_MS)
        line.sink.release()
    }

    // Called by mpv.

    /** The first output is dead. Everything has to be made anew. */
    @Volatile var broken = false; private set

    /** Waits until there is room. Returns false if the sound was thrown away meanwhile, or if it is [broken]. */
    fun write(samples: FloatArray, frames: Int): Boolean = lock.withLock {
        val mine = flushes
        var done = 0
        while (done < frames) {
            if (ended || broken || flushes != mine) return false
            val n = minOf((frames - done).toLong(), room())
            if (n > 0) {
                ring.write(samples, done, n.toInt())
                done += n.toInt()
                changed.signalAll()
            } else changed.await()
        }
        flushes == mine
    }

    /** Little more than the output that reads first needs, so that a change of the volume or the equalizer is heard soon. */
    private fun room(): Long {
        val ahead = lines.maxOf { it.feed.position } + rate * AHEAD_MS / 1000 - ring.end
        // What the first output has not played may be wanted again after a pause.
        val kept = main.feed.position - bufferFrames - block + rate * RING_MS / 1000 - ring.end
        return minOf(ahead, kept)
    }

    fun play() {
        lock.withLock {
            if (playing || ended) return
            val startups = lines.map { frames(tuning.startupMs(it.sink.key)) }
            val trims = lines.map { frames(tuning.trimMs(it.sink.key)) }
            startedAt = now()
            // The first output is measured at a start, so not yet if the others came while it played.
            for (line in lines) if (line !== main && !isSure(line.sink)) line.quiet = true
            volumes()
            lines.forEachIndexed { i, line ->
                line.lead = startups.max() - startups[i] + trims[i] - trims.min()
                line.feed.start(from, line.lead)
                line.clock.reset()
                line.joinedAt = startedAt
                line.sink.play()
            }
            playing = true
            begin()
            changed.signalAll()
        }
    }

    /** Everything that was not heard yet stays in the ring and is played at the next start. */
    fun pause() {
        lock.withLock {
            if (!playing) return
            playing = false
            eras++
            changed.signalAll()
            lines.forEach { it.sink.pause() }
            settle()
            // The output that is furthest behind decides, so that nobody misses anything.
            from = lines.filter { !it.quiet }.minOf { it.feed.position - (it.feed.written - it.sink.head()).coerceIn(0, it.feed.written) }
                .coerceIn(maxOf(from, ring.start), ring.end)
            lines.forEach { it.sink.flush() }
        }
    }

    /** Throws everything away. The next frame that is written counts as 0. Only after [pause]. */
    fun flush() = lock.withLock {
        flushes++
        eras++
        changed.signalAll()
        settle()
        ring.clear()
        from = 0
        for (line in lines) { line.sink.flush(); line.feed.start(0, 0); line.clock.reset() }
    }

    /** Waits until no thread writes any more. A paused output takes at once what fits, so this is short. */
    private fun settle() {
        var left = TimeUnit.MILLISECONDS.toNanos(JOIN_MS)
        while (lines.any { it.writing } && left > 0) left = changed.awaitNanos(left)
    }

    /** Ends all outputs but the first one, which belongs to somebody else. */
    fun release() {
        val all = lock.withLock { ended = true; eras++; changed.signalAll(); lines.toList() }
        for (line in all) line.sink.pause()
        for (line in all) line.thread.join(JOIN_MS)
        watcher.join(JOIN_MS)
        for (line in all.drop(1)) line.sink.release()
    }

    /** The frame of the sound that belongs to a frame of the first output. */
    fun source(frame: Long): Long = lock.withLock { if (!playing) from else from + (frame - main.lead).coerceAtLeast(0) }

    /** For the log. */
    override fun toString() = lock.withLock {
        val clock = main.clock.first
        lines.joinToString("; ") { line ->
            val late = line.clock.first?.let { first -> clock?.let { late(line, first, it) * 1000 / rate } }
            "${line.sink.key} ${if (line.quiet) "silent" else "heard"}, late $late ms, ${line.clock}${if (line.feed.busy) ", moving" else ""}${if (line.astray > 0) ", astray" else ""}"
        }
    }

    /** False for a time stamp from before the last start. */
    fun isRecent(nanos: Long) = lock.withLock { nanos >= startedAt }

    // Keeping the outputs together.

    /** The user changed something and wants to hear it now. */
    fun look() = lock.withLock { impatient = true; lookedAt = now(); changed.signalAll() }
    private var impatient = false
    private var lookedAt = Long.MIN_VALUE / 2

    private fun watch() {
        while (true) {
            lock.withLock {
                val calm = lines.all { !it.quiet && it.rising >= 1f } && now() - maxOf(startedAt, lookedAt, lines.maxOf { it.joinedAt }) > SETTLED_NS
                var left = TimeUnit.MILLISECONDS.toNanos(if (calm) SLOW_TICK_MS else TICK_MS)
                while (!ended && !impatient && left > 0) left = changed.awaitNanos(left)
                impatient = false
                if (ended) return
                if (playing) measure()
                volumes()
            }
            for (line in lock.withLock { lines.filter { it.astray >= ASTRAY && !it.lost } }) lose(line, refused = true)
        }
    }

    private fun volumes() {
        for (line in lines) {
            if (!line.quiet && line.rising < 1f) line.rising = minOf(1f, line.rising + RISE)
            // Where it should not be heard at all, it is silent before anybody decided what to do about it.
            val volume = if (line.quiet || line !== main && line.astray > 0) 0f else tuning.volume(line.sink.key) * line.rising
            if (volume != line.volume) { line.volume = volume; line.sink.setVolume(volume) }
        }
    }

    private fun measure() {
        for (line in lines) {
            val stamp = line.sink.stamp() ?: continue
            if (stamp.nanos >= line.joinedAt && stamp.frame in 1..line.feed.written) line.clock.add(stamp.frame, stamp.nanos)
        }
        val clock = main.clock.first
        for (line in lines) {
            if (line.sink.arrived() == false) line.astray++ else line.astray = 0
            val first = line.clock.first ?: continue
            if (line !== main || startedAt == line.joinedAt) tuning.onMeasured(line.sink.key, ((first - line.joinedAt) / 1_000_000).toInt())
            if (line === main) { tuning.onPlaying(line.sink.key, 0); continue }
            if (clock == null || line.feed.busy) continue
            val late = late(line, first, clock)
            val close = abs(late) <= rate * CLOSE_MS / 1000
            val listens = now() - lookedAt < LISTENS_NS
            // Moves that can be heard are fine while nothing is heard, or while the user listens for them.
            if (line.quiet && close) { if (line.sink.head() >= line.feed.steadyFrom) { line.quiet = false; line.rising = 0f } }
            else if (!close || listens && abs(late) > rate / 1000) line.feed.move(late, cut = line.quiet || listens)
            tuning.onPlaying(line.sink.key, if (line.quiet) null else (late * 1000 / rate).toInt())
        }
    }

    /** How many frames after the first output this one lets the next frame be heard. */
    private fun late(line: Line, first: Long, clock: Long): Long {
        val here = first + nanos(line.feed.written)
        val there = clock + nanos(line.feed.position - from + main.lead)
        val wanted = frames(tuning.trimMs(line.sink.key) - tuning.trimMs(main.sink.key))
        return (here - there) * rate / StartClock.SECOND - wanted
    }

    private fun nanos(frames: Long) = frames * StartClock.SECOND / rate
    private fun frames(ms: Int) = ms.toLong() * rate / 1000

    companion object {
        /** Holds the difference between the outputs, and what is played again after a pause. */
        const val RING_MS = 2500
        const val BLOCK_MS = 20
        const val AHEAD_MS = 100
        /** Nobody hears a difference this small, and time stamps are not more exact than this over Bluetooth. */
        const val CLOSE_MS = 8
        private const val TICK_MS = 100L
        private const val SLOW_TICK_MS = 500L
        private const val SETTLED_NS = 8_000_000_000L
        private const val LISTENS_NS = 2_000_000_000L
        private const val JOIN_MS = 500L
        private const val IDLE_MS = 2L
        private const val RISE = 0.34f
        /** So many looks in a row an output may be somewhere else, because the system needs a moment to connect it. */
        private const val ASTRAY = 10
    }
}
