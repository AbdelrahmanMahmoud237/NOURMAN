// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import androidx.media3.common.MediaItem
import kotlin.math.abs

/** A song in the queue of the phone that leads, as the phone that follows has it. */
internal class Part(
    /** Tells entries apart. The phone that leads may play one of its entries, with the same [key], again and again. */
    val uid: Long, val key: Long,
    /** False if this phone does not have the song. */
    val isHere: Boolean,
    var durationMs: Long?, var media: MediaItem? = null,
)

/** What a [Follower] plays on. The answers come through the functions of the follower that begin with "on". */
internal interface Instrument {
    /** Where the sound comes out. How long a start takes is different for each. */
    val output: String
    /** How long a start usually takes there until it is heard. */
    val usualStartMs: Int
    /** How much later than this phone thinks it shall be heard, because somebody listened and said so. */
    val trimMs: Int
    /** Opens a song and waits, paused, at [positionMs]. [next] follows it without a gap. */
    fun load(part: Part, next: Part?, positionMs: Long)
    /** Pauses, and waits somewhere else in the same song. */
    fun seek(positionMs: Long)
    fun setNext(next: Part?)
    /** Starts [at] a time, or at once if that has passed. */
    fun start(at: Long)
    fun pause()
    fun stop()
    /** [pace] is a tiny change of the speed to catch up. */
    fun setSpeed(speed: Float, pitch: Float, pace: Double)
    fun fade(to: Float, ms: Long)
    fun measure()
}

/**
 * Keeps the music of this phone in step with that of another one. It goes to where the other phone will be in a moment, waits there and
 * starts at the right time. Then it listens to its own delay: a small one is caught up by playing a little faster or slower, which nobody
 * hears, a large one by going there again. At first nothing is heard until both are in step.
 *
 * Pure logic, on one thread. All times are nanoseconds of the same clock, positions are milliseconds in the song.
 */
internal class Follower(private val instrument: Instrument, private val now: () -> Long, private val changed: () -> Unit) {
    private enum class Stage {
        IDLE,
        /** The instrument is on its way to [goal]. */
        LOADING,
        /** Paused. */
        READY,
        /** Waits at [goal] for the right moment. */
        STARTING,
        PLAYING,
    }
    private class Place(val positionMs: Double, val at: Long)

    var parts = emptyList<Part>(); private set
    /** Which part is heard here, or would be. */
    var place = -1; private set
    var phase = Phase.JOINING
        private set(value) { if (field != value) { field = value; changed() } }
    /** How much later the music is heard here, once that is known. */
    var lateMs: Double? = null; private set
    /** Somebody else has the sound of this phone. */
    var away = false; private set

    private var stage = Stage.IDLE
    /** What the instrument has. */
    private var loaded: Part? = null
    /** Those of the current round, the latest one last. */
    private val beats = ArrayDeque<Beat>()
    val lead: Beat? get() = beats.lastOrNull()

    private var goal = 0L
    private var askedAt = 0L
    private var isSeek = false
    private var tries = 0
    private var loadTime = 350 * MS
    private var seekTime = 120 * MS
    private var startedAt = 0L
    /** Where it was heard here for the last time. */
    private var own: Place? = null
    private val late = ArrayDeque<Double>()
    private val starts = ArrayDeque<Double>()
    /** From the start until it is heard, in milliseconds, for each output. */
    private val startMs = HashMap<String, Double>()
    private var isFresh = false
    private var heard = false
    private var pace = 1.0

    // What the other phone says.

