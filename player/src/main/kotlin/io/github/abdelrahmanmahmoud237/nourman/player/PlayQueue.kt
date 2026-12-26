// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import java.util.Collections
import java.util.IdentityHashMap
import kotlin.math.ln
import kotlin.random.Random

enum class RepeatMode { OFF, ONE, ALL }

/**
 * Queue order, repeat and shuffle rules. Knows nothing about playback or Android.
 *
 * [items] is always the order things play in. Shuffling rearranges it, so the queue on screen is what will be heard
 * and can be edited as usual. The order from before comes back when shuffle is turned off. Items must be distinct objects.
 */
class PlayQueue<T : Any>(private val random: Random = Random.Default) {
    private val list = mutableListOf<T>()
    private var original: MutableList<T>? = null // null while not shuffled

    val items: List<T> get() = list
    var currentIndex = -1
        private set
    var repeat = RepeatMode.OFF

    /** How early an item tends to come when shuffled, compared to the others. */
    var weight: (T) -> Double = { 1.0 }
    /** How an item sounds. If set, shuffling lets items follow each other that sound alike, and [weight] does not count. */
    var feel: ((T) -> Feel)? = null
    val shuffled get() = original != null

    fun set(items: List<T>, startIndex: Int) {
        list.clear()
        list += items
        currentIndex = if (list.isEmpty()) -1 else startIndex.coerceIn(list.indices)
        if (shuffled) shuffle()
    }

    /** For each item in the order from before the shuffle, where it is now. Null while not shuffled. */
    fun originalOrder(): IntArray? = original?.let { all ->
        val places = IdentityHashMap<T, Int>(list.size).apply { list.forEachIndexed { i, item -> put(item, i) } }
        IntArray(all.size) { places.getValue(all[it]) }
    }

    /** Brings back a queue that was saved with its [originalOrder]. */
    fun restore(items: List<T>, order: IntArray?, index: Int) {
        original = null
        set(items, index)
        original = order?.map(items::get)?.toMutableList()
    }

    fun moveTo(index: Int) {
        require(index in list.indices)
        currentIndex = index
    }

    fun setShuffled(enabled: Boolean) {
        if (shuffled == enabled) return
        if (enabled) return shuffle()
        val current = list.getOrNull(currentIndex)
        list.clear()
        list += original.orEmpty()
        original = null
        currentIndex = list.indexOfFirst { it === current }
    }

    /** The item after the current one. [auto] is true when a track ended by itself, so repeat-one applies. */
    fun nextIndex(auto: Boolean): Int? = when {
        currentIndex < 0 -> null
        auto && repeat == RepeatMode.ONE -> currentIndex
        currentIndex < list.lastIndex -> currentIndex + 1
        else -> 0.takeIf { repeat == RepeatMode.ALL }
    }

    /** The current item and those that follow by themselves, at most [count]. */
    fun ahead(count: Int): List<T> = when {
        currentIndex < 0 -> emptyList()
        repeat == RepeatMode.ONE -> List(count) { list[currentIndex] }
        repeat == RepeatMode.ALL -> List(count) { list[(currentIndex + it) % list.size] }
        else -> list.subList(currentIndex, minOf(currentIndex + count, list.size)).toList()
    }

    fun previousIndex(): Int? = when {
        currentIndex < 0 -> null
        currentIndex > 0 -> currentIndex - 1
        else -> list.lastIndex.takeIf { repeat == RepeatMode.ALL }
    }

    fun add(index: Int, items: List<T>) {
        if (items.isEmpty()) return
        val at = index.coerceIn(0, list.size)
        original?.let { all ->
            // In the old order, new items follow the same item as here.
            val before = list.getOrNull(at - 1)
            all.addAll(if (at == list.size) all.size else all.indexOfFirst { it === before } + 1, items)
        }
        list.addAll(at, items)
        if (currentIndex < 0) currentIndex = 0 else if (at <= currentIndex) currentIndex += items.size
    }

    /** Removes [from, to). Returns true when the current item was removed; the one after it becomes current. */
    fun remove(from: Int, to: Int): Boolean {
        val range = from until to.coerceAtMost(list.size)
        if (range.isEmpty()) return false
        val removed = list.subList(range.first, range.last + 1)
        original?.let { all ->
            val gone = Collections.newSetFromMap(IdentityHashMap<T, Boolean>()).apply { addAll(removed) }
            all.removeAll { it in gone }
        }
        val count = removed.size
        removed.clear()
        val removedCurrent = currentIndex in range
        if (removedCurrent) currentIndex = range.first.coerceAtMost(list.lastIndex)
        else if (currentIndex > range.last) currentIndex -= count
        return removedCurrent
    }

    /** Moves [from, to) so that its first item ends up at [newIndex]. */
    fun move(from: Int, to: Int, newIndex: Int) {
        val current = list.getOrNull(currentIndex)
        val part = list.subList(from, to)
        val moved = part.toList()
        part.clear()
        list.addAll(newIndex.coerceAtMost(list.size), moved)
        currentIndex = list.indexOfFirst { it === current }
    }

    /** Puts the current item first and everything else in random order after it. */
    private fun shuffle() {
        original = list.toMutableList()
        if (currentIndex < 0) return
        val current = list.removeAt(currentIndex)
        val rest = arrange(current, list)
        list.clear()
        list += current
        list += rest
        currentIndex = 0
    }

    /** Shuffles what is still to come again, because the way to shuffle changed. */
    fun reshuffleRest() {
        val current = list.getOrNull(currentIndex) ?: return
        if (!shuffled) return
        val rest = list.subList(currentIndex + 1, list.size)
        val arranged = arrange(current, rest)
        rest.clear()
        list += arranged
    }

    private fun arrange(current: T, rest: List<T>): List<T> = feel?.let { SmartMix.order(current, rest, it, random) } ?: run {
        // A weighted draw without putting back: each item gets a random time, and a heavy one tends to get an early time.
        val times = IdentityHashMap<T, Double>(rest.size)
        rest.forEach { times[it] = -ln(1 - random.nextDouble()) / weight(it).coerceAtLeast(1e-6) }
        rest.sortedBy { times[it] }
    }
}
