// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import io.github.abdelrahmanmahmoud237.nourman.player.Beat
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import io.github.abdelrahmanmahmoud237.nourman.player.Wish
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
data class Card(
    val hash: String, val size: Long, val startMs: Long, val title: String, val artist: String?, val album: String?, val durationMs: Long,
)

/** A place in the queue of the phone that leads. The same song can be there twice, with different keys. */
data class Slot(val key: Long, val song: Card)

/** A file that one phone offers to the other. */
data class Parcel(val name: String, val size: Long, val hash: String, val title: String, val artist: String?, val album: String?)

/** What two phones say to each other. */
internal sealed interface Message {
    data class Hello(val version: Int, val id: Long, val name: String) : Message
    /** The other one shall know that this phone does not need the connection any more. */
    data object Bye : Message
    /**
     * Asks for the time. All times are nanoseconds on the clock of whoever wrote them. With [quiet] the other phone holds files back for a
     * moment, because more questions follow.
     */
    data class Probe(val sent: Long, val quiet: Boolean) : Message
    data class Echo(val sent: Long, val received: Long, val answered: Long) : Message
    /** So many bytes of files have arrived. */
    data class Took(val bytes: Int) : Message

    // Playing together.
    /** [song] is null if nothing plays yet. With [again] the two played together until their connection broke off. */
    data class Invite(val number: Int, val song: Card?, val again: Boolean) : Message
    data class Reply(val number: Int, val yes: Boolean) : Message
    data class Program(val slots: List<Slot>) : Message
    data class Tick(val beat: Beat) : Message
    data class Please(val wish: Wish) : Message
    /** [lateMs] is how much later the music is heard here. */
    data class Report(val phase: Phase, val lateMs: Double?) : Message
    data object Leave : Message
    /** Send me these. */
    data class Ask(val songs: List<Card>) : Message

    // Sending songs.
    /** Without any: the songs that the other phone asked for will not come. */
    data class Offer(val id: Long, val parcels: List<Parcel>) : Message
    /** [here] is how many are there already. Neither wanted nor here means: no, thank you. */
    data class Accept(val id: Long, val wanted: List<Int>, val here: Int) : Message
    data class File(val id: Long, val index: Int) : Message
    class Chunk(val bytes: ByteArray, val size: Int = bytes.size) : Message
    /** [digest] is that of the whole file, or empty if it could not be read to its end. */
    class End(val index: Int, val digest: ByteArray) : Message
    data class Got(val id: Long, val index: Int, val ok: Boolean) : Message
    data class Stop(val id: Long) : Message
}

/** Turns messages into bytes and back. What comes in is not trusted: everything has a limit. */
internal object Wire {
    /** Phones with different ones cannot talk to each other. Messages may be added without a new one: older phones skip them. */
    const val VERSION = 1
    const val MAX_PARCELS = 2000
    const val MAX_SLOTS = 20
    const val CHUNK = 8 * 1024
    private const val MAX_FRAME = 8 * 1024 * 1024
    private const val MAX_TEXT = 200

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
        is Message.Probe -> 2.also { writeLong(m.sent); writeBoolean(m.quiet) }
        is Message.Echo -> 3.also { writeLong(m.sent); writeLong(m.received); writeLong(m.answered) }
        is Message.Invite -> 4.also { writeInt(m.number); writeBoolean(m.song != null); m.song?.let { card(it) }; writeBoolean(m.again) }
        is Message.Reply -> 5.also { writeInt(m.number); writeBoolean(m.yes) }
        is Message.Program -> 6.also { list(m.slots) { writeLong(it.key); card(it.song) } }
        is Message.Tick -> 7.also {
            m.beat.run {
                writeLong(key); writeDouble(positionMs); writeLong(at); writeBoolean(playing); writeFloat(speed); writeFloat(pitch)
                writeBoolean(exact); writeInt(round)
            }
        }
        is Message.Please -> 8.also {
            when (val wish = m.wish) {
                Wish.Play -> writeByte(0)
                Wish.Pause -> writeByte(1)
                Wish.Next -> writeByte(2)
                Wish.Previous -> writeByte(3)
                is Wish.Seek -> { writeByte(4); writeLong(wish.key); writeLong(wish.positionMs) }
                is Wish.Go -> { writeByte(5); writeLong(wish.key) }
            }
        }
        is Message.Report -> 9.also { writeByte(m.phase.ordinal); writeDouble(m.lateMs ?: Double.NaN) }
        is Message.Ask -> 10.also { list(m.songs) { card(it) } }
        Message.Leave -> 11
        is Message.Offer -> 12.also {
            writeLong(m.id)
            list(m.parcels) { text(it.name); writeLong(it.size); text(it.hash); text(it.title); maybe(it.artist); maybe(it.album) }
        }
        is Message.Accept -> 13.also { writeLong(m.id); list(m.wanted, ::writeInt); writeInt(m.here) }
        is Message.File -> 14.also { writeLong(m.id); writeInt(m.index) }
        is Message.Chunk -> error("written directly")
        is Message.End -> 16.also { writeInt(m.index); list(m.digest.toList()) { writeByte(it.toInt()) } }
        is Message.Got -> 17.also { writeLong(m.id); writeInt(m.index); writeBoolean(m.ok) }
        is Message.Stop -> 18.also { writeLong(m.id) }
        Message.Bye -> 19
        is Message.Took -> 20.also { writeInt(m.bytes) }
    }

    private fun DataInputStream.message(type: Int): Message? = when (type) {
        1 -> Message.Hello(readInt(), readLong(), text())
        2 -> Message.Probe(readLong(), readBoolean())
        3 -> Message.Echo(readLong(), readLong(), readLong())
        4 -> Message.Invite(readInt(), if (readBoolean()) card() else null, readBoolean())
        5 -> Message.Reply(readInt(), readBoolean())
        6 -> Message.Program(list(MAX_SLOTS) { Slot(readLong(), card()) })
        7 -> Message.Tick(Beat(readLong(), number(), readLong(), readBoolean(), factor(), factor(), readBoolean(), readInt()))
        8 -> when (readByte().toInt()) {
            0 -> Wish.Play
            1 -> Wish.Pause
            2 -> Wish.Next
            3 -> Wish.Previous
            4 -> Wish.Seek(readLong(), size())
            5 -> Wish.Go(readLong())
            else -> null
        }?.let(Message::Please)
        9 -> Message.Report(Phase.entries.getOrNull(readByte().toInt()) ?: Phase.JOINING, readDouble().takeIf { it.isFinite() })
        10 -> Message.Ask(list(MAX_SLOTS) { card() })
        11 -> Message.Leave
        12 -> Message.Offer(readLong(), list(MAX_PARCELS) { Parcel(text(), size(), text(), text(), maybe(), maybe()) })
        13 -> Message.Accept(readLong(), list(MAX_PARCELS) { readInt() }, readInt())
        14 -> Message.File(readLong(), readInt())
        16 -> Message.End(readInt(), list(64) { readByte() }.toByteArray())
        17 -> Message.Got(readLong(), readInt(), readBoolean())
        18 -> Message.Stop(readLong())
        19 -> Message.Bye
        20 -> Message.Took(readInt().also { if (it < 0) throw IOException("A negative size") })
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
