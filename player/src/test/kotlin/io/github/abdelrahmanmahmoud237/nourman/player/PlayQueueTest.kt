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

    @Test fun `items added while shuffled are still played`() {
        val q = queue("a", "b", "c")
        q.setShuffled(true)
        q.moveTo(q.nextIndex(auto = true)!!)
        q.add(0, listOf("x", "y"))
        val rest = mutableSetOf<String>()
        while (true) { q.moveTo(q.nextIndex(auto = true) ?: break); rest += q.current }
        assertTrue(rest.containsAll(listOf("x", "y")))
        assertEquals(3, rest.size)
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
}
