// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RATE = 8000
/** Every frame carries its own number, so that a test can see which one is heard. */
private fun numbered(from: Long, frames: Int) = FloatArray(frames) { (from + it + 1).toFloat() }

/** Moving sound for one output, without threads or time. */
class FeedTest {
    private val ring = Ring(1, 20_000)
    private val feed = Feed(ring, RATE)

    private fun take(frames: Int): FloatArray {
        val out = FloatArray(frames)
        var n = 0
        while (n < frames) {
            val block = FloatArray(minOf(160, frames - n))
            val got = feed.fill(block, block.size)
            if (got == 0) break
            block.copyInto(out, n, 0, got)
            n += got
        }
        return out.copyOf(n)
    }

    @Test fun soundPassesUnchanged() {
        ring.write(numbered(0, 1000), 0, 1000)
        feed.start(0, 0)
        assertArrayEquals(numbered(0, 1000), take(5000), 0f)
        assertEquals(1000L, feed.written)
        assertEquals("nothing is left", 0, feed.fill(FloatArray(10), 10))
    }

    @Test fun theRingKeepsTheLatestSound() {
        repeat(7) { ring.write(numbered(it * 5000L, 5000), 0, 5000) }
        assertEquals(15_000L, ring.start)
        assertEquals(35_000L, ring.end)
        val out = FloatArray(3)
        ring.read(19_999, out, 0, 3) // across the end of the memory
        assertArrayEquals(numbered(19_999, 3), out, 0f)
        feed.start(0, 0)
        feed.fill(out, 3)
        assertArrayEquals("an output that was away goes on with what is there", numbered(15_000, 3), out, 0f)
    }

    @Test fun silenceComesFirst() {
        ring.write(numbered(0, 100), 0, 100)
        feed.start(0, 40)
        assertArrayEquals(FloatArray(40) + numbered(0, 60), take(100), 0f)
        assertEquals(60L, feed.position)
        assertEquals(100L, feed.written)
    }

    @Test fun largeMovesAreCut() {
        ring.write(numbered(0, 8000), 0, 8000)
        feed.start(0, 0)
        take(100)
        feed.move(2000)
        assertTrue(feed.busy)
        val out = take(400)
        assertArrayEquals("after two edges of 40 frames it is 2000 further", numbered(2180, 320), out.copyOfRange(80, 400), 0f)
        assertTrue("fades out", out[39] < 0.02f * 140 && out[0] > 0.9f * 101)
        assertTrue("fades in", out[40] < 0.02f * 2141 && out[79] > 0.9f * 2180)

        feed.move(-1000)
        assertArrayEquals(FloatArray(1000), take(1040).copyOfRange(40, 1040), 0f)
        assertArrayEquals(numbered(2580, 100), take(140).copyOfRange(40, 140), 0f)
        assertTrue(!feed.busy)
    }

    /** A curve that is stretched stays the same curve: no steps, and at the end every frame is exactly itself again. */
    @Test fun smallMovesAreSmooth() {
        for (by in listOf(80L, -80L)) {
            val tone = FloatArray(20_000) { sin(it * 0.3f) }
            val ring = Ring(1, 40_000).apply { write(tone, 0, 20_000) }
            val feed = Feed(ring, RATE)
            feed.start(0, 0)
            feed.move(by)
            val out = FloatArray(19_000)
            for (i in 0 until out.size step 100) { val block = FloatArray(100); assertEquals(100, feed.fill(block, 100)); block.copyInto(out, i) }
            val length = 80 * Feed.GLIDE_PART
            for (i in 1 until minOf(length, out.size)) {
                val ideal = sin((i * (1 + by.toDouble() / length)) * 0.3).toFloat()
                assertEquals("frame $i", ideal, out[i], 0.01f)
            }
        }
    }

    @Test fun afterASmallMoveNothingIsChangedAnyMore() {
        ring.write(numbered(0, 20_000), 0, 20_000)
        feed.start(0, 0)
        feed.move(20)
        take(20 * Feed.GLIDE_PART)
        assertTrue(!feed.busy)
        assertArrayEquals(numbered(20L * Feed.GLIDE_PART + 20, 500), take(500), 0f)
    }

