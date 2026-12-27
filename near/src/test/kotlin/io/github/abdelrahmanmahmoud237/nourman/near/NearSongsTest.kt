// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What happens to songs on their way, and what when a connection breaks off. */
internal class NearSongsTest : TwoPhones() {
    // Songs.

    @Test fun `many songs at once`() {
        val songs = (1L..12L).map { tune(it, "song $it.mp3", 20_000 + it.toInt() * 1000) }
        a.music += songs + tune(20, "notes.txt")
        b.music += Tune(5, "already there.mp3", songs[3].bytes)
        link()
        a.on { a.near.choose(songs.map { it.id } + 20L) }
        a.await("the tray") { tray != null }
        assertEquals(13, a.state.tray!!.files)
        a.on { a.near.sendTray() }
        assertNull(a.state.tray)
        assertEquals(Transfer.Stage.ASKING, a.state.sending!!.stage)
        b.await("the question") { question is Question.Songs }
        val question = b.state.question as Question.Songs
        assertEquals("without what is there already and what is no music", 11, question.parcels.size)
        assertEquals(1, question.here)
        assertTrue("nothing is written before the answer", b.shelf.kept.isEmpty() && b.shelf.open == 0)
        b.on { b.near.answer(true) }
        a.await("all sent") { sending?.stage == Transfer.Stage.DONE }
        b.await("all received") { receiving?.stage == Transfer.Stage.DONE }
        assertEquals(11, b.shelf.kept.size)
        songs.filter { it.id != 4L }.forEach { assertArrayEquals(it.name, it.bytes, b.shelf.kept[it.name]) }
        listOf(a.state.sending!!, b.state.receiving!!).forEach {
            assertEquals(11, it.finished)
            assertEquals(0, it.failed)
            assertEquals(1f, it.fraction)
        }
        assertEquals(1, a.state.sending!!.here)
        a.on { a.near.stopSending() }
        assertNull("put away", a.state.sending)
    }

    @Test fun `no songs`() {
        a.music += tune(1, "one.mp3")
        link()
        a.on { a.near.choose(listOf(99)) }
        a.await("the notice") { notice?.what == Notice.What.NOTHING_TO_SEND }
        a.on { a.near.choose(listOf(1)) }
        a.await("the tray") { tray != null }
        a.on { a.near.sendTray() }
        b.await("the question") { question is Question.Songs }
        b.on { b.near.answer(false) }
        a.await("the answer") { notice?.what == Notice.What.SONGS_DECLINED }
        assertNull(a.state.sending)
        b.music += a.music
        a.on { a.near.choose(listOf(1)) }
        a.await("the tray") { tray != null }
        a.on { a.near.sendTray() }
        a.await("the answer") { notice?.what == Notice.What.ALL_THERE }
        assertNull(b.state.question)
    }

    @Test fun `files that cannot be read or kept`() {
        a.music += listOf(tune(1, "good.mp3"), tune(2, "Gone.mp3"), tune(3, "No place.mp3"), tune(4, "fine.mp3"))
        link()
        a.on { a.near.choose(listOf(1, 2, 3, 4)) }
        a.await("the tray") { tray != null }
        a.on { a.near.sendTray() }
        b.await("the question") { question != null }
        b.on { b.near.answer(true) }
        a.await("the end") { sending?.stage == Transfer.Stage.DONE }
        b.await("the end") { receiving?.stage == Transfer.Stage.DONE }
        assertEquals(setOf("good.mp3", "fine.mp3"), b.shelf.kept.keys)
        assertEquals(2, a.state.sending!!.failed)
        assertEquals(2, b.state.receiving!!.failed)
        assertEquals("nothing half done is left", 0, b.shelf.open)
    }

    @Test fun `stopping and sending the rest`() {
        street.bytesPerSecond = 1_000_000
        a.music += (1L..6L).map { tune(it, "song $it.mp3", 150_000) }
        link()
        a.on { a.near.choose((1L..6L).toList()) }
        a.await("the tray") { tray != null }
        a.on { a.near.sendTray() }
        b.await("the question") { question != null }
        b.on { b.near.answer(true) }
        a.await("the second song") { (sending?.finished ?: 0) >= 1 }
        b.on { b.near.stopReceiving() }
        a.await("the stop") { sending?.stage == Transfer.Stage.STOPPED }
        assertEquals(Transfer.Stage.STOPPED, b.state.receiving?.stage)
        val before = b.shelf.kept.size
        assertTrue("$before songs", before in 1..5)

        a.on { a.near.sendRest() }
        b.await("the question") { question is Question.Songs }
        assertEquals("only the rest", 6 - before, (b.state.question as Question.Songs).parcels.size)
        b.on { b.near.answer(true) }
        a.await("the end") { sending?.stage == Transfer.Stage.DONE }
        b.await("the end") { receiving?.stage == Transfer.Stage.DONE }
        assertEquals(6, b.shelf.kept.size)
        a.music.forEach { assertArrayEquals(it.bytes, b.shelf.kept[it.name]) }
        assertEquals(0, b.shelf.open)
    }