    /** The songs from the current one of the other phone on. Entries that were known before stay the same, and so do a few that are over. */
    fun program(new: List<Part>) {
        val first = new.firstOrNull() ?: return
        val here = place.coerceAtLeast(0)
        val at = listOf(here, here + 1, here - 1).firstOrNull { parts.getOrNull(it)?.key == first.key }
        val start = at ?: (place + 1).coerceAtMost(parts.size)
        val merged = parts.take(start) + new.mapIndexed { i, part ->
            parts.getOrNull(start + i)?.takeIf { it.key == part.key && it.isHere == part.isHere } ?: part
        }
        val drop = (minOf(start, here) - HISTORY).coerceAtLeast(0)
        parts = merged.drop(drop)
        if (place >= 0) place -= drop
        loaded?.let { if (stage != Stage.IDLE) instrument.setNext(after(it)) }
        changed()
        follow(turned = false)
    }

    fun beat(beat: Beat) {
        val before = lead
        val turned = before == null || before.round != beat.round
        if (turned || before.key != beat.key) beats.clear()
        beats += beat
        while (beats.size > MEMORY) beats.removeFirst()
        if (before == null || before.speed != beat.speed || before.pitch != beat.pitch) { pace = 1.0; instrument.setSpeed(beat.speed, beat.pitch, pace) }
        follow(turned)
        if (turned || before.playing != beat.playing) changed()
    }

    /** Looks at how it is going. Called a few times per second. */
    fun tick() {
        follow(turned = false)
        if (stage == Stage.PLAYING) instrument.measure()
    }

    fun leave() { away = true; if (stage != Stage.IDLE) { instrument.pause(); stage = Stage.READY }; own = null; phase = Phase.AWAY }
    fun comeBack() { if (!away) return; away = false; phase = Phase.JOINING; follow(turned = true) }

    // Where everybody is.

    /** Where the other phone is [at] a time, in the song it plays. */
    fun leadAt(at: Long): Double {
        val last = beats.last()
        if (!last.playing) return last.positionMs
        return (beats.filter { it.exact }.ifEmpty { listOf(last) }).map { it.positionMs + (at - it.at) / 1e6 * it.speed }.median()
    }

    /** Where this phone should be. */
    private fun wantedAt(at: Long) = leadAt(at) - instrument.trimMs * (lead?.speed ?: 1f)
    private fun ownAt(at: Long): Double? = own?.let { it.positionMs + (at - it.at) / 1e6 * (lead?.speed ?: 1f) }
    private fun Part.leftAt(positionMs: Double) = durationMs?.let { it - positionMs } ?: Double.MAX_VALUE
    private fun after(part: Part): Part? = parts.indexOf(part).takeIf { it >= 0 }?.let { parts.getOrNull(it + 1) }?.takeIf { it.isHere }
    private fun startTime() = ((startMs[instrument.output] ?: instrument.usualStartMs.toDouble()) * MS).toLong()

    private fun follow(turned: Boolean) {
        val beat = lead ?: return
        val there = listOf(place, place + 1, place - 1).firstOrNull { parts.getOrNull(it)?.key == beat.key }
            ?: parts.indexOfFirst { it.key == beat.key }.takeIf { it >= 0 } ?: return // its program is still on the way
        if (away) { if (there != place) { place = there; changed() }; return }
        val time = now()
        if (there != place) {
            // Songs that follow each other change by themselves on both phones, but not at the very same moment.
            val mine = ownAt(time)
            if (there == place + 1 && stage == Stage.PLAYING && loaded === parts[place] && after(parts[place]) != null && mine != null &&
                parts[place].leftAt(mine) in -OVERDUE_MS..CHANGE_MS
            ) return
            if (there == place - 1 && stage == Stage.PLAYING && loaded === parts[place] && beat.playing && parts[there].leftAt(leadAt(time)) in -OVERDUE_MS..CHANGE_MS) return
            place = there
            changed()
            tries = 0
            return rally()
        }
        val part = parts[place]
        if (!beat.playing) {
            if (stage == Stage.PLAYING || stage == Stage.STARTING) { instrument.pause(); stage = Stage.READY; own = null; late.clear() }
            // Opened already now, so that it is quick when the music goes on.
            if (loaded !== part && part.isHere && part.leftAt(beat.positionMs) > CHANGE_MS) rally()
            phase = if (part.isHere) Phase.PAUSED else Phase.MISSING
            return
        }
        when (stage) {
            Stage.IDLE, Stage.READY -> { tries = 0; rally() }
            Stage.LOADING, Stage.STARTING -> if (turned || time - askedAt > STUCK) { tries = 0; rally() }
            Stage.PLAYING -> {
                val mine = ownAt(time)
                if (loaded !== part || turned && mine != null && abs(mine - wantedAt(time)) > JUMP_MS) { tries = 0; rally() }
            }
        }
    }