    @Test fun aSmallMoveAtTheEndDoesNotGetStuck() {
        ring.write(numbered(0, 300), 0, 300)
        feed.start(0, 0)
        feed.move(30)
        val out = take(400)
        assertTrue("${out.size}", out.size in 296..300)
        assertEquals(300f, out.last(), 1f)
    }
}

class StartClockTest {
    private val clock = StartClock(RATE)

    @Test fun findsTheBeginning() {
        assertNull(clock.first)
        for (i in 1L..9) clock.add(i * 800, 5_000_000_000 + i * 100_000_000 + (if (i % 4 == 0L) 90_000_000 else (i % 3) * 1_000_000))
        assertEquals(5_001_000_000.0, clock.first!!.toDouble(), 1_500_000.0)
    }

    /** Right after the start many devices say nothing useful. */
    @Test fun waitsUntilTheStampsAgree() {
        for (i in 1L..6) clock.add(i * 800, i * 100_000_000 + i * 20_000_000)
        assertNull(clock.first)
        for (i in 7L..20) clock.add(i * 800, i * 100_000_000 + 120_000_000)
        assertEquals(120_000_000L, clock.first)
    }
}

/** A device that plays what is written to it, [delayMs] after it left the buffer. Its clock is [ppm] too fast. */
internal class Fake(
    override val key: String, private val delayMs: Int, private val ppm: Int = 0, private val jitterMs: Int = 0, private val wrong: Boolean = false, bufferMs: Int = 100,
) : Sink {
    private val lock = ReentrantLock()
    private val buffer = RATE * bufferMs / 1000
    private var written = 0L
    private var taken = 0L
    var startedAt = 0L; private set
    private var playing = false
    private var stamps = 0
    @Volatile var broken = false
    @Volatile var level = 1f
    @Volatile var released = false
    /** When each number was heard, and with what volume. Written on the threads of the split. */
    val heard = ArrayList<Triple<Long, Float, Float>>()

    private fun advance() {
        if (playing && startedAt > 0) taken = minOf(written, (System.nanoTime() - startedAt) * (1_000_000 + ppm) / 1_000_000 * RATE / 1_000_000_000)
    }

    override fun play() = lock.withLock { playing = true }
    override fun pause() = lock.withLock { advance(); playing = false }
    override fun flush() = lock.withLock { check(!playing); synchronized(heard) { repeat((written - taken).toInt()) { heard.removeAt(heard.lastIndex) } }; written = 0; taken = 0; startedAt = 0 }
    override fun release() { released = true }

    override fun write(samples: FloatArray, offset: Int, frames: Int): Int {
        while (true) {
            if (broken) return -6
            lock.withLock {
                advance()
                val room = minOf(frames, (buffer - (written - taken)).toInt())
                if (room > 0 || !playing) {
                    // Like Android: it starts when the buffer is full.
                    if (startedAt == 0L && playing && written + room >= buffer) startedAt = System.nanoTime()
                    val at = if (startedAt == 0L) System.nanoTime() else startedAt
                    synchronized(heard) {
                        for (i in 0 until room) heard += Triple(at + (written + i) * 1_000_000_000 / RATE * 1_000_000 / (1_000_000 + ppm) + delayMs * 1_000_000L, samples[offset + i], level)
                    }
                    written += room
                    return room
                }
            }
            Thread.sleep(1)
        }
    }

    override fun head() = lock.withLock { advance(); taken }
    override fun stamp(): Sink.Stamp? = lock.withLock {
        advance()
        if (taken == 0L) return null
        val noise = if (jitterMs == 0) 0 else ((stamps++ * 7) % (2 * jitterMs + 1) - jitterMs) * 1_000_000L
        Sink.Stamp(taken, startedAt + taken * 1_000_000_000 / RATE * 1_000_000 / (1_000_000 + ppm) + delayMs * 1_000_000L + noise)
    }
    /** Like Android: it counts for everything that is still in the buffer. */
    override fun setVolume(volume: Float) = lock.withLock {
        advance()
        level = volume
        synchronized(heard) { for (i in heard.size - (written - taken).toInt() until heard.size) heard[i] = heard[i].copy(third = volume) }
    }
    override fun arrived() = !wrong

    fun heardAfter(nanos: Long) = synchronized(heard) { heard.filter { it.first > nanos && it.first < System.nanoTime() - 50_000_000 } }
}

