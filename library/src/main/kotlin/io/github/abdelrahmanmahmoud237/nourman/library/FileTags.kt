// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc

/** What a file says about itself. */
internal data class FileTags(
    val title: String?, val artists: List<String>, val album: String?, val albumArtist: String?, val genres: List<String>,
    val track: Int?, val disc: Int?, val year: Int?, val cueSheet: String?,
    val codec: String, val durationMs: Long, val sampleRate: Int, val channels: Int, val bits: Int, val bitrate: Int,
    val encrypted: Boolean, val picture: Boolean, val lyrics: String?,
) {
    val hasText get() = title != null || artists.isNotEmpty() || album != null
    val lossless get() = AudioFormats.isLossless(codec)

    companion object {
        private val YEAR = Regex("(?<!\\d)[12]\\d{3}(?!\\d)")
        private val NUMBER = Regex("^\\s*(\\d{1,4})")
        // Some add a language or a description to the name: "LYRICS:deu", "lyrics-eng".
        private val LYRICS = setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "UNSYNCEDLYRIC", "SYNCEDLYRIC")

        /** Reads key, value, key, value... Later lists only fill what earlier ones lack. */
        fun of(vararg sources: Array<String>?): FileTags {
            val all = LinkedHashMap<String, List<String>>()
            for (source in sources) {
                val one = LinkedHashMap<String, MutableList<String>>()
                for ((key, value) in source?.toList().orEmpty().chunked(2)) {
                    val clean = value.replace('\u0000', ' ').trim()
                    if (clean.isNotEmpty() && clean != "0" || key == "~codec") one.getOrPut(name(key)) { mutableListOf() } += clean
                }
                one.forEach { (key, values) -> if (all[key].isNullOrEmpty() || all[key] == listOf("")) all[key] = values }
            }
            fun first(key: String) = all[key]?.firstOrNull { it.isNotEmpty() }
            fun int(key: String) = first(key)?.toIntOrNull() ?: 0
            fun number(key: String) = first(key)?.let { NUMBER.find(it)?.groupValues?.get(1)?.toInt() }?.takeIf { it > 0 }
            return FileTags(
                title = first("TITLE"),
                artists = all["ARTIST"].orEmpty().distinct(),
                album = first("ALBUM"),
                albumArtist = first("ALBUMARTIST"),
                genres = all["GENRE"].orEmpty().flatMap { it.split(';') }.map(String::trim).filter(String::isNotEmpty).distinct(),
                track = number("TRACKNUMBER"),
                disc = number("DISCNUMBER"),
                year = (first("ORIGINALDATE") ?: first("DATE"))?.let { YEAR.find(it)?.value?.toInt() },
                cueSheet = first("CUESHEET"),
                codec = AudioFormats.codec(first("~codec").orEmpty()),
                durationMs = first("~length")?.toLongOrNull() ?: 0,
                sampleRate = int("~rate"), channels = int("~channels"), bits = int("~bits"), bitrate = int("~bitrate"),
                encrypted = first("~encrypted") != null,
                picture = first("~picture") != null,
                lyrics = (all["~synced"].orEmpty().map(::synced) + all["LYRICS"].orEmpty()).filter { it.length <= LyricsStore.MAX_TEXT }
                    .map { it to Lrc.parse(it) }.filterNot { it.second.isEmpty }.maxByOrNull { it.second.sync }?.first,
            )
        }

        /**
         * Times and words from an ID3 tag as an LRC file. A word that begins with a line break begins a line. Without any
         * such breaks every entry is a line.
         */
        internal fun synced(text: String): String {
            val entries = text.split('\u001E').mapNotNull { entry ->
                entry.substringBefore('\u001F').trim().toLongOrNull()?.let { it to entry.substringAfter('\u001F', "").replace("\r\n", "\n") }
            }
            val words = entries.drop(1).any { it.second.startsWith("\n") }
            return buildString {
                entries.forEachIndexed { i, (ms, part) ->
                    if (!words || i == 0 || part.startsWith("\n")) append(if (i == 0) "" else "\n").append('[').append(Lrc.stamp(ms)).append(']')
                    if (words) append('<').append(Lrc.stamp(ms)).append('>')
                    append(part.replace("\n", if (words) "" else " "))
                }
            }
        }

        /** Leaves out the technical data. */
        fun textOnly(pairs: Array<String>): Array<String> =
            pairs.toList().chunked(2).filterNot { it[0].startsWith("~") && it[0] != "~picture" }.flatten().toTypedArray()

        /** FFmpeg and some taggers use other names than TagLib. */
        private fun name(key: String): String = when (val k = key.uppercase().replace(" ", "").replace("_", "")) {
            "TRACK" -> "TRACKNUMBER"
            "DISC" -> "DISCNUMBER"
            "YEAR" -> "DATE"
            "~CODEC", "~LENGTH", "~RATE", "~CHANNELS", "~BITS", "~BITRATE", "~ENCRYPTED", "~PICTURE", "~SYNCED" -> k.lowercase()
            else -> if (k in LYRICS || LYRICS.any { k.startsWith("$it:") || k.startsWith("$it-") }) "LYRICS" else k
        }
    }
}
