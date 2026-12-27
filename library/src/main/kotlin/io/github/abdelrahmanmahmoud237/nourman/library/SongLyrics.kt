// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import io.github.abdelrahmanmahmoud237.nourman.lyrics.LrcInfo
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics

/** Where lyrics come from: edited or imported by the user, a file next to the song, or the song's own tags. */
enum class LyricsSource { USER, FILE, TAGS }

/**
 * What to show for a song. [lyrics] is empty if the user wants none. [others] are the sources it could go back to when
 * the user's version is thrown away.
 */
data class SongLyrics(val lyrics: Lyrics, val source: LyricsSource, val others: Boolean)

/** An imported file, and the songs it may belong to, the best guess first. */
data class ImportedLyrics(val id: Long, val name: String, val folder: String, val firstLines: String, val songs: List<Song>)

sealed interface ImportState {
    /** What the last import did, or null before the first. [unreadable] files held no lyrics. */
    data class Idle(val added: Int? = null, val uncertain: Int = 0, val unreadable: Int = 0) : ImportState
    data class Running(val done: Int, val total: Int) : ImportState
}

/** A song found by a line of its lyrics. [startMs] is null if the line has no time. */
data class LineResult(val song: Song, val line: String, val startMs: Long?)

/** Everything found for one search. [text] marks what was searched for. */
data class SearchResults(
    val text: SearchText, val songs: List<Song>, val artists: List<Group>, val albums: List<Group>, val lines: List<LineResult>,
) {
    val isEmpty get() = songs.isEmpty() && artists.isEmpty() && albums.isEmpty() && lines.isEmpty()
}

/** What an exported file says about its song. */
internal fun Song.lrcInfo() = LrcInfo(title, artist, album, durationMs)
