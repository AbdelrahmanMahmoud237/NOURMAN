// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

/** What a file says about itself. */
internal data class FileTags(
    val title: String?, val artists: List<String>, val album: String?, val albumArtist: String?, val genres: List<String>,
    val track: Int?, val disc: Int?, val year: Int?, val cueSheet: String?,
    val codec: String, val durationMs: Long, val sampleRate: Int, val channels: Int, val bits: Int, val bitrate: Int,
    val encrypted: Boolean, val picture: Boolean,
) {
    val hasText get() = title != null || artists.isNotEmpty() || album != null
    val lossless get() = AudioFormats.isLossless(codec)

    companion object {
        private val YEAR = Regex("(?<!\\d)[12]\\d{3}(?!\\d)")
        private val NUMBER = Regex("^\\s*(\\d{1,4})")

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
            )
        }

        /** Leaves out the technical data. */
        fun textOnly(pairs: Array<String>): Array<String> =
            pairs.toList().chunked(2).filterNot { it[0].startsWith("~") && it[0] != "~picture" }.flatten().toTypedArray()

        /** FFmpeg and some taggers use other names than TagLib. */
        private fun name(key: String): String = when (val k = key.uppercase().replace(" ", "").replace("_", "")) {
            "TRACK" -> "TRACKNUMBER"
            "DISC" -> "DISCNUMBER"
            "YEAR" -> "DATE"
            "~CODEC", "~LENGTH", "~RATE", "~CHANNELS", "~BITS", "~BITRATE", "~ENCRYPTED", "~PICTURE" -> k.lowercase()
            else -> k
        }
    }
}
