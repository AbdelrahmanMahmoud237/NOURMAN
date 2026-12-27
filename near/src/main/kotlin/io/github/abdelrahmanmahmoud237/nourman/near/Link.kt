// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** A connection to another phone, however it came about. [address] finds that phone again, if it is known. */
class Pipe(val input: InputStream, val output: OutputStream, val address: String?, val close: () -> Unit)

/**
 * Carries messages over a [Pipe]. Files wait for everything else, piece by piece, because music that plays together cannot wait for them.
 * That would not help if hundreds of kilobytes already lay in the buffers of the radio, so only [window] bytes of files are ever on the way.
 * The time of a [Message.Probe] and [Message.Echo] is written down at the last moment.
 */
internal class Link(private val pipe: Pipe, private val now: () -> Long, private val listener: Listener) {
    /** Both are called on the thread that reads. Taking long there slows the other phone down, which is right for files. */
    interface Listener {
        /** [at] is when the message had arrived. */
        fun onMessage(link: Link, message: Message, at: Long)
        fun onClosed(link: Link)
    }

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val urgent = ArrayDeque<Message>()
    private var bulk: Message? = null
    private var underway = 0
    private var quietUntil = 0L
    private var ending = false
    /** Bytes of files that may be on the way. A large one is faster, a small one lets everything else through sooner. */
    @Volatile var window = WINDOW
    @Volatile var closed = false; private set
    /** When something was heard from the other phone for the last time. */
    @Volatile var heardAt = now(); private set
    val address get() = pipe.address

    fun start() {
        thread(name = "nourman-near-write", isDaemon = true) { write() }
        thread(name = "nourman-near-read", isDaemon = true) { read() }
    }

    /** Never waits. */
    fun send(message: Message) = lock.withLock { if (!ending && !closed) { urgent += message; changed.signalAll() } }

    /** Waits until the radio took it. Returns false if the connection is gone. Not for the main thread. */
    fun sendSlowly(message: Message): Boolean = lock.withLock {
        while (bulk != null && !closed) changed.await()
        if (closed) return false
        bulk = message
        changed.signalAll()
        while (bulk === message && !closed) changed.await()
        !closed
    }

    /** Bytes of files that were sent, but did not arrive yet as far as known. */
    val unconfirmed: Int get() = lock.withLock { underway }

    /** Says what is left to say, and hangs up. */
    fun end() = lock.withLock { ending = true; changed.signalAll() }

    fun close() {
        lock.withLock { if (closed) return; closed = true; changed.signalAll() }
        quietly(pipe.close)
    }

    private fun next(): Message? = lock.withLock {
        while (true) {
            if (closed) return null
            urgent.removeFirstOrNull()?.let { return it }
            if (ending) return null
            val quiet = quietUntil - now()
            val fits = bulk !is Message.Chunk || underway < window
            if (bulk != null && fits && quiet <= 0) return bulk
            if (bulk != null && fits) changed.awaitNanos(quiet) else changed.await()
        }
        @Suppress("UNREACHABLE_CODE") null
    }

    private fun write() {
        try {
            val out = DataOutputStream(BufferedOutputStream(pipe.output, Wire.CHUNK + 64))
            while (true) {
                val message = next() ?: break
                val timed = when (message) {
                    is Message.Probe -> message.copy(sent = now()).also { if (it.quiet) lock.withLock { quietUntil = it.sent + QUIET } }
                    is Message.Echo -> message.copy(answered = now())
                    else -> message
                }
                // Before it is written, because it can be confirmed before this thread gets on.
                if (message is Message.Chunk) lock.withLock { underway += message.size }
                Wire.write(out, timed)
                out.flush()
                lock.withLock { if (bulk === message) { bulk = null; changed.signalAll() } }
            }
            // Hanging up at once could swallow the last words, and a busy phone needs a while to read them. Usually it hangs up first.
            awaitClosed(LAST_WORDS_MS)
        } catch (_: IOException) { } catch (_: InterruptedException) { }
        close()
    }

    private fun read() {
        try {
            val input = DataInputStream(BufferedInputStream(pipe.input, Wire.CHUNK + 64))
            var taken = 0
            while (!closed) {
                val message = Wire.read(input)
                val at = now()
                heardAt = at
                when (message) {
                    null -> Unit
                    is Message.Probe -> {
                        if (message.quiet) lock.withLock { quietUntil = at + QUIET }
                        send(Message.Echo(message.sent, at, 0))
                    }
                    is Message.Took -> lock.withLock { underway = (underway - message.bytes).coerceAtLeast(0); changed.signalAll() }
                    is Message.Chunk -> {
                        listener.onMessage(this, message, at)
                        // Only now, so that a slow memory card slows down the other phone.
                        taken += message.size
                        if (taken >= CONFIRM) { send(Message.Took(taken)); taken = 0 }
                    }
                    else -> listener.onMessage(this, message, at)
                }
            }
        } catch (_: IOException) { } // also the end of the stream
        close()
        listener.onClosed(this)
    }

    /** Waits until it is closed, but not longer than [ms]. */
    fun awaitClosed(ms: Long): Boolean = lock.withLock {
        var left = TimeUnit.MILLISECONDS.toNanos(ms)
        while (!closed && left > 0) left = changed.awaitNanos(left)
        closed
    }

    companion object {
        const val WINDOW = 64 * 1024
        const val SMALL_WINDOW = 24 * 1024
        private const val CONFIRM = 12 * 1024
        private const val QUIET = 250_000_000L
        private const val LAST_WORDS_MS = 1000L
    }
}

/** For closing things that may be broken already. */
internal inline fun quietly(block: () -> Unit) { try { block() } catch (_: Exception) { } }
