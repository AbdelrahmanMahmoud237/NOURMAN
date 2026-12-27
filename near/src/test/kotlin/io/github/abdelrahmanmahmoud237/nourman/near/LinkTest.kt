// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import java.io.OutputStream
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkTest {
    private inner class Side(pipe: Pipe, val onMessage: (Message, Long) -> Unit = { _, _ -> }) : Link.Listener {
        val heard = Collections.synchronizedList(mutableListOf<Message>())
        val closed = CountDownLatch(1)
        val link = Link(pipe, System::nanoTime, this).also { sides += it; it.start() }
        override fun onMessage(link: Link, message: Message, at: Long) { heard += message; onMessage(message, at) }
        override fun onClosed(link: Link) = closed.countDown()
        fun await(what: String, ready: (List<Message>) -> Boolean) {
            val until = System.nanoTime() + 5_000_000_000
            while (!ready(heard.toList())) { check(System.nanoTime() < until) { "$what, but heard ${heard.size}: ${heard.takeLast(5)}" }; Thread.sleep(2) }
        }
    }
    private val sides = mutableListOf<Link>()
    @After fun close() = sides.forEach(Link::close)

    /** Whatever else this computer does makes things only slower. So the quickest of three attempts counts. */
    private fun quickest(goal: Double, measure: () -> Double): Double {
        var best = measure()
        repeat(2) { if (best >= goal) best = minOf(best, measure()) }
        return best
    }

    @Test fun `messages arrive in order`() {
        val air = Air()
        val a = Side(air.here)
        val b = Side(air.far)
        val all = (1..500).map { Message.Got(1, it, true) }
        all.forEach(a.link::send)
        b.await("all messages") { it.size == 500 }
        assertEquals(all, b.heard.toList())
    }

    @Test fun `questions for the time are answered by the connection itself`() {
        val ms = quickest(80.0) {
            val air = Air(delayMs = 20)
            val a = Side(air.here)
            val b = Side(air.far)
            a.link.send(Message.Probe(0, quiet = false))
            a.await("the answer") { it.isNotEmpty() }
            val echo = a.heard.single() as Message.Echo
            assertTrue("sent, received and answered in this order: $echo", echo.sent < echo.received && echo.received <= echo.answered)
            assertTrue(b.heard.isEmpty())
            (echo.received - echo.sent) / 1e6
        }
        assertTrue("$ms ms for a way of 20 ms", ms in 20.0..80.0)
    }

    /** What a radio with large buffers does to music that plays together, and that the window is what helps. */
    @Test fun `urgent messages do not wait behind files`() {
        fun latencyMs(window: Int): Double {
            val air = Air(bytesPerSecond = 200_000, delayMs = 5)
            val a = Side(air.here)
            val sent = LongArray(200)
            val took = Collections.synchronizedList(mutableListOf<Double>())
            val b = Side(air.far) { message, at -> if (message is Message.Got) took += (at - sent[message.index]) / 1e6 }
            a.link.window = window
            val sender = thread { val bytes = ByteArray(Wire.CHUNK); @Suppress("ControlFlowWithEmptyBody") while (a.link.sendSlowly(Message.Chunk(bytes))) { } }
            Thread.sleep(1200)
            repeat(12) { i -> sent[i] = System.nanoTime(); a.link.send(Message.Got(0, i, true)); Thread.sleep(40) }
            b.await("the messages") { it.count { m -> m is Message.Got } == 12 }
            a.link.close()
            sender.join(2000)
            return took.sorted()[took.size / 2]
        }
        val free = latencyMs(10_000_000)
        val large = latencyMs(Link.WINDOW)
        val small = latencyMs(Link.SMALL_WINDOW)
        println("Urgent messages wait: $free ms without a window, $large ms with the large one, $small ms with the small one")
        assertTrue("the test shows the problem: $free ms", free > 500)
        assertTrue("with the large window: $large ms", large < 450)
        assertTrue("with the small window: $small ms", small < 230)
    }

    @Test fun `files are as fast as the radio`() {
        val seconds = quickest(1.4) {
            val air = Air(bytesPerSecond = 2_000_000, delayMs = 10)
            val a = Side(air.here)
            val b = Side(air.far)
            val bytes = ByteArray(Wire.CHUNK)
            val start = System.nanoTime()
            repeat(200) { assertTrue(a.link.sendSlowly(Message.Chunk(bytes))) }
            b.await("all pieces") { it.size == 200 }
            ((System.nanoTime() - start) / 1e9).also { b.await("nothing more") { a.link.unconfirmed < 12 * 1024 } }
        }
        assertTrue("$seconds s for 0.8 s of radio", seconds < 1.4)
    }

    /** Handing a piece to the radio can take longer than the answer of the other phone. */
    @Test fun `pieces that were confirmed early do not take up the window`() {
        val air = Air(delayMs = 0)
        val slow = object : OutputStream() {
            override fun write(b: Int) = air.here.output.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = air.here.output.write(b, off, len)
            override fun flush() = Thread.sleep(3)
        }
        val a = Side(Pipe(air.here.input, slow, null, air.here.close))
        val b = Side(air.far)
        val sender = thread { repeat(120) { a.link.sendSlowly(Message.Chunk(ByteArray(Wire.CHUNK))) } }
        sender.join(5000)
        assertFalse("stuck after ${b.heard.size} pieces", sender.isAlive)
        b.await("all pieces") { it.size == 120 }
        b.await("nothing more on the way") { a.link.unconfirmed == 0 }
    }

    @Test fun `quiet questions hold files back`() {
        val air = Air(delayMs = 2)
        val a = Side(air.here)
        val times = Collections.synchronizedList(mutableListOf<Long>())
        Side(air.far) { message, at -> if (message is Message.Chunk) times += at }
        a.link.send(Message.Probe(0, quiet = true))
        a.await("the answer") { it.isNotEmpty() }
        val asked = System.nanoTime()
        a.link.sendSlowly(Message.Chunk(ByteArray(10)))
        val waited = (System.nanoTime() - asked) / 1e6
        assertTrue("waited $waited ms", waited in 100.0..400.0)
    }

    @Test fun `the last words are heard`() {
        val air = Air(delayMs = 30)
        val a = Side(air.here)
        val b = Side(air.far)
        a.link.send(Message.Bye)
        a.link.end()
        a.link.send(Message.Leave)
        assertTrue(b.closed.await(3, TimeUnit.SECONDS))
        assertEquals(listOf<Message>(Message.Bye), b.heard.toList())
        assertTrue(a.closed.await(3, TimeUnit.SECONDS))
    }

    @Test fun `whoever waits learns that the connection is gone`() {
        val air = Air(bytesPerSecond = 1000, buffer = 9000)
        val a = Side(air.here)
        Side(air.far)
        var result = true
        val sender = thread { @Suppress("ControlFlowWithEmptyBody") while (a.link.sendSlowly(Message.Chunk(ByteArray(Wire.CHUNK)))) { }; result = false }
        Thread.sleep(200)
        air.cut()
        sender.join(2000)
        assertFalse(result)
        assertTrue(a.closed.await(2, TimeUnit.SECONDS))
        assertFalse(a.link.sendSlowly(Message.Chunk(ByteArray(1))))
    }

    @Test fun `nonsense closes the connection`() {
        val air = Air()
        val b = Side(air.far)
        air.here.output.write(byteArrayOf(0x7f, 1, 1, 1, 5, 5))
        assertTrue(b.closed.await(2, TimeUnit.SECONDS))
    }
}
