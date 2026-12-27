// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import io.github.abdelrahmanmahmoud237.nourman.lyrics.Line
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.isUnspaced

/**
 * Cuts text into words for searching. The index, the query and the marks in results all use this, so they always agree
 * on what a word is. Scripts without spaces are cut into single characters, which are then found by their sequence.
 */
class SearchText private constructor(private val terms: List<Term>) {
    private class Token(val key: String, val start: Int, val end: Int, val joined: Boolean)

    /** [keys] follow each other directly. Most terms have just one. [other] is the word without its Arabic article. */
    private class Term(val keys: List<String>, val other: String?)

    val isEmpty get() = terms.isEmpty()

    /** One Latin letter is in every song. One Chinese character can be a word. */
    internal val fitsLyrics get() = terms.size > 1 || terms.any { it.keys.size > 1 || it.keys[0].length > 1 || it.keys[0][0] > '\u0E00' }

    /** Every word, in any order. The words may still be unfinished. */
    internal fun allWords(): String = terms.joinToString(" AND ") { term ->
        val main = "\"${term.keys.joinToString(" ")}\"*"
        if (term.other == null) main else "($main OR \"${term.other}\"*)"
    }

    /** The words exactly as typed, next to each other. Null if that says no more than [allWords]. */
    internal fun phrase(): String? = if (terms.size < 2) null else "\"${terms.flatMap { it.keys }.joinToString(" ")}\"*"

    /** The parts of [text] that were searched for. */
    fun marks(text: String): List<IntRange> = tokens(text).let { tokens -> terms.flatMap { ranges(tokens, it) } }.distinct().sortedBy { it.first }

    /** A line of lyrics that answers the search. A higher [score] is a better answer. */
    internal class Found(val line: Line, val score: Int)

    /**
     * The best line of a whole text. Reading the times of a line takes longer than looking for the words,
     * so lines that cannot answer are left out before.
     */
    internal fun find(text: String): Found? = find(Lrc.parse(text.lineSequence().filter { raw ->
        keys.any { it in plain(raw) } ||
            // Times inside of a line can cut its words, and lines such as [offset:300] move all others.
            '<' in raw || raw.trimEnd().endsWith(']') || raw.lastIndexOf('[').let { it > 0 && raw.substring(0, it).trimEnd().lastOrNull() != ']' && raw.substring(0, it).isNotBlank() }
    }.joinToString("\n")).lines)

    private val keys = terms.flatMap { it.keys + listOfNotNull(it.other) }

    private fun plain(text: String) = TextKey.fold(text).let { if ('\'' in it || '\u2019' in it) it.replace("'", "").replace("\u2019", "") else it }

    internal fun find(lines: List<Line>): Found? {
        var best: Found? = null
        for (line in lines) {
            // Cutting a line into words is the slow part, and most lines have none of them.
            val folded = plain(line.text)
            if (keys.none { it in folded }) continue
            val tokens = tokens(line.text)
            val hits = terms.map { ranges(tokens, it) }
            val count = hits.count { it.isNotEmpty() }
            if (count == 0) continue
            val inOrder = count == terms.size && hits.zipWithNext().all { (a, b) -> b.any { it.first > a.first().first } }
            val score = count * 100 / terms.size + if (inOrder) 1 else 0
            if (best == null || score > best.score) best = Found(line, score)
            if (score > 100) break
        }
        return best
    }

    private fun ranges(tokens: List<Token>, term: Term): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (i in tokens.indices) {
            val first = tokens[i]
            if (term.keys.size == 1) {
                val word = term.keys[0]
                if (first.key.startsWith(word) || variants(first.key).any { it.startsWith(word) || term.other != null && it.startsWith(term.other) } ||
                    term.other != null && first.key.startsWith(term.other)) out += first.start until first.end
            } else if (i + term.keys.size <= tokens.size && term.keys.indices.all {
                    val key = tokens[i + it].key
                    if (it == term.keys.lastIndex) key.startsWith(term.keys[it]) else key == term.keys[it]
                }) out += first.start until tokens[i + term.keys.lastIndex].end
        }
        return out
    }

    companion object {
        fun query(text: String): SearchText {
            val terms = ArrayList<Term>()
            for (token in tokens(text)) {
                val last = terms.lastOrNull()
                if (token.joined && last != null) terms[terms.lastIndex] = Term(last.keys + token.key, null)
                else terms += Term(listOf(token.key), withoutArticle(token.key))
            }
            return SearchText(terms.take(12))
        }

        /**
         * The words of [text] for the index. Arabic words with something attached to their front come again without it at
         * the end, where they do not disturb the sequence.
         */
        internal fun index(text: String): String {
            val out = StringBuilder(text.length + 16)
            val more = StringBuilder()
            for (token in tokens(text)) {
                out.append(token.key).append(' ')
                for (variant in variants(token.key)) more.append(variant).append(' ')
            }
            return out.append(more).trim().toString()
        }

        private fun isArabic(word: String) = word[0] in '\u0621'..'\u06D3'

        /** Without "the", as in القمر. Also when "and", "with", "then" or "like" comes before it, as in والقمر. */
        private fun withoutArticle(word: String): String? {
            if (!isArabic(word)) return null
            val at = if (word[0] in "وبفك") 1 else 0
            return if (word.startsWith("ال", at) && word.length >= at + 4) word.substring(at + 2) else null
        }

        private fun variants(word: String): List<String> = if (!isArabic(word)) emptyList() else listOfNotNull(
            withoutArticle(word), word.substring(1).takeIf { word[0] in "وف" && word.length >= 4 },
        )

        private fun tokens(text: String): List<Token> {
            val out = ArrayList<Token>()
            var start = -1
            var unspacedBefore = -1 // where the last single character ended
            var i = 0
            fun word(from: Int, to: Int, joined: Boolean = false) {
                val key = TextKey.fold(text.substring(from, to)).filter { it.isLetterOrDigit() || it.isSurrogate() || isMark(it.code) }
                if (key.isNotEmpty()) out += Token(key, from, to, joined)
            }
            while (i < text.length) {
                val c = text.codePointAt(i)
                val next = i + Character.charCount(c)
                when {
                    isUnspaced(c) -> {
                        if (start >= 0) word(start, i)
                        start = -1
                        var end = next
                        while (end < text.length && isMark(text[end].code)) end++ // Thai vowels above and below
                        word(i, end, joined = unspacedBefore == i)
                        unspacedBefore = end
                        i = end
                        continue
                    }
                    Character.isLetterOrDigit(c) -> if (start < 0) start = i
                    // Part of a word when inside one: marks, characters that only change shapes, and apostrophes.
                    start >= 0 && (isMark(c) || Character.getType(c) == Character.FORMAT.toInt() || c == '\''.code || c == '\u2019'.code) -> Unit
                    start >= 0 -> { word(start, i); start = -1 }
                }
                i = next
            }
            if (start >= 0) word(start, text.length)
            return out
        }

        private fun isMark(c: Int) = when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> false
        }
    }
}