/** Several outputs with threads and real time. The tests are in two classes, so that they can wait at the same time. */
internal abstract class Splitting {
    protected val volumes = HashMap<String, Float>()
    protected val trims = HashMap<String, Int>()
    protected val startups = HashMap<String, Int>()
    protected val lost = ArrayList<Pair<String, Boolean>>()
    private val tuning = object : Tuning {
        override fun volume(key: String) = volumes[key] ?: 1f
        override fun trimMs(key: String) = trims[key] ?: 0
        override fun startupMs(key: String) = startups[key] ?: 90
        override fun isKnown(key: String) = key in startups
        override fun onMeasured(key: String, startupMs: Int) { startups[key] = startupMs }
        override fun onPlaying(key: String, lateMs: Int?) = Unit
        override fun onLost(key: String, refused: Boolean) { synchronized(lost) { lost += key to refused } }
    }
    protected lateinit var split: Split
    @Volatile private var feeding = true
    protected var next = 0L
    private var feeder: Thread? = null

    protected fun start(first: Sink) { split = Split(first, RATE, 1, RATE / 10, tuning) }

    /** Writes like mpv: whole pieces, and again from 0 after a jump. */
    protected fun feed() {
        feeder = thread {
            while (feeding) {
                val piece = numbered(next, 800)
                if (split.write(piece, 800)) next += 800 else if (feeding) next = 0
            }
        }
    }

    @After fun stop() {
        feeding = false
        split.release()
        feeder?.join(1000)
    }

    /** How much later [b] lets the same frames be heard than [a], in milliseconds. */
    protected fun apart(a: Fake, b: Fake, since: Long): List<Double> {
        val first = a.heardAfter(since).filter { it.second > 0 && it.third > 0 }.associate { it.second to it.first }
        return b.heardAfter(since).filter { it.second > 0 && it.third > 0 }.mapNotNull { (at, frame) -> first[frame]?.let { (at - it) / 1e6 } }
    }

    protected fun assertTogether(a: Fake, b: Fake, since: Long, within: Double, wanted: Double = 0.0) {
        val all = apart(a, b, since)
        assertTrue("both are heard: ${all.size}", all.size > 200)
        assertTrue("apart by ${all.min()} to ${all.max()} ms", all.all { abs(it - wanted) < within })
    }

    /** The threads of a busy computer do not begin at the same moment. This is no fault of the player, and it is corrected soon after. */
    protected fun assertTogetherFromTheStart(a: Fake, b: Fake, since: Long) {
        val all = apart(a, b, since)
        val begin = (b.startedAt - a.startedAt) / 1e6
        assertTrue("both are heard: ${all.size}", all.size > 200)
        assertTrue("apart by ${all.min()} to ${all.max()} ms, began $begin ms apart", all.all { it > minOf(0.0, begin) - 10 && it < maxOf(0.0, begin) + 10 })
    }

    protected fun assertEveryFrameOnce(output: Fake) {
        val frames = output.heardAfter(0).map { it.second }.filter { it > 0 }
        val wrong = frames.indices.firstOrNull { frames[it] != it + 1f } ?: return
        throw AssertionError("${output.key}, frame ${wrong + 1} of ${frames.size}: ${frames.subList(maxOf(0, wrong - 2), minOf(frames.size, wrong + 4))}")
    }

    protected fun sleep(ms: Long) = Thread.sleep(ms)
}