    /** Goes to where the other phone will be in a moment, and waits there for it. */
    private fun rally() {
        val beat = lead ?: return
        val part = parts[place]
        late.clear(); starts.clear()
        own = null
        heard = false
        lateMs = null
        instrument.fade(0f, 0)
        if (!part.isHere) {
            if (stage != Stage.IDLE) instrument.stop()
            stage = Stage.IDLE
            loaded = null
            phase = Phase.MISSING
            return
        }
        if (pace != 1.0) { pace = 1.0; instrument.setSpeed(beat.speed, beat.pitch, pace) }
        isSeek = loaded === part && stage != Stage.IDLE
        askedAt = now()
        val target = wantedAt(askedAt + startTime() + if (isSeek) seekTime else loadTime)
        phase = if (beat.playing) Phase.JOINING else Phase.PAUSED
        // The other phone is nearly through. It is better to wait for the next song.
        if (part.leftAt(target) < END_MS) { if (stage == Stage.PLAYING) instrument.pause(); if (stage != Stage.IDLE) stage = Stage.READY; return }
        goal = target.toLong().coerceAtLeast(0)
        stage = Stage.LOADING
        if (isSeek) instrument.seek(goal) else { loaded = part; instrument.load(part, after(part), goal) }
    }

    // What the instrument says.

    /** The instrument waits where it was sent. */
    fun onReady() {
        if (stage != Stage.LOADING) return
        val took = now() - askedAt
        // As long as the slowest of the last times, and a bit more.
        if (isSeek) seekTime = maxOf(took + took / 5 + 10 * MS, seekTime * 4 / 5).coerceAtMost(SLOWEST)
        else loadTime = maxOf(took + took / 5 + 20 * MS, loadTime * 4 / 5).coerceAtMost(SLOWEST)
        val beat = lead
        if (beat == null || !beat.playing || away) { stage = Stage.READY; return }
        val time = now()
        val start = time + ((goal - wantedAt(time)) / beat.speed * MS).toLong() - startTime()
        if (time - start > TOO_LATE && tries++ < MAX_TRIES) return rally()
        stage = Stage.STARTING
        instrument.start(start)
    }

    fun onStarted(at: Long) {
        if (stage != Stage.STARTING) return
        stage = Stage.PLAYING
        startedAt = at
        isFresh = true
        own = Place(goal.toDouble(), at + startTime())
        // How long a start takes here is known from last time, so it can be heard at once.
        if (instrument.output in startMs) { heard = true; instrument.fade(1f, SOON_MS) }
    }

    /** The instrument went on to the next song by itself. */
    fun onMovedOn(uid: Long) {
        val index = parts.indexOfFirst { it.uid == uid }
        if (index < 0 || stage == Stage.IDLE) return
        loaded = parts[index]
        own = null
        isFresh = false
        late.clear(); starts.clear()
        instrument.setNext(after(parts[index]))
        if (index == place) return
        place = index
        changed()
    }

