// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two phones in a time of their own, which passes as fast as the computer can count. Real phones differ in all of the numbers. */
class FollowerTest {
    private val random = Random(7)
    private var time = 5_000 * MS
    private var order = 0L
    private class Event(val at: Long, val order: Long, val run: () -> Unit)
    private val events = PriorityQueue(compareBy<Event>({ it.at }, { it.order }))
    private fun at(time: Long, run: () -> Unit) { events += Event(time, order++, run) }
    private fun after(ms: Double, run: () -> Unit) = at(time + (ms * MS).toLong(), run)
    private fun jitter(ms: Double) = (random.nextDouble() * 2 - 1) * ms

    /** Music as it is really heard. */
    private open inner class Sound(val ppm: Double) {
        var positionMs = 0.0
        private var since = time
        var rate = 0.0
        fun now() = positionMs + (time - since) / 1e6 * rate * (1 + ppm / 1e6)
        fun change(position: Double = now(), rate: Double = this.rate) { positionMs = position; since = time; this.rate = rate }
    }

    /** The phone that leads. */
    private inner class Lead(val songs: List<Double>, var repeat: Boolean = false) : Sound(ppm = 30.0) {
        var index = 0
        var playing = false
        private val pulse = Pulse()
        private var turns = 0
        var speed = 1f
        private fun keys() = if (repeat) List(6) { index } else (index until songs.size).take(6)

        fun turn() {
            pulse.turn(time)
            val turn = ++turns
            // The queue, and what is measured until the first beat makes sense.
            val keys = keys()
            send { follower.program(keys.map { part(it.toLong()) }) }
            fun look() {
                if (turn != turns) return
                val beat = if (!playing) pulse.paused(index.toLong(), now(), time, speed, 1f)
                else pulse.playing(index.toLong(), now() + jitter(4.0) + if (time < unsure) 25.0 else 0.0, time, speed, 1f)
                if (beat != null) send { follower.beat(beat) }
                if (playing) after(if (beat == null) 50.0 else 1000.0, ::look)
            }
            look()
        }

        private var unsure = 0L
        fun play() { playing = true; unsure = time + 900 * MS; change(rate = 0.0); after(110.0) { if (playing) change(rate = speed.toDouble()) }; turn() }
        fun pause() { playing = false; change(rate = 0.0); turn() }
        fun goTo(index: Int, position: Double) { this.index = index; change(position, 0.0); if (playing) play() else turn() }
        /** Songs follow each other without a gap. */
        fun pass() {
            if (playing && now() >= songs[index]) {
                val over = now() - songs[index]
                if (repeat || index < songs.lastIndex) { if (!repeat) index++; change(over); turn() } else { playing = false; change(rate = 0.0); turn() }
            }
        }
    }

    /** Messages take a while, but keep their order. */
    private var lastArrival = 0L
    private fun send(deliver: () -> Unit) {
        lastArrival = maxOf(lastArrival, time + ((12 + random.nextDouble() * 40) * MS).toLong())
        at(lastArrival, deliver)
    }

    /** The phone that follows, with the faults of real ones. */
    private inner class Own(val songs: List<Double>, ppm: Double = -40.0) : Sound(ppm), Instrument {
        override var output = "phone"
        override var usualStartMs = 150
        override var trimMs = 0
        var startMs = 210.0
        var openMs = 90.0
        var volume = 0f
        private var part: Part? = null
        private var next: Part? = null
        private var turn = 0
        private var steady = 0L
        private var speed = 1.0
        var loads = 0
        var seeks = 0

        override fun load(part: Part, next: Part?, positionMs: Long) {
            check(part.isHere) { "This song is not here" }
            loads++
            this.part = part; this.next = next
            change(positionMs.toDouble(), 0.0)
            val turn = ++turn
            after(openMs + random.nextDouble() * 60) { if (turn == this.turn) follower.onReady() }
        }
        override fun seek(positionMs: Long) {
            seeks++
            change(positionMs.toDouble(), 0.0)
            val turn = ++turn
            after(30 + random.nextDouble() * 40) { if (turn == this.turn) follower.onReady() }
        }
        override fun setNext(next: Part?) { this.next = next }
        override fun start(at: Long) {
            val turn = ++turn
            at(maxOf(at, time) + (random.nextDouble() * 2 * MS).toLong()) {
                if (turn != this.turn) return@at
                val began = time
                steady = time + 450 * MS
                after(startMs + jitter(3.0)) { if (turn == this.turn) change(rate = speed) }
                follower.onStarted(began)
            }
        }
        override fun pause() { turn++; change(rate = 0.0) }
        override fun stop() { turn++; part = null; change(rate = 0.0) }
        override fun setSpeed(speed: Float, pitch: Float, pace: Double) {
            check(abs(pace - 1) <= 0.0091)
            // What lies in the buffers already is heard as it was.
            after(150.0) { this.speed = speed * pace; if (rate > 0) change(rate = this.speed) }
        }
        override fun fade(to: Float, ms: Long) { volume = to }
        override fun measure() {
            val part = part ?: return
            val wrong = if (time < steady) 40.0 else 0.0
            val said = now() + jitter(5.0) + wrong
            val at = time
            after(2.0) { follower.onHeard(part.uid, said, at) }
        }
        fun pass() {
            val part = part ?: return
            if (rate <= 0 || now() < songs[part.key.toInt()]) return
            val over = now() - songs[part.key.toInt()]
            val then = next
            this.part = then
            next = null
            if (then == null) { change(rate = 0.0); follower.onFinished() } else { change(over); follower.onMovedOn(then.uid) }
        }
    }

