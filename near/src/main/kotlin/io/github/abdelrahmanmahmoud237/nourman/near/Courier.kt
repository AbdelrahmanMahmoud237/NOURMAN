// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** A file of this phone that can be given away. [art] is its cover for the screens. */
class Local(val parcel: Parcel, val art: String? = null, val open: () -> InputStream?)

/** How far a transfer is. */
data class Transfer(
    val id: Long, val outgoing: Boolean, val stage: Stage,
    /** What is sent, without what the other phone has already. */
    val parcels: List<Parcel>,
    /** So many of the offered files were there already. */
    val here: Int = 0,
    val finished: Int = 0, val failed: Int = 0, val bytes: Long = 0,
    /** Null until it is known. */
    val bytesPerSecond: Long? = null,
    /** The cover of the current song, if this phone has it. */
    val art: String? = null,
) {
    enum class Stage { ASKING, RUNNING, DONE, STOPPED }

    val total: Long get() = parcels.sumOf { it.size }
    val current: Parcel? get() = if (stage == Stage.RUNNING) parcels.getOrNull(finished + failed) else null
    val fraction: Float get() = if (total == 0L) 0f else (bytes.toFloat() / total).coerceIn(0f, 1f)
    val secondsLeft: Long? get() = bytesPerSecond?.takeIf { it > 0 }?.let { (total - bytes).coerceAtLeast(0) / it }
}

/** Sends files, one after the other. [run] waits for the other phone, so it needs a thread of its own. */
internal class Sender(private val link: Link, private val id: Long, private val files: List<Local>, private val wanted: List<Int>, private val onBytes: (Long) -> Unit) {
    @Volatile private var stopped = false
    fun stop() { stopped = true }

    fun run() {
        val buffer = ByteArray(Wire.CHUNK)
        var sent = 0L
        for (index in wanted) {
            val file = files.getOrNull(index) ?: continue
            if (stopped || !link.sendSlowly(Message.File(id, index))) return
            val digest = MessageDigest.getInstance("SHA-256")
            var whole = false
            try {
                file.open()?.use { input ->
                    while (true) {
                        val size = input.read(buffer)
                        if (size < 0) { whole = true; break }
                        digest.update(buffer, 0, size)
                        if (stopped || !link.sendSlowly(Message.Chunk(buffer, size))) return
                        sent += size
                        onBytes(sent - link.unconfirmed)
                    }
                }
            } catch (_: IOException) { } catch (_: SecurityException) { } // the file is gone, and the other phone learns that it is not whole
            if (!link.sendSlowly(Message.End(index, if (whole) digest.digest() else ByteArray(0)))) return
        }
    }
}

/** Puts files on the shelf. Runs on the thread that reads the connection: when the storage is slow, the other phone has to wait. */
internal class Receiver(
    val id: Long, private val parcels: Map<Int, Parcel>, private val shelf: Shelf,
    private val onBytes: (Long) -> Unit, private val onFile: (index: Int, ok: Boolean) -> Unit,
) {
    private var index = -1
    private var place: Shelf.Place? = null
    private var digest = MessageDigest.getInstance("SHA-256")
    private var size = 0L
    private var received = 0L
    private var closed = false

    @Synchronized fun file(index: Int) {
        drop()
        this.index = -1
        val parcel = parcels[index]
        if (closed || parcel == null) return
        this.index = index
        size = 0
        digest = MessageDigest.getInstance("SHA-256")
        place = shelf.place(parcel)
    }

    @Synchronized fun chunk(chunk: Message.Chunk) {
        if (closed || index < 0) return
        received += chunk.size
        size += chunk.size
        onBytes(received)
        val to = place ?: return
        // More than was announced is not what the user agreed to.
        if (size > parcels.getValue(index).size) return drop()
        try { to.output.write(chunk.bytes, 0, chunk.size); digest.update(chunk.bytes, 0, chunk.size) } catch (_: IOException) { drop() }
    }

    @Synchronized fun end(index: Int, digest: ByteArray) {
        if (closed || index != this.index) return
        val to = place
        place = null
        this.index = -1
        val ok = to != null && size == parcels.getValue(index).size && digest.isNotEmpty() && MessageDigest.isEqual(this.digest.digest(), digest)
        val kept = if (ok) to.keep() else { to?.drop(); false }
        onFile(index, kept)
    }

    private fun drop() { place?.drop(); place = null }
    /** What is not complete is thrown away. */
    @Synchronized fun close() { closed = true; drop() }
}

/** How fast bytes come in, over the last seconds. */
internal class Pace(private val now: () -> Long) {
    private val marks = ArrayDeque<Pair<Long, Long>>()

    fun add(bytes: Long) {
        val time = now()
        if (marks.isNotEmpty() && time - marks.last().first < 200_000_000) return
        marks += time to bytes
        while (marks.size > 2 && time - marks[1].first > WINDOW) marks.removeFirst()
    }

    fun bytesPerSecond(): Long? {
        val (from, first) = marks.firstOrNull() ?: return null
        val (to, last) = marks.last()
        return if (to - from < 1_000_000_000) null else ((last - first) * 1e9 / (to - from)).toLong()
    }

    private companion object { const val WINDOW = 8_000_000_000L }
}
