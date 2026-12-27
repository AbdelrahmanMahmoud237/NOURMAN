// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayQueueTest {
    private fun queue(vararg items: String, start: Int = 0) =
        PlayQueue<String>(Random(7)).apply { set(items.toList(), start) }
    private val PlayQueue<String>.current get() = items[currentIndex]

    @Test fun `stops at the end when repeat is off`() {
        val q = queue("a", "b", start = 1)
        assertNull(q.nextIndex(auto = true))
        assertEquals(0, q.previousIndex())
    }

    @Test fun `repeat one applies only when a track ends by itself`() {
        val q = queue("a", "b").apply { repeat = RepeatMode.ONE }
        assertEquals(0, q.nextIndex(auto = true))
        assertEquals(1, q.nextIndex(auto = false))
    }

    @Test fun `repeat all wraps both ways`() {
        val q = queue("a", "b", "c", start = 2).apply { repeat = RepeatMode.ALL }
        assertEquals(0, q.nextIndex(auto = true))
        q.moveTo(0)
        assertEquals(2, q.previousIndex())
    }

    @Test fun `tells what follows by itself`() {
        val q = queue("a", "b", "c", start = 1)
        assertEquals(listOf("b", "c"), q.ahead(5))
        assertEquals(listOf("b"), q.ahead(1))
        q.repeat = RepeatMode.ALL
        assertEquals(listOf("b", "c", "a", "b"), q.ahead(4))
        q.repeat = RepeatMode.ONE
        assertEquals(listOf("b", "b", "b"), q.ahead(3))
        assertEquals(emptyList<String>(), PlayQueue<String>().ahead(3))
    }

    @Test fun `shuffle plays every item once and keeps the current one`() {
        val q = queue(*Array(20) { "$it" }, start = 5)
        q.setShuffled(true)
        assertEquals("5", q.current)
        val seen = mutableListOf(q.current)
        while (true) { q.moveTo(q.nextIndex(auto = true) ?: break); seen += q.current }
        assertEquals(20, seen.toSet().size)
        assertEquals(20, seen.size)
        assertTrue(seen != seen.sortedBy(String::toInt))
    }

    @Test fun `turning shuffle off restores the order and keeps the current one`() {
        val q = queue(*Array(20) { "$it" }, start = 5)
        q.setShuffled(true)
        q.moveTo(7)
        val current = q.current
        q.setShuffled(false)
        assertEquals(List(20) { "$it" }, q.items)
        assertEquals(current, q.current)
    }

    @Test fun `items queued next while shuffled play next and stay after shuffle ends`() {
        val q = queue("a", "b", "c", "d")
        q.setShuffled(true)
        q.add(1, listOf("x", "y"))
        q.add(6, listOf("z"))
        assertEquals(listOf("a", "x", "y"), q.items.take(3))
        assertEquals("z", q.items.last())
        q.remove(2, 3)
        q.setShuffled(false)
        assertEquals(listOf("a", "x", "b", "c", "d", "z"), q.items)
    }

    @Test fun `a new queue is shuffled too while shuffle is on`() {
        val q = queue("a")
        q.setShuffled(true)
        q.set(List(20) { "$it" }, 9)
        assertEquals("9", q.current)
        assertEquals(0, q.currentIndex)
        assertTrue(q.items != q.items.sortedBy(String::toInt))
    }

    @Test fun `adding before the current item keeps it current`() {
        val q = queue("a", "b", start = 1)
        q.add(0, listOf("x", "y"))
        assertEquals("b", q.current)
        assertEquals(listOf("x", "y", "a", "b"), q.items)
    }

    @Test fun `removing the current item selects the next, or the previous at the end`() {
        val q = queue("a", "b", "c", start = 1)
        assertTrue(q.remove(1, 2))
        assertEquals("c", q.current)
        assertTrue(q.remove(1, 2))
        assertEquals("a", q.current)
        assertTrue(q.remove(0, 1))
        assertEquals(-1, q.currentIndex)
        assertNull(q.nextIndex(auto = true))
    }

    @Test fun `removing another item keeps the current one`() {
        val q = queue("a", "b", "c", start = 2)
        assertFalse(q.remove(0, 1))
        assertEquals("c", q.current)
    }

    @Test fun `moving items keeps the current one`() {
        val q = queue("a", "b", "c", "d")
        q.move(0, 1, 2)
        assertEquals(listOf("b", "c", "a", "d"), q.items)
        assertEquals("a", q.current)
        assertEquals(3, q.nextIndex(auto = true))
        q.move(2, 4, 0)
        assertEquals(listOf("a", "d", "b", "c"), q.items)
        assertEquals("a", q.current)
    }

    @Test fun heavySongsTendToComeEarly() {
        val places = IntArray(20)
        repeat(400) { round ->
            val queue = PlayQueue<String>(Random(round))
            queue.weight = { if (it == "a") 8.0 else 1.0 }
            queue.set(listOf("first", "a") + List(18) { "s$it" }, 0)
            queue.setShuffled(true)
            assertEquals("first", queue.items[0])
            assertEquals(20, queue.items.toSet().size)
            places[queue.items.indexOf("a")]++
        }
        val early = places.slice(1..5).sum()
        assertTrue("early in $early of 400", early in 290..380) // 105 with equal weights
    }

    @Test fun aShuffledQueueComesBackWithItsOldOrder() {
        val names = List(12) { "s$it" }
        val queue = PlayQueue<String>(Random(3)).apply { set(names, 4); setShuffled(true) }
        val order = queue.originalOrder()!!
        val copy = PlayQueue<String>().apply { restore(queue.items.toList(), order, 2) }
        assertEquals(queue.items, copy.items)
        assertEquals(2, copy.currentIndex)
        assertTrue(copy.shuffled)
        val current = copy.items[2]
        copy.setShuffled(false)
        assertEquals(names, copy.items)
        assertEquals(current, copy.items[copy.currentIndex])
    }

    private class Song(val feel: Feel)
    private fun List<Song>.changes() = zipWithNext { a, b -> SmartMix.distance(a.feel, b.feel).toDouble() }

    @Test fun aSmartMixChangesTempoAndEnergyLittle() {
        val random = Random(5)
        for (count in listOf(12, 300, 10_000)) {
            val songs = List(count) { Song(Feel(if (it % 10 == 0) 0 else random.nextInt(60, 180), random.nextInt(0, 101))) }
            val queue = PlayQueue<Song>(random)
            queue.set(songs, 5)
            queue.setShuffled(true)
            val even = queue.items.changes().average()
            queue.setShuffled(false)
            queue.feel = Song::feel
            val start = System.nanoTime()
            queue.setShuffled(true)
            val ms = (System.nanoTime() - start) / 1e6
            assertEquals(songs[5], queue.items[0])
            assertEquals(songs.toSet(), queue.items.toSet())
            val smart = queue.items.changes()
            println("$count songs: change ${"%.2f".format(smart.average())}, median ${"%.2f".format(smart.sorted()[smart.size / 2])}, in random order ${"%.2f".format(even)}, $ms ms")
            assertTrue("${smart.average()} of $even", smart.average() < even * (if (count < 100) 0.7 else 0.25))
            val first = queue.items.toList()
            queue.setShuffled(false)
            assertEquals(songs, queue.items)
            queue.setShuffled(true)
            assertFalse("another order each time", first == queue.items)
        }
    }

    @Test fun aSmartMixPlaysUnheardSongsLast() {
        val songs = List(20) { Song(Feel(100, if (it < 8) null else 50)) }
        val queue = PlayQueue<Song>(Random(1)).apply { feel = Song::feel; set(songs, 0); setShuffled(true) }
        assertEquals(songs[0], queue.items[0])
        assertTrue(queue.items.subList(1, 13).all { it.feel.energy != null } && queue.items.subList(13, 20).all { it.feel.energy == null })
        // Half and double time go together, and a song without a beat fits another one.
        assertTrue(SmartMix.distance(Feel(87, 50), Feel(174, 50)) < SmartMix.distance(Feel(87, 50), Feel(100, 50)))
        assertEquals(0f, SmartMix.distance(Feel(0, 50), Feel(0, 50)))
    }

    @Test fun anotherWayToShuffleChangesOnlyWhatComes() {
        val songs = List(30) { Song(Feel(60 + 4 * it, 50)) }
        val queue = PlayQueue<Song>(Random(1)).apply { set(songs, 0); setShuffled(true); moveTo(10) }
        val before = queue.items.toList()
        queue.feel = Song::feel
        queue.reshuffleRest()
        assertEquals(before.take(11), queue.items.take(11))
        assertEquals(songs.toSet(), queue.items.toSet())
        assertTrue(queue.items.drop(10).changes().average() < before.drop(10).changes().average() / 2)
        queue.setShuffled(false)
        assertEquals(songs, queue.items)
    }
}
