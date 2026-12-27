// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.lyrics

/**
 * Lyrics while they are edited. [line] and [word] say what the next tap gives a time to. Every change makes a new draft,
 * so undoing is going back to an older one.
 */
data class Draft(val lines: List<Line>, val line: Int = 0, val word: Int = 0) {
    val lyrics get() = Lyrics(lines)
    val text get() = lines.joinToString("\n") { it.text }

    /** Replaces the text. Lines that stay the same, or are only reworded, keep their times. */
    fun withText(text: String): Draft {
        val new = text.split('\n')
        val before = lines.zip(new).takeWhile { (old, now) -> old.text == now }.size
        val after = lines.drop(before).asReversed().zip(new.drop(before).asReversed()).takeWhile { (old, now) -> old.text == now }.size
        val oldPart = lines.subList(before, lines.size - after)
        val newPart = new.subList(before, new.size - after)
        val middle = if (oldPart.size == newPart.size) newPart.mapIndexed { i, now -> oldPart[i].reworded(now) } else {
            // Lines came or went. Those that are still there are found again in order.
            var from = 0
            newPart.map { now ->
                val found = (from until oldPart.size).firstOrNull { oldPart[it].text == now && now.isNotEmpty() }
                if (found == null) Line(now) else { from = found + 1; oldPart[found] }
            }
        }
        val all = lines.subList(0, before) + middle + lines.subList(lines.size - after, lines.size)
        // When every line had its turn, new lines are next.
        val next = if (line < lines.size) line.coerceAtMost(all.size) else all.indexOfFirst { it.startMs == null && it.text.isNotBlank() }
        return copy(lines = all, line = if (next < 0) all.size else next, word = 0)
    }

    private fun Line.reworded(now: String) = if (now == text) this else Line(now, startMs)

    fun at(line: Int, word: Int = 0) = copy(line = line, word = word)

    /** Gives the marked line its time and goes on to the next line with text. */
    fun stampLine(ms: Long): Draft {
        val old = lines.getOrNull(line) ?: return this
        // The words keep their distance to the start of the line.
        val new = if (old.startMs != null) old.moved(ms - old.startMs) else Line(old.text, ms)
        return change(line, new).copy(line = nextLine(line + 1), word = 0)
    }

    /** Gives the marked word its time and goes on to the next one. */
    fun stampWord(ms: Long): Draft {
        val old = lines.getOrNull(line) ?: return this
        val parts = split(old.text)
        if (parts.isEmpty()) return copy(line = nextLine(line + 1), word = 0)
        val at = word.coerceAtMost(parts.lastIndex)
        // Starting a line over drops its old words. They would be mixed with new ones otherwise.
        val done = if (at == 0) emptyList() else old.words.filter { it.start < parts[at].first }
        val time = ms.coerceAtLeast(done.lastOrNull()?.startMs ?: 0)
        val new = old.copy(
            startMs = if (at == 0) time else old.startMs ?: time, endMs = null,
            words = done + Word(time, parts[at].first, parts[at].last + 1),
        )
        val next = change(line, new)
        return if (at < parts.lastIndex) next.copy(word = at + 1) else next.copy(line = nextLine(line + 1), word = 0)
    }

    private fun nextLine(from: Int) = (from until lines.size).firstOrNull { lines[it].text.isNotBlank() } ?: lines.size

    fun nudge(index: Int, byMs: Long) = change(index, lines[index].moved(byMs))
    fun clearTime(index: Int) = change(index, Line(lines[index].text))
    fun clearTimes() = copy(lines = lines.map { Line(it.text) }, line = nextLine(0), word = 0)

    /** Moves everything, for lyrics that are early or late throughout. */
    fun shift(byMs: Long) = copy(lines = lines.map { it.moved(byMs) })

    private fun change(index: Int, new: Line) = copy(lines = lines.toMutableList().also { it[index] = new })

    companion object {
        fun of(lyrics: Lyrics) = Draft(lyrics.lines.ifEmpty { listOf(Line("")) }).let { it.copy(line = it.nextLine(0)) }

        /** The parts of a line that get a time each: words, or single characters in scripts without spaces. */
        fun split(text: String): List<IntRange> {
            val out = ArrayList<IntRange>()
            var start = -1
            var i = 0
            fun end(at: Int) { if (start >= 0) out += start until at; start = -1 }
            while (i < text.length) {
                val c = text.codePointAt(i)
                val size = Character.charCount(c)
                when {
                    Character.isWhitespace(c) -> end(i)
                    isUnspaced(c) -> { end(i); start = i }
                    start < 0 -> start = i
                    // A word in another script that follows directly begins a new part. Marks and punctuation do not.
                    Character.isLetterOrDigit(c) && isUnspaced(text.codePointAt(start)) -> { end(i); start = i }
                }
                i += size
            }
            end(text.length)
            return out
        }
    }
}

/** True for characters of scripts that put no spaces between words, for example Chinese, Japanese and Thai. */
fun isUnspaced(codePoint: Int): Boolean = codePoint >= 0x0E00 && Character.isLetter(codePoint) && when (Character.UnicodeScript.of(codePoint)) {
    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.THAI,
    Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR -> true
    else -> false
}

/** What can be undone and done again. Changes with the same [merge] key right after each other, such as typed letters, count as one. */
class History<T>(val now: T, private val past: List<T> = emptyList(), private val future: List<T> = emptyList(), private val merge: Any? = null) {
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun change(to: T, merge: Any? = null): History<T> = when {
        to == now -> this
        merge != null && merge == this.merge -> History(to, past, merge = merge)
        else -> History(to, (past + now).takeLast(LIMIT), merge = merge)
    }

    /** Replaces what is shown without a step to undo, for example when only the marked line moves. */
    fun replace(to: T) = History(to, past, future)
    fun undo() = if (canUndo) History(past.last(), past.dropLast(1), listOf(now) + future) else this
    fun redo() = if (canRedo) History(future.first(), past + now, future.drop(1)) else this

    private companion object { const val LIMIT = 200 }
}
