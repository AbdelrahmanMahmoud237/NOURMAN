// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import kotlin.math.abs

/**
 * What a song is recognized by on another phone. [hash] and [size] belong to its file, and [startMs] tells the songs in one long file apart.
 * If the other phone has the song from elsewhere, its names and its length have to do.
 */
data class Traits(
    val hash: String, val size: Long, val startMs: Long, val title: String, val artist: String?, val album: String?, val durationMs: Long,
)

/** A song together with its file. */
data class FiledSong(
    val id: Long, val hash: String, val size: Long, val startMs: Long, val title: String, val artist: String?, val album: String?, val durationMs: Long,
    /** The name and address of the file. */
    val name: String, val uri: String,
    /** It is a long file with a CUE sheet, and other songs are in it as well. */
    val shared: Boolean,
) {
    val traits get() = Traits(hash, size, startMs, title, artist, album, durationMs)
}

internal data class FileMark(val id: Long, val hash: String, val size: Long, val startMs: Long)
internal data class NameMark(val id: Long, val titleKey: String, val artistKey: String, val album: String?, val durationMs: Long)

/** Finds the songs of another phone in this library. Nothing that comes from there is trusted, so all of it is bound and limited. */
internal class Twins(private val db: LibraryDatabase) {
    suspend fun files(songs: List<Long>): List<FiledSong?> {
        val found = songs.distinct().chunked(AT_ONCE).flatMap { db.twins().files(it) }.associateBy { it.id }
        return songs.map(found::get)
    }

    /** The same songs here, null for those that are missing. The same file is certain. Otherwise it has to be the closest in length. */
    suspend fun find(songs: List<Traits>): List<Long?> {
        val files = songs.mapNotNull { it.hash.ifEmpty { null } }.distinct().chunked(AT_ONCE).flatMap { db.twins().byHash(it) }
            .groupBy { Triple(it.hash, it.size, it.startMs) }
        val same = songs.map { files[Triple(it.hash, it.size, it.startMs)]?.minOf { mark -> mark.id } }
        val keys = songs.map { TextKey.of(it.title) }
        val names = keys.filterIndexed { i, key -> same[i] == null && key.isNotEmpty() }.distinct().chunked(AT_ONCE).flatMap { db.twins().byTitle(it) }.groupBy { it.titleKey }
        return songs.mapIndexed { i, song -> same[i] ?: names[keys[i]].orEmpty().filter { fits(song, it) }.minByOrNull { abs(it.durationMs - song.durationMs) }?.id }
    }

    private fun fits(song: Traits, mark: NameMark): Boolean {
        val artist = TextKey.of(song.artist.orEmpty())
        if (artist != mark.artistKey) return false
        val apart = abs(song.durationMs - mark.durationMs)
        // "Track 1" of nobody is on every phone. Then the album has to be the same as well.
        return if (artist.isNotEmpty()) apart <= NEAR_MS else apart <= SAME_MS && song.album != null && mark.album != null && TextKey.of(song.album) == TextKey.of(mark.album)
    }

    /** Whether files with this content are here, under whatever name. */
    suspend fun has(files: List<Pair<String, Long>>): List<Boolean> {
        val here = files.map { it.first }.distinct().chunked(AT_ONCE).flatMap { db.twins().byHash(it) }.mapTo(HashSet()) { it.hash to it.size }
        return files.map { it in here }
    }

    private companion object {
        const val AT_ONCE = 1000
        /** Other encoders and other files of the same recording differ by so much. */
        const val NEAR_MS = 2000L
        const val SAME_MS = 500L
    }
}
