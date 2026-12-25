// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.LrcInfo
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Matcher
import io.github.abdelrahmanmahmoud237.nourman.lyrics.SongFacts
import io.github.abdelrahmanmahmoud237.nourman.lyrics.TextFile
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Reads, writes, imports and searches lyrics. The text of the lyrics shown for a song is always the text that is searched. */
internal class LyricsStore(private val db: LibraryDatabase) {
    private val dao = db.lyrics()

    fun of(song: Long): Flow<SongLyrics?> = dao.lyrics(song).distinctUntilChanged().map { rows ->
        val best = rows.firstOrNull() ?: return@map null
        val source = LyricsSource.entries[best.source]
        SongLyrics(Lrc.parse(best.text), source, others = source == LyricsSource.USER && rows.size > 1)
    }.flowOn(Dispatchers.Default)

    /** Saves the user's version. Empty lyrics hide those of the file, and null goes back to them. */
    suspend fun save(song: Long, lyrics: Lyrics?) = db.scan().batch {
        dao.put(song, LyricsSource.USER, lyrics?.let { if (it.isEmpty) "" else Lrc.write(it) })
        dao.index(song)
    }

    class FileText(val name: String, val folder: String, val open: () -> InputStream?)

    /**
     * Gives each file to the song it certainly belongs to, and keeps the others for the user to decide. Lyrics the user
     * already has for a song are never replaced without asking.
     */
    suspend fun import(files: List<FileText>, progress: (done: Int) -> Unit): ImportState.Idle {
        val matcher = Matcher(dao.facts().map { it.facts() }, TextKey::fold)
        val own = dao.songsWithOwnLyrics().toHashSet()
        var added = 0
        var uncertain = 0
        var unreadable = 0
        files.chunked(50).forEachIndexed { part, chunk ->
            currentCoroutineContext().ensureActive()
            val read = chunk.map { file -> file to readText(file) }
            db.scan().batch {
                for ((file, text) in read) {
                    val (lyrics, info) = text?.let(Lrc::read) ?: (Lyrics(emptyList()) to LrcInfo())
                    if (text == null || lyrics.isEmpty) { unreadable++; continue }
                    val match = matcher.match(file.name, file.folder.substringAfterLast('/'), info)
                    if (match.songs.any { it in own && dao.own(it) == text }) {
                        // Imported before.
                        dao.forgetImport(file.folder, file.name)
                        added++
                    } else if (match.sure && match.songs.none { it in own }) {
                        for (song in match.songs) assign(song, text, lyrics)
                        own += match.songs
                        dao.forgetImport(file.folder, file.name)
                        added++
                    } else {
                        dao.insert(ImportRow(name = file.name, folder = file.folder, text = text, songs = match.songs.joinToString(",")))
                        uncertain++
                    }
                }
            }
            progress((part * 50 + chunk.size))
        }
        return ImportState.Idle(added, uncertain, unreadable)
    }

    private suspend fun assign(song: Long, text: String, lyrics: Lyrics) {
        dao.insert(LyricsRow(song, LyricsSource.USER.ordinal, text, lyrics.sync.ordinal))
        dao.index(song)
    }

    private fun readText(file: FileText): String? = try {
        file.open()?.use { input ->
            val bytes = input.readNBytesCompat(MAX_TEXT + 1)
            if (bytes.size > MAX_TEXT || bytes.isBinary()) null else TextFile.decode(bytes)
        }
    } catch (e: Exception) { // storage providers of other apps can throw anything
        Log.w("nourman", "Cannot read lyrics: ${e.javaClass.simpleName}")
        null
    }

    fun imports(): Flow<List<ImportedLyrics>> = dao.imports().map { rows ->
        val songs = songs(rows.flatMap { it.candidates() }.distinct()).associateBy { it.id }
        rows.map { row ->
            val lines = Lrc.parse(row.text).lines.map { it.text }.filter { it.isNotBlank() }.take(2).joinToString("\n")
            ImportedLyrics(row.id, row.name, row.folder, lines, row.candidates().mapNotNull { songs[it] })
        }
    }.flowOn(Dispatchers.Default)

