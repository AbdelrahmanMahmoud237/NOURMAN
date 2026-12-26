// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException

/**
 * A song as two phones can recognize it. [hash] and [size] belong to the file, [startMs] tells the songs in one long file apart. If the
 * other phone has the song from elsewhere, its names and its length have to do.
 */
data class Card(val hash: String, val size: Long, val startMs: Long, val title: String, val artist: String?, val album: String?, val durationMs: Long)

/** A place in the queue of the phone that leads. The same song can be there twice, with different keys. */
data class Slot(val key: Long, val song: Card)

/** A file that one phone offers to the other. */
data class Parcel(val name: String, val size: Long, val hash: String, val title: String, val artist: String?)

/** What the phone that follows would like. Both may pause and skip, but only one phone decides when. */
sealed interface Wish {
    data object Play : Wish
    data object Pause : Wish
    data object Next : Wish
    data object Previous : Wish
    data class Seek(val positionMs: Long) : Wish
}

/** What the phone that leads says about its music. [at] is the time on its own clock, in nanoseconds. */
data class Beat(
    val key: Long, val positionMs: Double, val at: Long, val playing: Boolean, val speed: Float, val pitch: Float,
    /** Measured, and not just what the player expects. */
    val exact: Boolean,
)

/** How it is going for the phone that follows. */
enum class Phase {
    /** Looks for the song or the right place in it. */
    JOINING,
    IN_STEP,
    PAUSED,
    /** The song is not on this phone. */
    MISSING,
    /** A call or another app has the sound now. */
    AWAY,
}

/** What two phones say to each other. */
internal sealed interface Message {
    data class Hello(val version: Int, val id: Long, val name: String) : Message
    /** Asks for the time. All times are nanoseconds on the clock of whoever wrote them. */
    data class Probe(val sent: Long) : Message
    data class Echo(val sent: Long, val received: Long, val answered: Long) : Message
    /** The other one shall know that this phone does not want or need the connection any more. */
    data object Bye : Message

    // Playing together.
    data class Invite(val song: Card) : Message
    data class Reply(val yes: Boolean) : Message
    data class Program(val slots: List<Slot>) : Message
    data class Tick(val beat: Beat) : Message
    data class Please(val wish: Wish) : Message
    /** [lateMs] is how much later the music is heard here. */
    data class Report(val phase: Phase, val lateMs: Double?, val missing: List<Long>) : Message
    /** Send me these. */
    data class Ask(val keys: List<Long>) : Message
    data object Leave : Message

    // Sending songs.
    /** [asked] if the other one wanted them. */
    data class Offer(val id: Long, val parcels: List<Parcel>, val asked: Boolean) : Message
    /** Empty if none is wanted. */
    data class Accept(val id: Long, val wanted: List<Int>) : Message
    data class File(val id: Long, val index: Int) : Message
    class Chunk(val bytes: ByteArray, val size: Int = bytes.size) : Message
    class End(val index: Int, val digest: ByteArray) : Message
    data class Got(val index: Int, val ok: Boolean) : Message
    data class Stop(val id: Long) : Message
}

/** Turns messages into bytes and back. What comes in is not trusted: everything has a limit. */
internal object Wire {
    const val VERSION = 1
    const val MAX_PARCELS = 1000
    const val MAX_SLOTS = 20
    const val CHUNK = 8 * 1024
    private const val MAX_FRAME = 2 * 1024 * 1024
    private const val MAX_TEXT = 300

    fun write(out: DataOutputStream, message: Message) {
        if (message is Message.Chunk) { // the only one worth not copying
            out.writeInt(message.size + 1)
            out.writeByte(CHUNK_TYPE)
            out.write(message.bytes, 0, message.size)
            return
        }
        val body = ByteArrayOutputStream()
        val type = DataOutputStream(body).body(message)
        out.writeInt(body.size() + 1)
        out.writeByte(type)
        body.writeTo(out)
    }

    /** Null for a message that only newer versions know. */
    fun read(input: DataInputStream): Message? {
        val size = input.readInt()
        if (size !in 1..MAX_FRAME) throw IOException("A message of $size bytes")
        val type = input.readByte().toInt()
        val body = ByteArray(size - 1).also(input::readFully)
        if (type == CHUNK_TYPE) return Message.Chunk(body)
        return try { DataInputStream(ByteArrayInputStream(body)).message(type) } catch (e: EOFException) { throw IOException("A message of type $type is cut off") }
    }

    private const val CHUNK_TYPE = 15