    private var uid = 1L
    private var missing = emptySet<Long>()
    private fun part(key: Long) = Part(uid++, key, key !in missing, lead.songs[key.toInt()].toLong())
    private lateinit var lead: Lead
    private lateinit var own: Own
    private val follower: Follower by lazy { Follower(own, { time }, {}) }

    private fun begin(vararg seconds: Int, repeat: Boolean = false) {
        lead = Lead(seconds.map { it * 1000.0 }, repeat)
        own = Own(lead.songs)
    }

    /** What was heard while it ran: how long there was sound, and the worst delay of all moments in which there was. */
    private class Heard(val soundMs: Int, val worst: Double, val firstSound: Int?)

    private fun run(ms: Int): Heard {
        val end = time + ms * MS
        val begun = time
        var sound = 0
        var worst = 0.0
        var first: Int? = null
        while (time < end) {
            // The tick of the app comes every 200 ms, the ears of the test are quicker.
            if (time / MS % 200 == 0L) follower.tick()
            while (events.isNotEmpty() && events.peek()!!.at <= time) events.poll()!!.run()
            lead.pass()
            own.pass()
            if (own.volume > 0 && own.rate > 0 && lead.playing) {
                sound++
                if (first == null) first = ((time - begun) / MS).toInt()
                val key = follower.parts.getOrNull(follower.place)?.key
                if (key == lead.index.toLong() && own.now() > 100 && lead.now() > 100) worst = maxOf(worst, abs(own.now() + own.trimMs - lead.now()))
            }
            time += MS
        }
        return Heard(sound, worst, first)
    }

    private fun lateMs() = lead.now() - own.now()

    @Test fun joinsInTheMiddleOfASong() {
        begin(200, 200)
        lead.goTo(0, 60_000.0)
        lead.play()
        val joining = run(6_000)
        assertTrue("heard after ${joining.firstSound} ms", joining.firstSound!! in 300..4000)
        assertTrue("while it became audible it was off by ${joining.worst} ms", joining.worst < 40)
        run(6_000)
        val then = run(20_000)
        assertEquals(Phase.IN_STEP, follower.phase)
        assertEquals("no interruption", 20_000, then.soundMs)
        assertTrue("off by ${then.worst} ms", then.worst < 12)
        assertTrue("says ${follower.lateMs}, is ${lateMs()}", abs(follower.lateMs!! - lateMs()) < 8)
    }

    @Test fun songsFollowEachOtherWithoutInterruption() {
        begin(20, 15, 18, 30)
        lead.play()
        run(12_000)
        val heard = run(50_000)
        assertEquals(50_000, heard.soundMs)
        assertTrue("off by ${heard.worst} ms", heard.worst < 20)
        assertEquals(3L, follower.parts[follower.place].key)
        assertEquals("everything was opened once and corrected at most twice", true, own.loads == 1 && own.seeks <= 2)
    }

    @Test fun comesBackQuicklyAfterAJump() {
        begin(300)
        lead.play()
        run(10_000)
        lead.goTo(0, 150_000.0)
        val after = run(3_000)
        assertTrue("sound for ${after.soundMs} of 3000 ms", after.soundMs > 1900)
        run(4_000)
        val then = run(5_000)
        assertTrue("off by ${then.worst} ms", then.worst < 12)
        assertEquals(5_000, then.soundMs)
    }

    @Test fun anotherSongIsHeardSoon() {
        begin(300, 300, 300)
        lead.play()
        run(10_000)
        lead.goTo(2, 0.0)
        val after = run(3_000)
        assertTrue("sound for ${after.soundMs} of 3000 ms", after.soundMs > 1700)
        run(4_000)
        assertEquals(2L, follower.parts[follower.place].key)
        assertTrue("off by ${lateMs()}", abs(lateMs()) < 12)
    }

