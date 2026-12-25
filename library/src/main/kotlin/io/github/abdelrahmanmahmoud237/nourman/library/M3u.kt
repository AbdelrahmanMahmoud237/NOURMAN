// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import java.net.URLDecoder
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Reads and writes M3U playlists, and finds their songs in the library. */
internal object M3u {
    /** [name] is what the file calls the song, often `Artist - Title`. */
    data class Entry(val path: String, val name: String?, val seconds: Int?) {
        /** For telling the user what was not found. */
        val label get() = name ?: path.replace('\\', '/').substringAfterLast('/')
    }

    fun parse(text: String): List<Entry> {
        val entries = ArrayList<Entry>()
        var name: String? = null
        var seconds: Int? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim().trimStart('\uFEFF')
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val info = line.substring(8)
                seconds = info.takeWhile { it.isDigit() || it == '-' || it == '.' }.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
                // Attributes in quotes, as in key="a,b", may hold commas too.
                var quoted = false
                val comma = info.indexOfFirst { if (it == '"') quoted = !quoted; it == ',' && !quoted }
                name = info.substring(comma + 1).trim().takeIf { comma >= 0 && it.isNotEmpty() }
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                entries += Entry(line, name, seconds)
                name = null
                seconds = null
            }
        }
        return entries
    }

    /** Where [location] is for other programs, or null if only this app can reach it. */
    fun path(location: String): String? {
        val (volume, inside) = location.split(':', limit = 2).takeIf { it.size == 2 && "//" !in location } ?: return null
        return if (volume == "primary") "/storage/emulated/0/$inside" else "/storage/$volume/$inside"
    }

    fun write(name: String, songs: List<SongFile>): String = buildString {
        append("#EXTM3U\n#PLAYLIST:").append(line(name)).append('\n')
        for (song in songs) {
            val path = path(song.location) ?: continue
            append("#EXTINF:").append((song.durationMs + 500) / 1000).append(',')
            if (song.artist != null) append(line(song.artist)).append(" - ")
            append(line(song.title)).append('\n').append(path).append('\n')
        }
    }

    private fun line(text: String) = text.replace('\n', ' ').replace('\r', ' ')

    /** Finds songs by the path a playlist gives, which may come from another device or a computer. */
    class Finder(songs: List<SongFile>) {
        private class Place(val song: SongFile) { val folders = parts(song.location.substringAfter(':')) }
        private val byName = songs.map(::Place).groupBy { it.folders.last() }
        private val byTitle = songs.groupBy { it.titleKey }

        /** The song, or null if there is none or no way to tell which. */
        fun find(entry: Entry): Long? = byPath(entry, parts(entry.path)) ?: decoded(entry.path)?.let { byPath(entry, parts(it)) } ?: byNames(entry)

        private fun byPath(entry: Entry, path: List<String>): Long? {
            val places = byName[path.lastOrNull() ?: return null] ?: return null
            fun shared(place: Place) = place.folders.asReversed().zip(path.asReversed()).takeWhile { (a, b) -> a == b }.size
            val most = places.maxOf(::shared)
            val close = places.filter { shared(it) == most }.map { it.song }
            // The file name and its folder say enough. A name such as "01.mp3" alone needs something else that agrees.
            val fitting = close.filter { titleFits(entry, it) }.ifEmpty { close.filter { timeFits(entry, it) == true } }
            if (fitting.isNotEmpty()) return (fitting.filter { timeFits(entry, it) == true }.ifEmpty { fitting }).first().id
            return if (close.size == 1 && (most >= 2 || places.size == 1 && timeFits(entry, close[0]) != false)) close[0].id else null
        }

        private fun byNames(entry: Entry): Long? {
            val name = entry.name ?: return null
            val at = name.indexOf(" - ").takeIf { it > 0 } ?: return null
            val artist = TextKey.of(name.substring(0, at))
            return byTitle[TextKey.of(name.substring(at + 3))]?.filter { it.artistKey == artist && timeFits(entry, it) != false }?.firstOrNull()?.id
        }

        private fun titleFits(entry: Entry, song: SongFile): Boolean {
            val name = TextKey.of(entry.name ?: return false)
            return name == song.titleKey || name.endsWith(" - ${song.titleKey}")
        }

        /** Null if the playlist does not say how long the song is. */
        private fun timeFits(entry: Entry, song: SongFile): Boolean? = entry.seconds?.let { abs(it - song.durationMs / 1000.0) <= 3 }

        private fun decoded(path: String): String? =
            if ('%' !in path) null else try { URLDecoder.decode(path.removePrefix("file://").replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { null }
    }

    /** Folders and file name in lower case. Macs write accents apart from their letters, others do not. */
    private fun parts(path: String): List<String> =
        Normalizer.normalize(path, Normalizer.Form.NFC).lowercase(Locale.ROOT).split('/', '\\').filter { it.isNotEmpty() && it != "." }
}

/** A song and its file, for reading and writing playlists. */
internal data class SongFile(
    val id: Long, val title: String, val titleKey: String, val artist: String?, val artistKey: String, val durationMs: Long, val location: String,
)
