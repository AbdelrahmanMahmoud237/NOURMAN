// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.lyrics

/** A word, or a syllable, that has a time of its own. [start] and [end] are positions in the text of its line. */
data class Word(val startMs: Long, val start: Int, val end: Int)

/** [startMs] is null while a line has no time. [endMs] is when its last word ends, if the file says so. */
data class Line(val text: String, val startMs: Long? = null, val words: List<Word> = emptyList(), val endMs: Long? = null)

enum class Sync { NONE, LINE, WORD }

/** The words of a song, in the order they are sung. */
data class Lyrics(val lines: List<Line>) {
    val sync: Sync = when {
        lines.any { it.words.isNotEmpty() } -> Sync.WORD
        lines.any { it.startMs != null } -> Sync.LINE
        else -> Sync.NONE
    }
    val isEmpty get() = lines.all { it.text.isBlank() }

    // Files list times in order, but one edited by hand may not, so nothing here relies on it.
    private val times: LongArray = lines.mapNotNull { it.startMs }.distinct().sorted().toLongArray()

    /**
     * When the line that is sung at [positionMs] began, or null before the first. Lines that share this time belong
     * together, such as a line and its translation.
     */
    fun activeStart(positionMs: Long): Long? = times.binarySearch(positionMs).let { if (it >= 0) times[it] else times.getOrNull(-it - 2) }

    /** When the next line begins, or null after the last. */
    fun nextStart(positionMs: Long): Long? = times.binarySearch(positionMs).let { times.getOrNull(if (it >= 0) it + 1 else -it - 1) }

    /** When the word at [index] of [line] has been sung completely. */
    fun wordEnd(line: Line, index: Int): Long {
        val word = line.words[index]
        line.words.getOrNull(index + 1)?.let { return it.startMs.coerceAtLeast(word.startMs) }
        // Without an end the last word is taken to last a second, unless the next line comes sooner.
        return (line.endMs ?: minOf(word.startMs + 1000, nextStart(word.startMs) ?: Long.MAX_VALUE)).coerceAtLeast(word.startMs)
    }

    /** The lines without any times. */
    val text: String get() = lines.joinToString("\n") { it.text }
}