    @Test fun `the phone that follows gets what it misses`() {
        val song = tune(1, "missing.mp3")
        a.music += song
        a.player.current = song.upcoming(10)
        link(); together()
        a.on { a.player.audience!!.onProgram(listOf(song.upcoming(10))) }
        b.await("the program") { b.player.programs.size == 1 }
        b.on { b.player.guide!!.onProgress(Phase.MISSING, null, listOf(10)) }
        b.on { b.near.askForMissing() }
        assertTrue(b.state.together!!.asked)
        a.await("the question") { question is Question.Wants }
        a.on { a.near.answer(false) }
        b.await("the answer") { notice?.what == Notice.What.SONGS_DECLINED }
        assertFalse(b.state.together!!.asked)

        b.on { b.near.askForMissing() }
        a.await("the question") { question is Question.Wants }
        a.on { a.near.answer(true) }
        b.await("the song, without another question") { check(question == null); receiving?.stage == Transfer.Stage.DONE }
        assertArrayEquals(song.bytes, b.shelf.kept["missing.mp3"])
        b.music += Tune(500, "missing.mp3", song.bytes)
        b.changes.value++
        b.await("the program with the song") { b.player.programs.last().single().mediaId == "500" }
        assertNotNull("still together", b.state.together)
    }

    @Test fun `songs that were asked for may be gone`() {
        val song = tune(1, "missing.mp3")
        a.music += song
        link(); together()
        a.on { a.player.audience!!.onProgram(listOf(song.upcoming(10))) }
        b.await("the program") { b.player.programs.size == 1 }
        b.on { b.player.guide!!.onProgress(Phase.MISSING, null, listOf(10)) }
        b.on { b.near.askForMissing() }
        a.await("the question") { question is Question.Wants }
        a.music.clear()
        a.on { a.near.answer(true) }
        a.await("the notice") { notice?.what == Notice.What.NOTHING_TO_SEND }
        b.await("the answer") { notice?.what == Notice.What.SONGS_DECLINED }
        assertFalse("it can ask again", b.state.together!!.asked)
    }

    // Trouble.

    @Test fun `two phones find each other again and go on`() {
        street.bytesPerSecond = 1_000_000
        a.music += (1L..5L).map { tune(it, "song $it.mp3", 150_000) }
        a.player.current = a.music.first().upcoming(10)
        link(); together()
        a.on { a.near.choose((1L..5L).toList()) }
        a.await("the tray") { tray != null }
        a.on { a.near.sendTray() }
        b.await("the question") { question != null }
        b.on { b.near.answer(true) }
        a.await("the second song") { (sending?.finished ?: 0) >= 1 }
        a.on { a.near.close() }
        b.on { b.near.close() }
        assertNotNull("the pages are not needed for this", a.state.together)

        breakOff()
        a.await("the notice") { lost == "B" }
        b.await("the notice") { lost == "A" }
        assertNull(b.player.guide)
        assertEquals(Transfer.Stage.STOPPED, a.state.sending?.stage)
        a.await("together again") { peer == "B" && together?.leads == true }
        b.await("together again, without a question") { check(question == null); peer == "A" && together?.leads == false }
        assertNotNull(b.player.guide)
        assertNull(a.state.lost)
        assertNull(a.state.notice)
        assertEquals("nothing half done is left", 0, b.shelf.open)
        a.on { a.near.sendRest() }
        b.await("the question") { question is Question.Songs }
        b.on { b.near.answer(true) }
        a.await("the end") { sending?.stage == Transfer.Stage.DONE }
        assertEquals(5, b.shelf.kept.size)
    }

    @Test fun `whoever plays something else meanwhile is asked`() {
        link(); together()
        breakOff()
        b.await("the notice") { lost != null }
        b.player.isPlaying = true
        b.await("the question") { question is Question.Join }
        assertNull(b.state.together)
    }

    @Test fun `phones do not look for each other forever`() {
        link(); together()
        b.radio.isFar = true
        breakOff()
        a.on { a.near.close() }
        a.await("looking") { lost != null }
        a.await("giving up") { lost == null }
        assertFalse(street.waits(a))
        assertNull(a.state.peer)
    }

    @Test fun `looking for a phone can be stopped`() {
        link()
        breakOff()
        a.await("looking") { lost != null }
        a.on { a.near.hangUp() }
        assertNull(a.state.lost)
        Thread.sleep(400)
        assertNull(a.state.peer)
    }
}
