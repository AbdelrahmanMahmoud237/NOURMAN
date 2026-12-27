// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import io.github.abdelrahmanmahmoud237.nourman.player.Beat
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import io.github.abdelrahmanmahmoud237.nourman.player.Upcoming
import io.github.abdelrahmanmahmoud237.nourman.player.Wish
import java.io.DataOutputStream
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How two phones get to know each other and play together. */
internal class NearTest : TwoPhones() {
    // Finding each other.

    @Test fun `one calls and both know each other`() {
        link()
        assertNull(a.state.calling)
        assertEquals("B", a.memory.phone?.address)
        assertEquals("A", b.memory.phone?.address)
        assertEquals(1, a.linked)
        assertEquals(1, b.linked)
        assertFalse("nobody else can call now", street.waits(a) || street.waits(b))
    }

    @Test fun `nobody answers`() {
        a.on { a.near.open(); a.near.call(Phone("B", "Bea")) }
        a.await("the notice") { notice != null }
        assertEquals(Notice(Notice.What.NO_ANSWER, "Bea"), a.state.notice)
        assertNull(a.state.calling)
    }

    @Test fun `the last phone is called by itself, and nobody hears about it if that fails`() {
        a.memory.phone = Phone("B", "B")
        a.on { a.near.open() }
        a.await("the call") { calling != null }
        a.await("its end") { calling == null }
        assertNull(a.state.notice)
        a.on { a.near.close() }
        b.on { b.near.open() }
        a.on { a.near.open() }
        a.await("the connection") { peer == "B" }
    }

    @Test fun `both call at the same moment`() {
        repeat(15) { round ->
            a.on { a.near.open(); a.near.stopSearching() }
            b.on { b.near.open() }
            a.on { a.near.call(Phone("B", "B")) }
            Thread.sleep(round % 5L)
            b.on { b.near.call(Phone("A", "A")) }
            a.await("the connection") { peer == "B" && calling == null }
            b.await("the connection") { peer == "A" && calling == null }
            Thread.sleep(60) // the second call may still be on its way
            // It is really the same one on both sides.
            a.on { a.near.invite() }
            b.await("round $round: the question") { question != null }
            a.on { a.near.hangUp() }
            b.await("the end") { peer == null }
        }
    }

    @Test fun `a phone that connects but says nothing`() {
        val air = Air()
        a.on { a.near.open() }
        street.FakeRadio("C").listen { }
        a.on { a.near.call(Phone("C", "C")) }
        a.await("the notice") { notice?.what == Notice.What.NO_ANSWER }
        assertNull(a.state.calling)
        air.cut()
    }

    @Test fun `another version`() {
        a.on { a.near.open() }
        street.FakeRadio("C").listen { pipe -> DataOutputStream(pipe.output).let { Wire.write(it, Message.Hello(99, 1, "C")) } }
        a.on { a.near.call(Phone("C", "C")) }
        a.await("the notice") { notice?.what == Notice.What.OTHER_VERSION }
        assertNull(a.state.peer)
        assertNull(a.state.calling)
    }

    @Test fun `hanging up`() {
        link()
        b.on { b.near.hangUp() }
        assertNull(b.state.peer)
        assertNull(b.state.notice)
        a.await("the end") { peer == null }
        assertEquals(Notice(Notice.What.ENDED, "B"), a.state.notice)
        assertNull("nobody looks for the other one", a.state.lost)
        assertTrue("the page is still open", street.waits(a))
        a.on { a.near.close() }
        assertFalse(street.waits(a))
    }

    @Test fun `a cancelled call stays cancelled`() {
        b.on { b.near.open() }
        a.on { a.near.open(); a.near.call(Phone("B", "B")); a.near.cancelCall() }
        Thread.sleep(150)
        assertNull(a.state.peer)
        assertNull(b.state.peer)
        assertNull(a.state.notice)
    }

    @Test fun `a phone that is out of reach is noticed`() {
        link()
        street.airs.last().broken = true
        a.await("the notice") { notice?.what == Notice.What.LOST }
        assertEquals("B", a.state.lost)
    }

    @Test fun `a connection that nobody uses ends`() {
        link()
        a.on { a.near.close() }
        b.on { b.near.close() }
        Thread.sleep(500)
        assertEquals("B", a.state.peer)
        a.later = 700_000_000_000
        a.await("the end") { peer == null }
        b.await("the end") { peer == null }
        assertNull(b.state.lost)
    }

    // Playing together.