    private fun DataOutputStream.body(m: Message): Int = when (m) {
        is Message.Hello -> 1.also { writeInt(m.version); writeLong(m.id); text(m.name) }
        is Message.Probe -> 2.also { writeLong(m.sent) }
        is Message.Echo -> 3.also { writeLong(m.sent); writeLong(m.received); writeLong(m.answered) }
        is Message.Invite -> 4.also { card(m.song) }
        is Message.Reply -> 5.also { writeBoolean(m.yes) }
        is Message.Program -> 6.also { list(m.slots) { writeLong(it.key); card(it.song) } }
        is Message.Tick -> 7.also {
            m.beat.run { writeLong(key); writeDouble(positionMs); writeLong(at); writeBoolean(playing); writeFloat(speed); writeFloat(pitch); writeBoolean(exact) }
        }
        is Message.Please -> 8.also {
            writeByte(when (m.wish) { Wish.Play -> 0; Wish.Pause -> 1; Wish.Next -> 2; Wish.Previous -> 3; is Wish.Seek -> 4 })
            writeLong((m.wish as? Wish.Seek)?.positionMs ?: 0)
        }
        is Message.Report -> 9.also { writeByte(m.phase.ordinal); writeDouble(m.lateMs ?: Double.NaN); list(m.missing, ::writeLong) }
        is Message.Ask -> 10.also { list(m.keys, ::writeLong) }
        Message.Leave -> 11
        is Message.Offer -> 12.also {
            writeLong(m.id); writeBoolean(m.asked)
            list(m.parcels) { text(it.name); writeLong(it.size); text(it.hash); text(it.title); maybe(it.artist) }
        }
        is Message.Accept -> 13.also { writeLong(m.id); list(m.wanted, ::writeInt) }
        is Message.File -> 14.also { writeLong(m.id); writeInt(m.index) }
        is Message.Chunk -> error("written directly")
        is Message.End -> 16.also { writeInt(m.index); list(m.digest.toList()) { writeByte(it.toInt()) } }
        is Message.Got -> 17.also { writeInt(m.index); writeBoolean(m.ok) }
        is Message.Stop -> 18.also { writeLong(m.id) }
        Message.Bye -> 19
    }

    private fun DataInputStream.message(type: Int): Message? = when (type) {
        1 -> Message.Hello(readInt(), readLong(), text())
        2 -> Message.Probe(readLong())
        3 -> Message.Echo(readLong(), readLong(), readLong())
        4 -> Message.Invite(card())
        5 -> Message.Reply(readBoolean())
        6 -> Message.Program(list(MAX_SLOTS) { Slot(readLong(), card()) })
        7 -> Message.Tick(Beat(readLong(), number(), readLong(), readBoolean(), factor(), factor(), readBoolean()))
        8 -> Message.Please(
            readByte().toInt().let { kind ->
                val at = readLong()
                when (kind) { 0 -> Wish.Play; 1 -> Wish.Pause; 2 -> Wish.Next; 3 -> Wish.Previous; 4 -> Wish.Seek(at.coerceAtLeast(0)); else -> return null }
            },
        )
        9 -> Message.Report(Phase.entries.getOrNull(readByte().toInt()) ?: Phase.JOINING, readDouble().takeIf { it.isFinite() }, list(MAX_SLOTS) { readLong() })
        10 -> Message.Ask(list(MAX_SLOTS) { readLong() })
        11 -> Message.Leave
        12 -> {
            val id = readLong()
            val asked = readBoolean()
            Message.Offer(id, list(MAX_PARCELS) { Parcel(text(), size(), text(), text(), maybe()) }, asked)
        }
        13 -> Message.Accept(readLong(), list(MAX_PARCELS) { readInt() })
        14 -> Message.File(readLong(), readInt())
        16 -> Message.End(readInt(), list(64) { readByte() }.toByteArray())
        17 -> Message.Got(readInt(), readBoolean())
        18 -> Message.Stop(readLong())
        19 -> Message.Bye
        else -> null
    }

    private fun DataOutputStream.text(text: String) = writeUTF(text.take(MAX_TEXT))
    private fun DataInputStream.text() = readUTF().take(MAX_TEXT)
    private fun DataOutputStream.maybe(text: String?) { writeBoolean(text != null); text?.let { text(it) } }
    private fun DataInputStream.maybe() = if (readBoolean()) text() else null

    private fun DataOutputStream.card(c: Card) {
        text(c.hash); writeLong(c.size); writeLong(c.startMs); text(c.title); maybe(c.artist); maybe(c.album); writeLong(c.durationMs)
    }
    private fun DataInputStream.card() = Card(text(), size(), size(), text(), maybe(), maybe(), size())

    private fun DataInputStream.size() = readLong().also { if (it < 0) throw IOException("A negative size") }
    private fun DataInputStream.number() = readDouble().also { if (!it.isFinite()) throw IOException("Not a number") }
    private fun DataInputStream.factor() = readFloat().also { if (it !in 0.1f..10f) throw IOException("A factor of $it") }

    private fun <T> DataOutputStream.list(items: List<T>, write: (T) -> Unit) { writeInt(items.size); items.forEach(write) }
    private fun <T> DataInputStream.list(most: Int, read: () -> T): List<T> {
        val size = readInt()
        if (size !in 0..most) throw IOException("A list of $size")
        return List(size) { read() }
    }
}
