// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import kotlin.random.Random

enum class RepeatMode { OFF, ONE, ALL }

/** Queue order, repeat and shuffle rules. Knows nothing about playback or Android. */
class PlayQueue<T>(private val random: Random = Random.Default) {
    private val list = mutableListOf<T>()
    private var order = mutableListOf<Int>() // play order as indices into list

    val items: List<T> get() = list
    var currentIndex = -1
        private set
    var repeat = RepeatMode.OFF
    var shuffled = false
        private set

    fun set(items: List<T>, startIndex: Int) {
        list.clear()
        list += items
        currentIndex = if (list.isEmpty()) -1 else startIndex.coerceIn(list.indices)
        rebuildOrder()
    }

    fun moveTo(index: Int) {
        require(index in list.indices)
        currentIndex = index
    }

    fun setShuffled(enabled: Boolean) {
        if (shuffled == enabled) return
        shuffled = enabled
        rebuildOrder()
    }

    /** The item after the current one. [auto] is true when a track ended by itself, so repeat-one applies. */
    fun nextIndex(auto: Boolean): Int? {
        if (currentIndex < 0) return null
        if (auto && repeat == RepeatMode.ONE) return currentIndex
        val position = order.indexOf(currentIndex) + 1
        return order.getOrNull(position) ?: order.first().takeIf { repeat == RepeatMode.ALL }
    }

    fun previousIndex(): Int? {
        if (currentIndex < 0) return null
        val position = order.indexOf(currentIndex) - 1
        return order.getOrNull(position) ?: order.last().takeIf { repeat == RepeatMode.ALL }
    }

    fun add(index: Int, items: List<T>) {
        if (items.isEmpty()) return
        val at = index.coerceIn(0, list.size)
        list.addAll(at, items)
        if (currentIndex < 0) {
            currentIndex = 0
            rebuildOrder()
            return
        }
        if (at <= currentIndex) currentIndex += items.size
        order.replaceAll { if (it >= at) it + items.size else it }
        val added = (at until at + items.size).toList()
        if (shuffled) {
            // Only positions after the current item, so nothing already played moves.
            val from = order.indexOf(currentIndex) + 1
            added.forEach { order.add(random.nextInt(from, order.size + 1), it) }
        } else {
            order.addAll(at, added)
        }
    }

    /** Removes [from, to). Returns true when the current item was removed. */
    fun remove(from: Int, to: Int): Boolean {
        val range = from until to.coerceAtMost(list.size)
        if (range.isEmpty()) return false
        val removedCurrent = currentIndex in range
        val successor = if (removedCurrent) {
            val position = order.indexOf(currentIndex)
            order.drop(position).firstOrNull { it !in range } ?: order.take(position).lastOrNull { it !in range }
        } else {
            currentIndex
        }
        list.subList(range.first, range.last + 1).clear()
        fun shift(i: Int) = if (i > range.last) i - range.count() else i
        order = order.filter { it !in range }.mapTo(mutableListOf(), ::shift)
        currentIndex = successor?.let(::shift) ?: -1
        return removedCurrent
    }

    /** Moves [from, to) so that its first item ends up at [newIndex]. */
    fun move(from: Int, to: Int, newIndex: Int) {
        val before = list.indices.toMutableList()
        val moved = before.subList(from, to).toList()
        before.subList(from, to).clear()
        before.addAll(newIndex.coerceAtMost(before.size), moved)
        val snapshot = list.toList()
        before.forEachIndexed { new, old -> list[new] = snapshot[old] }
        val newIndexOf = IntArray(before.size).also { a -> before.forEachIndexed { new, old -> a[old] = new } }
        currentIndex = if (currentIndex < 0) -1 else newIndexOf[currentIndex]
        if (shuffled) order.replaceAll { newIndexOf[it] } else rebuildOrder()
    }

    private fun rebuildOrder() {
        order = list.indices.toMutableList()
        if (shuffled && currentIndex >= 0) {
            order.remove(currentIndex)
            order.shuffle(random)
            order.add(0, currentIndex)
        }
    }
}