    @Test fun `playing together`() {
        val both = tune(1, "both.mp3")
        val only = tune(2, "only.mp3")
        a.music += listOf(both, only)
        b.music += Tune(77, "other name.mp3", both.bytes)
        a.player.current = both.upcoming(10)
        link()
        a.on { a.near.invite() }
        assertTrue(a.state.inviting)
        b.await("the question") { question is Question.Join }
        assertEquals("the song is named", "both", (b.state.question as Question.Join).song?.title)
        b.on { b.near.answer(true) }
        a.await("yes") { together?.leads == true && !inviting }
        assertNotNull(b.player.guide)

        a.on { a.player.audience!!.onProgram(listOf(both.upcoming(10), only.upcoming(11), Upcoming(12, null, "No file", null, null, 1000))) }
        b.await("the program") { b.player.programs.isNotEmpty() }
        val program = b.player.programs.last()
        assertEquals(listOf("77", null, null), program.map { it.mediaId })
        assertEquals(listOf(10L, 11L, 12L), program.map { it.key })
        assertEquals(listOf("both", "only", "No file"), program.map { it.title })

        // The clocks differ by an hour. A busy computer answers late, so the phones may have to compare them a few times more.
        var wrong = Double.MAX_VALUE
        for (n in 0 until 30) {
            val at = a.now()
            a.on { a.player.audience!!.onBeat(Beat(10, 5000.0, at, playing = true)) }
            b.await("a beat") { b.player.beats.size > n }
            wrong = abs(b.player.beats.last().at - (at + (b.now() - a.now()))) / 1e6
            if (wrong < 8) break
            Thread.sleep(100)
        }
        assertTrue("$wrong ms wrong", wrong < 8)

        b.on { b.player.guide!!.onWish(Wish.Seek(10, 3000)) }
        a.await("the wish") { a.player.wishes.isNotEmpty() }
        assertEquals(Wish.Seek(10, 3000), a.player.wishes.single())

        b.on { b.player.guide!!.onProgress(Phase.IN_STEP, 2.5, listOf(11, 12)) }
        a.await("the report") { together?.phase == Phase.IN_STEP }
        assertEquals(2.5, a.state.together!!.lateMs!!, 0.0)
        assertEquals(listOf("only", "No file"), b.state.together!!.missing.map { it.title })

        a.on { a.near.leave() }
        b.await("the end") { together == null }
        assertNull(b.player.guide)
        assertNull(a.player.audience)
        assertEquals(Notice(Notice.What.LEFT, "A"), b.state.notice)
        assertEquals("the connection stays", "B", a.state.peer)
    }

    @Test fun `the phone that follows leaves`() {
        link(); together()
        b.on { b.player.guide!!.onLeft() }
        a.await("the end") { together == null }
        assertNull(a.player.audience)
        assertEquals(Notice.What.LEFT, a.state.notice?.what)
        together() // and once more
    }

    @Test fun `the player goes away`() {
        link(); together()
        a.on { a.near.ensemble = null }
        b.await("the end") { together == null }
        assertNull(a.state.together)
    }

    @Test fun `no, thank you`() {
        link()
        a.on { a.near.invite() }
        b.await("the question") { question is Question.Join }
        b.on { b.near.answer(false) }
        a.await("the answer") { notice?.what == Notice.What.DECLINED }
        assertFalse(a.state.inviting)
        assertNull(a.player.audience)
        together()
    }

    @Test fun `an invitation is taken back`() {
        link()
        a.on { a.near.invite() }
        b.await("the question") { question is Question.Join }
        a.on { a.near.leave() }
        b.await("no question") { question == null }
        assertNull("nothing had begun", b.state.notice)
    }

    @Test fun `an answer to a question from before does not count`() {
        link()
        repeat(20) { round ->
            a.on { a.near.invite() }
            b.await("the question") { question is Question.Join }
            // Yes, no longer, and again, all at once.
            b.on { b.near.answer(true) }
            a.on { a.near.leave(); a.near.invite() }
            b.await("round $round: the second question") { question is Question.Join && together == null }
            Thread.sleep(20)
            assertNull("round $round", a.state.together)
            b.on { b.near.answer(true) }
            a.await("yes") { together?.leads == true }
            a.on { a.near.leave() }
            b.await("the end") { together == null }
        }
    }

    @Test fun `both ask at the same moment`() {
        link()
        repeat(20) {
            a.on { a.near.invite() }
            b.on { b.near.invite() }
            Thread.sleep(40)
            val asked = listOf(a, b).filter { it.state.question is Question.Join }
            assertEquals(1, asked.size)
            asked.single().run { on { near.answer(true) } }
            a.await("together") { together != null }
            b.await("together") { together != null }
            assertEquals(1, listOf(a, b).count { it.state.together!!.leads })
            a.on { a.near.leave() }
            b.await("the end") { together == null }
        }
    }
}