    fun onHeard(uid: Long, positionMs: Double, at: Long) {
        val part = loaded ?: return
        val beat = lead ?: return
        if (stage != Stage.PLAYING || part.uid != uid || at - startedAt < SETTLE) return
        own = Place(positionMs, at)
        if (parts.getOrNull(place) !== part || beat.key != part.key || !beat.playing) return
        val wanted = wantedAt(at)
        // Around a change of songs the two phones may be in different ones.
        if (positionMs < CHANGE_MS && !isFresh || part.leftAt(positionMs) < CHANGE_MS || part.leftAt(wanted) < CHANGE_MS) return late.clear()
        late += (wanted - positionMs) / beat.speed
        starts += (at - startedAt) / 1e6 - (positionMs - goal) / beat.speed
        if (late.size > ENOUGH) { late.removeFirst(); starts.removeFirst() }
        if (late.size < ENOUGH) return
        if (late.max() - late.min() > UNSTEADY_MS) {
            // Some outputs never tell exactly. Then roughly has to do.
            if (!heard && at - startedAt > PATIENCE) appear()
            return
        }
        if (isFresh) {
            isFresh = false
            val took = starts.median()
            if (took in 0.0..MAX_START_MS) startMs[instrument.output] = startMs[instrument.output]?.let { (it + took) / 2 } ?: took
        }
        val now = late.median()
        lateMs = now
        if (abs(now) > (if (heard) JUMP_MS else NEAR_MS) && tries < MAX_TRIES) { tries++; return rally() }
        if (abs(now) <= NEAR_MS) tries = 0
        val wish = if (abs(now) < (if (pace == 1.0) CALM_MS else CALM_MS / 2)) 1.0 else 1 + (now / GLIDE_MS).coerceIn(-MAX_PACE, MAX_PACE)
        if (abs(wish - pace) > 0.0003 || wish == 1.0 && pace != 1.0) { pace = wish; instrument.setSpeed(beat.speed, beat.pitch, pace) }
        if (!heard && (abs(now) <= NEAR_MS || tries >= MAX_TRIES)) appear()
        phase = if (abs(now) <= IN_STEP_MS) Phase.IN_STEP else Phase.JOINING
    }

    private fun appear() { heard = true; instrument.fade(1f, APPEAR_MS) }

    /** The instrument has nothing left to play. */
    fun onFinished() { if (stage == Stage.PLAYING) { stage = Stage.IDLE; loaded = null; own = null } }

    fun onFailed(uid: Long) {
        val index = parts.indexOfFirst { it.uid == uid }
        if (index < 0) return
        parts = parts.toMutableList().apply { this[index] = parts[index].run { Part(this.uid, key, false, durationMs, media) } }
        if (loaded?.uid == uid) { loaded = null; stage = Stage.IDLE; own = null }
        if (index == place) phase = Phase.MISSING
        changed()
    }

    /** The files are gone, or are about to go. */
    fun onStopped() { loaded = null; stage = Stage.IDLE; own = null }

    private companion object {
        const val MS = 1_000_000L
        const val HISTORY = 5
        const val MEMORY = 8
        const val ENOUGH = 5
        const val MAX_TRIES = 4
        /** Close to the end of a song nothing is measured and nobody jumps. */
        const val CHANGE_MS = 1500.0
        const val OVERDUE_MS = 900.0
        const val END_MS = 1000.0
        /** Delays above this are heard as an echo. While music is heard, only then it is worth an interruption. */
        const val JUMP_MS = 50.0
        const val NEAR_MS = 25.0
        const val IN_STEP_MS = 30.0
        const val CALM_MS = 3.0
        const val UNSTEADY_MS = 25.0
        const val MAX_START_MS = 1500.0
        /** A delay shrinks to a third in this time. */
        const val GLIDE_MS = 2500.0
        /** The resampler of mpv adjusts itself smoothly up to one percent. */
        const val MAX_PACE = 0.009
        const val SOON_MS = 120L
        const val APPEAR_MS = 500L
        /** Android needs a while after a start until it knows its own delay. */
        const val SETTLE = 500 * MS
        const val PATIENCE = 5000 * MS
        const val TOO_LATE = 15 * MS
        const val SLOWEST = 2000 * MS
        const val STUCK = 6000 * MS
    }
}

internal fun List<Double>.median(): Double = sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }
