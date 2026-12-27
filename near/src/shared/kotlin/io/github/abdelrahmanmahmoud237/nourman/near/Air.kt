// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * A radio connection for tests. Like the real one it takes [buffer] bytes from the app at once, sends them at [bytesPerSecond] and lets
 * each piece arrive [delayMs] later. [broken] is a phone that is out of reach: nothing arrives, but nobody says so.
 */
internal class Air(@Volatile var bytesPerSecond: Int = 10_000_000, private val delayMs: Int = 1, private val buffer: Int = 200_000) {
    @Volatile var broken = false
    private val there = Way()
    private val back = Way()

    val here = Pipe(back.input, there.output, "11:11:11:11:11:11", ::cut)
    val far = Pipe(there.input, back.output, "22:22:22:22:22:22", ::cut)
    fun cut() { there.cut(); back.cut() }

    private inner class Way {
        private inner class Piece(val bytes: ByteArray, val at: Long)
        private val lock = ReentrantLock()
        private val changed = lock.newCondition()
        private val pieces = ArrayDeque<Piece>()
        private var used = 0
        private var free = 0L
        private var isCut = false

        fun cut() = lock.withLock { isCut = true; changed.signalAll() }

        val output = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) = lock.withLock {
                while (used + len > buffer && !isCut) changed.await()
                if (isCut) throw IOException("cut")
                val now = System.nanoTime()
                free = maxOf(free, now) + len * 1_000_000_000L / bytesPerSecond
                used += len
                pieces += Piece(b.copyOfRange(off, off + len), free + delayMs * 1_000_000L)
                changed.signalAll()
            }
        }

        val input = object : InputStream() {
            private var rest = ByteArray(0)
            private var next = 0
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
            override fun read(b: ByteArray, off: Int, len: Int): Int = lock.withLock {
                while (next == rest.size) {
                    if (isCut) return -1 // as Android 17 does it
                    val piece = pieces.firstOrNull()
                    val wait = if (piece == null || broken) 50_000_000L else piece.at - System.nanoTime()
                    if (wait > 0) { changed.awaitNanos(wait); continue }
                    pieces.removeFirst()
                    used -= piece!!.bytes.size
                    changed.signalAll()
                    rest = piece.bytes
                    next = 0
                }
                val size = minOf(len, rest.size - next)
                rest.copyInto(b, off, next, next + size)
                next += size
                size
            }
        }
    }
}