/** How outputs come together. */
internal class SplitTest : Splitting() {
    /** Earbuds that take a quarter of a second longer than the loudspeaker. Nobody told the player before. */
    @Test fun outputsWithDifferentDelaysAreHeardTogether() {
        val phone = Fake("phone", 40)
        val buds = Fake("buds", 290, jitterMs = 4, bufferMs = 250)
        start(phone)
        split.add(buds)
        split.play()
        feed()
        sleep(2600)
        val now = System.nanoTime()
        assertTogether(phone, buds, now - 700_000_000, within = 10.0)
        assertTrue("earbuds were silent until they were in step", apart(phone, buds, 0).all { abs(it) < 10 })
        assertEveryFrameOnce(phone)
        assertEquals("what was learned", 290.0, startups["buds"]!!.toDouble(), 30.0)

        // The next start knows the delays, so nobody has to wait.
        split.pause()
        sleep(150)
        val again = System.nanoTime()
        split.play()
        sleep(1100)
        // What was on its way to the earbuds before the pause is heard until then.
        assertTogetherFromTheStart(phone, buds, again + 300_000_000)
    }

    /** Only one of them was ever measured. What is guessed about the other one would be heard as an echo. */
    @Test fun nobodyHearsAGuess() {
        startups["buds"] = 290
        val phone = Fake("phone", 240)
        val buds = Fake("buds", 290)
        start(phone)
        split.add(buds)
        split.play()
        feed()
        sleep(2000)
        assertTogether(phone, buds, 0, within = 10.0)
        assertEveryFrameOnce(phone)
        assertEquals("what was learned", 240.0, startups["phone"]!!.toDouble(), 30.0)
    }

    /** The next song has another format, so everything is made anew. What was learned about the outputs still counts. */
    @Test fun aKnownOutputIsHeardFromTheFirstNote() {
        startups["phone"] = 40
        startups["buds"] = 290
        val phone = Fake("phone", 40)
        val buds = Fake("buds", 290)
        start(phone)
        split.add(buds)
        split.play()
        feed()
        sleep(1100)
        assertEquals("nothing is missing", 1f, buds.heardAfter(0).first { it.second > 0 && it.third > 0 }.second)
        assertTogetherFromTheStart(phone, buds, 0)
    }

    /** mpv waits for its thread, and that thread must not wait for sound that nobody will hear. */
    @Test fun nobodyWaitsForSoundThatHasEnded() {
        start(Fake("phone", 40))
        val writer = thread { repeat(30) { split.write(numbered(0, 800), 800) } }
        sleep(100)
        assertTrue("waits for the start", writer.isAlive)
        split.release()
        writer.join(1000)
        assertTrue(!writer.isAlive && !split.write(numbered(0, 800), 800))
    }

    /** The one that keeps the time can also be the slower one. */
    @Test fun anOutputCanJoinMusicThatPlays() {
        val buds = Fake("buds", 250)
        start(buds)
        split.play()
        feed()
        sleep(700)
        val phone = Fake("phone", 30)
        split.add(phone)
        sleep(2000)
        assertTogether(buds, phone, System.nanoTime() - 600_000_000, within = 6.0)
        assertEveryFrameOnce(buds)
        split.remove("phone")
        assertTrue(phone.released)
        assertEquals(listOf("buds"), split.keys)
    }

    @Test fun theUserCanMoveAnOutput() {
        val phone = Fake("phone", 40)
        val buds = Fake("buds", 60)
        trims["buds"] = 120
        start(phone)
        split.add(buds)
        split.play()
        feed()
        sleep(1800)
        assertTogether(phone, buds, System.nanoTime() - 500_000_000, within = 9.0, wanted = 120.0)
        trims["buds"] = -90
        volumes["phone"] = 0.5f
        split.look()
        sleep(1200)
        assertTogether(phone, buds, System.nanoTime() - 500_000_000, within = 3.0, wanted = -90.0)
        assertEquals(0.5f, phone.level, 0f)
    }
}