    private fun ImportRow.candidates() = songs.split(',').mapNotNull { it.toLongOrNull() }

    /** Gives an imported file to [song], or throws it away if that is null. */
    suspend fun decide(import: Long, song: Long?) = db.scan().batch {
        val row = dao.waiting(import) ?: return@batch
        if (song != null) assign(song, row.text, Lrc.parse(row.text))
        dao.deleteImport(import)
    }

    suspend fun discardImports() = dao.deleteImports()

    suspend fun search(text: String): SearchResults = withContext(Dispatchers.Default) {
        val query = SearchText.query(text)
        if (query.isEmpty) return@withContext SearchResults(query, emptyList(), emptyList(), emptyList(), emptyList())
        // Independent questions, so the database answers them side by side.
        val songs = async { db.browse().songList(Query.search(query, text, SONGS).toRoom()) }
        val lines = async { if (query.fitsLyrics) lines(query) else emptyList() }
        val filter = Filter(text)
        val artists = async { db.browse().groupList(Query.groups(GroupKind.ARTIST, BY_SIZE, filter, GROUPS).toRoom()) }
        val albums = async { db.browse().groupList(Query.groups(GroupKind.ALBUM, BY_SIZE, filter, GROUPS).toRoom()) }
        SearchResults(query, songs.await(), artists.await(), albums.await(), lines.await())
    }

    private suspend fun lines(query: SearchText): List<LineResult> = coroutineScope {
        val hits = LinkedHashMap<Long, String>()
        // Songs that have the words in this order come first. Among many others they would be missed.
        for (match in listOfNotNull(query.phrase(), query.allWords()))
            if (hits.size < LINES) dao.search(match, LINES + 10).forEach { hits.putIfAbsent(it.trackId, it.text) }
        // Finding the line in each text takes most of the time, so the cores share it.
        val found = hits.entries.chunked(PER_CORE)
            .map { part -> async { part.mapNotNull { (song, text) ->
                ensureActive() // the next letter makes this search useless
                query.find(Lrc.parse(text).lines)?.let { song to it }
            } } }.awaitAll().flatten()
            .sortedByDescending { it.second.score }.take(LINES)
        val songs = songs(found.map { it.first }).associateBy { it.id }
        found.mapNotNull { (id, hit) -> songs[id]?.let { LineResult(it, hit.line.text, hit.line.startMs) } }
    }

    private suspend fun songs(ids: List<Long>): List<Song> =
        ids.chunked(500).flatMap { db.browse().songList(Query.songs(it).toRoom()) }

    companion object {
        const val MAX_TEXT = 1024 * 1024
        private const val SONGS = 50
        private const val GROUPS = 12
        private const val LINES = 50
        private const val PER_CORE = 10
        private val BY_SIZE = listOf(Order(GroupSort.SONGS, true), Order(GroupSort.NAME))

        fun InputStream.readNBytesCompat(limit: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (out.size() < limit) {
                val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }

        /** Text has no zero bytes, unless it is UTF-16, which says so at its start. */
        fun ByteArray.isBinary(): Boolean {
            val utf16 = size >= 2 && (this[0].toInt() and 0xFF) + (this[1].toInt() and 0xFF) == 0xFF + 0xFE
            return !utf16 && take(4096).any { it == 0.toByte() }
        }

        fun name(resolver: ContentResolver, uri: Uri): String = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (_: Exception) {
            null
        } ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
    }
}

internal data class FactsRow(val id: Long, val title: String, val artist: String?, val name: String, val folder: String, val durationMs: Long) {
    fun facts() = SongFacts(id, title, artist, name.substringBeforeLast('.'), folder.substringAfterLast('/'), durationMs)
}