    @Test fun pausesAndGoesOnTogether() {
        begin(300)
        lead.play()
        run(10_000)
        lead.pause()
        run(500)
        assertEquals(0.0, own.rate, 0.0)
        assertEquals(Phase.PAUSED, follower.phase)
        run(20_000)
        lead.play()
        val after = run(2_000)
        assertTrue("sound for ${after.soundMs} of 2000 ms", after.soundMs > 1000)
        run(5_000)
        assertEquals(Phase.IN_STEP, follower.phase)
        assertTrue("off by ${lateMs()}", abs(lateMs()) < 12)
    }

    @Test fun joinsWhileTheMusicIsPaused() {
        begin(300)
        lead.goTo(0, 42_000.0)
        run(2_000)
        assertEquals(Phase.PAUSED, follower.phase)
        assertEquals("the song is open already", 1, own.loads)
        lead.play()
        run(7_000)
        assertEquals(1, own.loads)
        assertEquals(Phase.IN_STEP, follower.phase)
    }

    @Test fun aMissingSongIsLeftOut() {
        missing = setOf(1)
        begin(12, 10, 60)
        lead.play()
        run(11_000)
        assertEquals(Phase.IN_STEP, follower.phase)
        run(6_000)
        assertEquals(Phase.MISSING, follower.phase)
        assertEquals("it does not run ahead", 1L, follower.parts[follower.place].key)
        run(12_000)
        assertEquals(Phase.IN_STEP, follower.phase)
        assertEquals(2L, follower.parts[follower.place].key)
        assertTrue("off by ${lateMs()}", abs(lateMs()) < 12)
    }

    @Test fun theSameSongAgainAndAgain() {
        begin(8, 100, repeat = true)
        lead.play()
        run(12_000)
        val heard = run(30_000)
        assertEquals(30_000, heard.soundMs)
        assertEquals(1, own.loads)
        assertTrue("off by ${lateMs()}", abs(lateMs()) < 20)
    }

    @Test fun anOutputThatIsMuchLater() {
        begin(300)
        own.output = "buds"
        own.usualStartMs = 350
        own.startMs = 620.0
        lead.play()
        run(9_000)
        assertEquals(Phase.IN_STEP, follower.phase)
        // The next start is right at once, because now it is known.
        lead.goTo(0, 100_000.0)
        val after = run(3_500)
        assertTrue("sound for ${after.soundMs} of 3500 ms", after.soundMs > 1700)
        run(2_000)
        assertTrue("off by ${lateMs()}", abs(lateMs()) < 15)
    }

    @Test fun whatTheListenerSaysCounts() {
        begin(300)
        lead.play()
        run(8_000)
        own.trimMs = 180
        run(8_000)
        assertEquals(180.0, lateMs(), 12.0)
        own.trimMs = -30
        run(12_000)
        assertEquals(-30.0, lateMs(), 12.0)
    }

    @Test fun aCallInterruptsOnlyThisPhone() {
        begin(300)
        lead.play()
        run(8_000)
        follower.leave()
        run(5_000)
        assertEquals(0.0, own.rate, 0.0)
        assertEquals(Phase.AWAY, follower.phase)
        assertTrue(lead.playing)
        follower.comeBack()
        run(5_000)
        assertEquals(Phase.IN_STEP, follower.phase)
        assertTrue("off by ${lateMs()}", abs(lateMs()) < 12)
    }

    @Test fun theOtherPhoneChangesTheSpeed() {
        begin(300)
        lead.play()
        run(8_000)
        lead.speed = 1.5f
        lead.change(rate = 1.5)
        lead.turn()
        run(12_000)
        assertEquals(1.5, own.rate, 0.02)
        assertTrue("off by ${lateMs()}", abs(lateMs()) < 18)
    }

    @Test fun slowPhonesLearnHowSlowTheyAre() {
        begin(300)
        own.openMs = 1_200.0
        lead.play()
        run(14_000)
        assertEquals(Phase.IN_STEP, follower.phase)
        assertTrue("off by ${lateMs()}", abs(lateMs()) < 12)
    }

    @Test fun aSongThatIsNearlyOverIsNotWorthOpening() {
        begin(30, 60)
        lead.goTo(0, 29_300.0)
        lead.play()
        run(400)
        assertEquals(0, own.loads)
        run(6_000)
        assertEquals(1L, follower.parts[follower.place].key)
        assertEquals(Phase.IN_STEP, follower.phase)
    }

    @Test fun playedSongsStayForAWhile() {
        begin(*IntArray(20) { 5 })
        lead.play()
        run(62_000)
        assertTrue(follower.place in 1..5)
        assertEquals(follower.parts[follower.place].key, lead.index.toLong())
        assertTrue(follower.parts.size <= 5 + 6)
        assertEquals("each entry is there once", follower.parts.size, follower.parts.map { it.key }.distinct().size)
    }

    private companion object { const val MS = 1_000_000L }
}