/** What happens to them while music plays. */
internal class SplitChangesTest : Splitting() {
    /** Two clocks are never the same. This one is worse than any real one. */
    @Test fun aClockThatRunsAwayIsHeld() {
        val phone = Fake("phone", 40)
        val usb = Fake("usb", 40, ppm = 2500)
        start(phone)
        split.add(usb)
        split.play()
        feed()
        sleep(7000)
        val all = apart(phone, usb, System.nanoTime() - 5_500_000_000)
        assertTrue("apart by ${all.min()} to ${all.max()} ms, without help it would be 17", all.all { abs(it) < 12.5 })
    }

    @Test fun aPauseLosesNothing() {
        val phone = Fake("phone", 40)
        val buds = Fake("buds", 200)
        start(phone)
        split.add(buds)
        split.play()
        feed()
        sleep(1500)
        split.pause()
        val at = split.source(0)
        sleep(200)
        assertEquals("stands still", at, split.source(5000))
        split.play()
        sleep(700)
        for (output in listOf(phone, buds)) {
            val frames = synchronized(output.heard) { output.heard.map { it.second } }.filter { it == it.toLong().toFloat() && it > 0 }
            val steps = frames.zipWithNext { a, b -> b - a }.filter { it > 1 && it != 1f }
            assertTrue("${output.key} misses frames: $steps", output === buds || steps.isEmpty())
        }
        assertTrue(split.source(Int.MAX_VALUE.toLong()) > at)
    }

    @Test fun afterAJumpOnlyNewSoundIsHeard() {
        val phone = Fake("phone", 40)
        val buds = Fake("buds", 200)
        start(phone)
        split.add(buds)
        split.play()
        feed()
        sleep(1200)
        split.pause()
        split.flush()
        assertEquals(0L, split.source(77))
        val at = System.nanoTime()
        split.play()
        sleep(900)
        for (output in listOf(phone, buds)) {
            val frames = output.heardAfter(at + 200_000_000).map { it.second }.filter { it > 0 }
            assertTrue("${output.key} begins with ${frames.first()}", frames.first() < 200 && frames.max() < 800 * 12)
        }
    }

    /** From one output to two while music plays, as when the user switches the second one on. */
    @Test fun takesOverWithoutAGap() {
        val phone = Fake("phone", 40)
        phone.play()
        val direct = thread { var at = 0L; while (at < 4000) at += phone.write(numbered(at, 100), 0, minOf(100, (4000 - at).toInt())) }
        direct.join()
        start(phone)
        next = 4000
        split.takeOver(4000)
        feed()
        val buds = Fake("buds", 200)
        split.add(buds)
        sleep(2000)
        assertEveryFrameOnce(phone)
        assertTogether(phone, buds, System.nanoTime() - 500_000_000, within = 6.0)
        assertEquals("mpv sees the frames that it counted itself", 5000L, split.source(5000))

        // Nobody knows yet how long the first one needs to start, because it played already.
        split.pause()
        sleep(300)
        val again = System.nanoTime()
        split.play()
        sleep(1600)
        assertTogether(phone, buds, again, within = 10.0)
    }

    @Test fun anOutputThatDisappearsDoesNotStopTheOthers() {
        val phone = Fake("phone", 40)
        val buds = Fake("buds", 100)
        val elsewhere = Fake("elsewhere", 40, wrong = true)
        start(phone)
        split.add(buds)
        split.add(elsewhere)
        split.play()
        feed()
        sleep(900)
        buds.broken = true
        sleep(1000)
        assertEquals(listOf("phone"), split.keys)
        assertEquals(setOf("buds" to false, "elsewhere" to true), synchronized(lost) { lost.toSet() })
        assertTrue(buds.released && elsewhere.released)
        assertTrue("never heard where it does not belong", synchronized(elsewhere.heard) { elsewhere.heard.all { it.third == 0f } })
        assertEveryFrameOnce(phone)
        assertTrue("goes on", phone.heardAfter(0).size > RATE)
    }
}
