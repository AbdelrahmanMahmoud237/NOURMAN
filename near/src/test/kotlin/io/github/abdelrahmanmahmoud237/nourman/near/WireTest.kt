// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import io.github.abdelrahmanmahmoud237.nourman.player.Beat
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import io.github.abdelrahmanmahmoud237.nourman.player.Wish
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WireTest {
    private val card = Card("ab12", 5_000_000, 0, "عشرون ثانية 🌘", null, "Album", 200_000)
    private val messages = listOf(
        Message.Hello(1, -5, "Redmi"), Message.Probe(7, true), Message.Echo(1, 2, 3), Message.Took(12_345), Message.Bye,
        Message.Invite(3, card, true), Message.Invite(4, null, false), Message.Reply(3, true),
        Message.Program(listOf(Slot(9, card), Slot(10, card.copy(artist = "Somebody", startMs = 60_000)))), Message.Program(emptyList()),
        Message.Tick(Beat(9, 1234.567, 99, playing = true, speed = 1.25f, pitch = 0.5f, exact = false, round = 6)),
        Message.Please(Wish.Play), Message.Please(Wish.Pause), Message.Please(Wish.Next), Message.Please(Wish.Previous),
        Message.Please(Wish.Seek(9, 1000)), Message.Please(Wish.Go(-1)),
        Message.Report(Phase.IN_STEP, -3.5), Message.Report(Phase.AWAY, null), Message.Leave, Message.Ask(listOf(card)),
        Message.Offer(5, listOf(Parcel("01 Song.flac", 1, "ff", "Song", "A", null))), Message.Offer(0, emptyList()),
        Message.Accept(5, listOf(0, 7), 2), Message.File(5, 7), Message.Got(5, 7, false), Message.Stop(5),
    )

    private fun bytes(vararg messages: Message) = ByteArrayOutputStream().also { out -> messages.forEach { Wire.write(DataOutputStream(out), it) } }.toByteArray()
    private fun read(bytes: ByteArray) = Wire.read(DataInputStream(ByteArrayInputStream(bytes)))

    @Test fun `every message survives the way`() {
        val input = DataInputStream(ByteArrayInputStream(bytes(*messages.toTypedArray())))
        messages.forEach { assertEquals(it, Wire.read(input)) }
        assertEquals(-1, input.read())
    }

    @Test fun `files are carried byte by byte`() {
        val data = Random(1).nextBytes(8192)
        assertArrayEquals(data, (read(bytes(Message.Chunk(data))) as Message.Chunk).bytes)
        assertArrayEquals("only the part that was read", data.copyOf(100), (read(bytes(Message.Chunk(data, 100))) as Message.Chunk).bytes)
        val end = read(bytes(Message.End(3, data.copyOf(32)))) as Message.End
        assertEquals(3, end.index)
        assertArrayEquals(data.copyOf(32), end.digest)
        assertEquals(0, (read(bytes(Message.End(3, ByteArray(0)))) as Message.End).digest.size)
    }

    @Test fun `messages of newer versions are skipped`() {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).run { writeInt(4); writeByte(99); writeByte(1); writeShort(2) }
        out.write(bytes(Message.Bye))
        val input = DataInputStream(ByteArrayInputStream(out.toByteArray()))
        assertNull(Wire.read(input))
        assertEquals(Message.Bye, Wire.read(input))
    }

    @Test fun `longer messages of newer versions are understood as far as possible`() {
        val old = bytes(Message.Hello(1, 2, "x"))
        val out = ByteArrayOutputStream()
        DataOutputStream(out).run { writeInt(old.size - 4 + 3); write(old, 4, old.size - 4); write(byteArrayOf(1, 2, 3)) }
        assertEquals(Message.Hello(1, 2, "x"), read(out.toByteArray()))
    }

    @Test fun `long names are cut and the largest offer fits`() {
        val name = "\u4e16".repeat(500)
        val parcel = Parcel(name, Long.MAX_VALUE, name, name, name, name)
        val offer = read(bytes(Message.Offer(1, List(Wire.MAX_PARCELS) { parcel }))) as Message.Offer
        assertEquals(Wire.MAX_PARCELS, offer.parcels.size)
        assertEquals(200, offer.parcels.last().title.length)
    }

    /** Somebody nearby may send anything. It must end in an [IOException], which closes the connection, and never in a crash or without memory. */
    @Test fun `nonsense is refused`() {
        fun raw(size: Int, vararg body: Int) = ByteArrayOutputStream().also { DataOutputStream(it).run { writeInt(size); body.forEach(::writeByte) } }.toByteArray()
        assertThrows(IOException::class.java) { read(raw(Int.MAX_VALUE, 1)) }
        assertThrows(IOException::class.java) { read(raw(-1, 1)) }
        assertThrows(IOException::class.java) { read(raw(0)) }
        assertThrows("a list without end", IOException::class.java) { read(raw(5, 10, 0x7f, 0xff, 0xff, 0xff)) }
        assertThrows("not a number", IOException::class.java) { read(bytes(Message.Tick(Beat(1, Double.NaN, 1, true)))) }
        assertThrows("a speed of nothing", IOException::class.java) { read(bytes(Message.Tick(Beat(1, 1.0, 1, true, speed = 0f)))) }

        val random = Random(42)
        var refused = 0
        repeat(20_000) {
            val whole = bytes(messages[it % messages.size])
            repeat(1 + random.nextInt(4)) { whole[4 + random.nextInt(whole.size - 4)] = random.nextInt().toByte() }
            try { read(whole) } catch (_: IOException) { refused++ }
        }
        assertTrue("$refused refused", refused > 1000)
    }
}
