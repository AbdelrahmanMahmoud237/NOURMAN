// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** A parsed CUE sheet. Tracks of one file run from their start to the next track's start. */
internal data class CueSheet(
    val album: String?, val performer: String?, val genre: String?, val date: String?, val files: List<File>,
) {
    data class File(val name: String, val tracks: List<Track>)
    data class Track(val number: Int, val title: String?, val performer: String?, val startMs: Long, val endMs: Long?)

    companion object {
        private class Draft(val number: Int) {
            var title: String? = null
            var performer: String? = null
            var start: Long? = null
        }
        private val TOKEN = Regex("\"([^\"]*)\"?|(\\S+)")
        private val TIME = Regex("(\\d+):(\\d{1,2}):(\\d{1,2})")

        /** Returns null when the text holds no playable track. */
        fun parse(text: String): CueSheet? {
            var album: String? = null
            var performer: String? = null
            var genre: String? = null
            var date: String? = null
            val files = mutableListOf<Pair<String, MutableList<Draft>>>()
            var track: Draft? = null
            for (line in text.lineSequence()) {
                val t = TOKEN.findAll(line.trim().removePrefix("\uFEFF")).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()
                val value = t.getOrNull(1)?.takeIf { it.isNotBlank() }
                when (t.firstOrNull()?.uppercase()) {
                    "TITLE" -> track?.let { it.title = value } ?: run { album = value }
                    "PERFORMER" -> track?.let { it.performer = value } ?: run { performer = value }
                    "REM" -> when (value?.uppercase()) {
                        "GENRE" -> genre = t.getOrNull(2)
                        "DATE" -> date = t.getOrNull(2)
                    }
                    // The track keeps receiving lines: a gap can sit at the end of the previous file.
                    "FILE" -> if (value != null) files += value to mutableListOf()
                    "TRACK" -> {
                        track = Draft(value?.toIntOrNull() ?: 0)
                        // Data tracks of mixed CDs are not music.
                        if (t.getOrNull(2)?.uppercase() == "AUDIO") files.lastOrNull()?.second?.add(track)
                    }
                    "INDEX" -> if (value?.toIntOrNull() == 1) track?.let { current ->
                        current.start = time(t.getOrNull(2))
                        // INDEX 01 decides which file the song is in when a gap was split off.
                        val owner = files.lastOrNull()?.second ?: return@let
                        if (current !in owner) files.forEach { if (it.second.remove(current)) owner += current }
                    }
                }
            }
            val parsed = files.map { (name, drafts) ->
                val playable = drafts.filter { it.start != null }.sortedBy { it.start }
                File(name, playable.mapIndexed { i, d -> Track(d.number, d.title, d.performer, d.start!!, playable.getOrNull(i + 1)?.start) })
            }.filter { it.tracks.isNotEmpty() }
            return if (parsed.isEmpty()) null else CueSheet(album, performer, genre, date, parsed)
        }

        /** mm:ss:ff with 75 frames per second. */
        private fun time(text: String?): Long? = text?.let(TIME::matchEntire)?.destructured?.let { (m, s, f) ->
            (m.toLong() * 60 + s.toLong()) * 1000 + f.toLong() * 1000 / 75
        }

        /** Sheets are UTF-8, UTF-16 with a mark, or an old Windows code page. */
        fun decode(bytes: ByteArray): String {
            fun at(i: Int) = bytes.getOrElse(i) { 0 }.toInt() and 0xFF
            if (at(0) == 0xFF && at(1) == 0xFE || at(0) == 0xFE && at(1) == 0xFF) return String(bytes, Charsets.UTF_16)
            return try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                String(bytes, Charset.forName("windows-1252"))
            }
        }
    }
}
