// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import java.util.Collections
import java.util.IdentityHashMap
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
    val shuffled get() = original != null

    fun set(items: List<T>, startIndex: Int) {
        list.clear()
        list += items
        currentIndex = if (list.isEmpty()) -1 else startIndex.coerceIn(list.indices)
        if (shuffled) shuffle()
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
        list.shuffle(random)
        list.add(0, current)
        currentIndex = 0
    }
}
