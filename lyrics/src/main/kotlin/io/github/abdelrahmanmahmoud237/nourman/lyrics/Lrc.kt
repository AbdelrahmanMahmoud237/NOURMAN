// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.lyrics

import java.util.Locale

/** What an LRC file says about its song. */
data class LrcInfo(val title: String? = null, val artist: String? = null, val album: String? = null, val lengthMs: Long? = null)

/**
 * The LRC format: `[01:23.45]A line`, and in its extended form `[01:23.45]<01:23.45>A <01:23.80>line`. Text without any
 * times is read as plain lyrics.
 */
object Lrc {
    private const val STAMP = "(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?"
    private val LINE_TIME = Regex("\\s*\\[$STAMP]")
    // Some programs mark words with square brackets as well.
    private val WORD_TIME = Regex("<$STAMP>|\\[$STAMP]")
    // Only known names, because plain lyrics have lines such as "[Verse 1: Somebody]".
    private val TAG = Regex("^\\s*\\[(ti|ar|al|au|lr|by|re|tool|ve|la|length|offset|id|#)\\s*:(.*)]\\s*$", RegexOption.IGNORE_CASE)
    private val BREAK = Regex("\r\n|\n|\r")

    fun parse(text: String): Lyrics = read(text).first
    fun info(text: String): LrcInfo = read(text).second

    fun read(text: String): Pair<Lyrics, LrcInfo> {
        val tags = HashMap<String, String>()
        /** A line, the place it is sorted to, and whether it has a time. */
        class Entry(val at: Long, val line: Line)
        val entries = ArrayList<Entry>()
        var last = 0L
        for (raw in BREAK.split(text.removePrefix("\uFEFF"))) {
            // The expressions are slow, and most lines cannot match.
            val tag = if ('[' in raw && raw.trimEnd().endsWith(']')) TAG.matchEntire(raw) else null
            if (tag != null) { tags.putIfAbsent(tag.groupValues[1].lowercase(Locale.ROOT), tag.groupValues[2].trim()); continue }
            val times = ArrayList<Long>()
            var from = 0
            while (raw.indexOf('[', from) >= 0) {
                val match = LINE_TIME.matchAt(raw, from) ?: break
                times += time(match.groupValues, 1)
                from = match.range.last + 1
            }
            if (times.isEmpty()) entries += Entry(last, words(raw, null).let { if (it.words.isEmpty()) it else it.copy(startMs = it.words[0].startMs) })
            else {
                val line = words(raw.substring(from), times[0])
                // A chorus can be written once with all its times. Its words move along.
                for (t in times) entries += Entry(t, line.moved(t - times[0]))
                last = times.last()
            }
        }
        val offset = tags["offset"]?.toLongOrNull() ?: 0 // positive means earlier
        val synced = entries.any { it.line.startMs != null }
        val lines = (if (synced) entries.sortedBy { it.at } else entries).map { if (offset == 0L) it.line else it.line.moved(-offset) }
        val length = tags["length"]?.let { Regex("\\s*$STAMP\\s*").matchEntire(it) }?.let { time(it.groupValues, 1) }
        fun tag(name: String) = tags[name]?.ifEmpty { null }
        return Lyrics(tidy(lines)) to LrcInfo(tag("ti"), tag("ar"), tag("al"), length)
    }

    /** Leaves out empty lines at both ends, and all but one between lines. */
    private fun tidy(lines: List<Line>): List<Line> {
        val out = ArrayList<Line>()
        for (line in lines) if (line.text.isNotEmpty() || line.startMs != null || out.isNotEmpty() && out.last().text.isNotEmpty()) out += line
        while (out.isNotEmpty() && out.last().text.isEmpty() && out.last().startMs == null) out.removeAt(out.lastIndex)
        return out
    }

    private fun words(raw: String, start: Long?): Line {
        val marks = if ('<' in raw || '[' in raw) WORD_TIME.findAll(raw).toList() else emptyList()
        if (marks.isEmpty()) return Line(raw.trim(), start)
        val text = StringBuilder()
        val words = ArrayList<Word>()
        var end: Long? = null
        fun add(part: String, at: Long?) {
            val clean = if (text.isEmpty() || text.last().isWhitespace()) part.trimStart() else part
            if (clean.isBlank()) { end = at; text.append(clean); return }
            if (at != null) words += Word(at, text.length + clean.indexOfFirst { !it.isWhitespace() }, text.length + clean.trimEnd().length)
            end = null
            text.append(clean)
        }
        add(raw.substring(0, marks[0].range.first), start)
        marks.forEachIndexed { i, mark ->
            val part = raw.substring(mark.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: raw.length)
            add(part, if (mark.value[0] == '<') time(mark.groupValues, 1) else time(mark.groupValues, 4))
        }
        return Line(text.toString().trimEnd(), start ?: words.firstOrNull()?.startMs, words, end.takeIf { words.isNotEmpty() })
    }

    private fun time(groups: List<String>, at: Int): Long {
        val fraction = groups[at + 2]
        return (groups[at].toLong() * 60 + groups[at + 1].toLong()) * 1000 + if (fraction.isEmpty()) 0 else fraction.padEnd(3, '0').toLong()
    }

    /** Writes an LRC file. Reading it again gives the same lyrics, with times rounded to hundredths of a second. */
    fun write(lyrics: Lyrics, info: LrcInfo = LrcInfo()): String = buildString {
        fun tag(name: String, value: String?) { if (!value.isNullOrBlank()) append('[').append(name).append(':').append(value.replace('\n', ' ')).append("]\n") }
        tag("ti", info.title)
        tag("ar", info.artist)
        tag("al", info.album)
        info.lengthMs?.let { tag("length", String.format(Locale.ROOT, "%02d:%02d", it / 60_000, it / 1000 % 60)) }
        for (line in lyrics.lines) {
            if (line.startMs != null) append('[').append(stamp(line.startMs)).append(']')
            var done = 0
            for (word in line.words) {
                append(line.text, done, word.start).append('<').append(stamp(word.startMs)).append('>')
                done = word.start
            }
            append(line.text, done, line.text.length)
            if (line.endMs != null) append('<').append(stamp(line.endMs)).append('>')
            append('\n')
        }
    }

    /** `mm:ss.xx`, which is what most programs understand. */
    fun stamp(ms: Long): String =
        String.format(Locale.ROOT, "%02d:%02d.%02d", ms / 60_000, ms / 1000 % 60, ms / 10 % 100)
}

/** The same line, [by] milliseconds later. Nothing begins before the song does. */
internal fun Line.moved(by: Long): Line = if (by == 0L) this else copy(
    startMs = startMs?.let { (it + by).coerceAtLeast(0) }, endMs = endMs?.let { (it + by).coerceAtLeast(0) },
    words = words.map { it.copy(startMs = (it.startMs + by).coerceAtLeast(0)) },
)
