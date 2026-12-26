// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query as Sql
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class PlaylistKind { FOLDER, SONGS, SMART }

/** A playlist or folder as lists show it. [songs] and [durationMs] count what is directly in it, and are 0 for smart playlists. */
data class Playlist(
    val id: Long, val parentId: Long?, val kind: PlaylistKind, val name: String, val rules: Rules?, val songs: Int, val durationMs: Long,
) {
    val scope: Scope get() = if (kind == PlaylistKind.SMART) Scope.Smart(id, rules ?: Rules()) else Scope.Playlist(id)
}

/** Entries that were taken out and can be put back. */
class RemovedEntries internal constructor(internal val entries: List<PlaylistEntry>) { val count get() = entries.size }

/** The outcome of reading a playlist file. [missing] names what is not in the library. */
data class ImportedPlaylist(val id: Long, val name: String, val found: Int, val missing: List<String>)

internal data class PlaylistInfo(
    val id: Long, val parentId: Long?, val kind: Int, val name: String, val rules: String?, val songs: Int, val durationMs: Long,
)

@Dao
internal interface PlaylistDao {
    @Sql(
        "SELECT p.id, p.parentId, p.kind, p.name, p.rules, COUNT(t.id) AS songs, IFNULL(SUM(t.durationMs), 0) AS durationMs FROM playlists p " +
            "LEFT JOIN playlist_entries e ON e.playlistId = p.id LEFT JOIN tracks t ON t.id = e.trackId AND t.available " +
            "GROUP BY p.id ORDER BY p.kind != 0, p.nameKey, p.id",
    )
    fun playlists(): Flow<List<PlaylistInfo>>

    @Insert suspend fun insert(playlist: PlaylistRow): Long
    @Sql("UPDATE playlists SET name = :name, nameKey = :key WHERE id = :id") suspend fun rename(id: Long, name: String, key: String)
    @Sql("UPDATE playlists SET rules = :rules WHERE id = :id") suspend fun setRules(id: Long, rules: String)
    @Sql("UPDATE playlists SET parentId = :parent WHERE id = :id") suspend fun setParent(id: Long, parent: Long?)
    @Sql("DELETE FROM playlists WHERE id = :id") suspend fun delete(id: Long)

    @Sql("SELECT MAX(position) FROM playlist_entries WHERE playlistId = :playlist") suspend fun lastPosition(playlist: Long): Long?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(entries: List<PlaylistEntry>)
    @Sql("SELECT * FROM playlist_entries WHERE id IN (:ids)") suspend fun entries(ids: List<Long>): List<PlaylistEntry>
    @Sql("DELETE FROM playlist_entries WHERE id IN (:ids)") suspend fun deleteEntries(ids: List<Long>)
    @Sql("SELECT position FROM playlist_entries WHERE playlistId = :playlist AND id != :except AND position > :after ORDER BY position LIMIT 1")
    suspend fun nextPosition(playlist: Long, after: Long, except: Long): Long?
    @Sql("UPDATE playlist_entries SET position = :position WHERE id = :id") suspend fun setPosition(id: Long, position: Long)
    @Sql("SELECT id FROM playlist_entries WHERE playlistId = :playlist ORDER BY position, id") suspend fun order(playlist: Long): List<Long>

    @Sql("SELECT t.id, t.title, t.titleKey, t.artist, t.artistKey, t.durationMs, f.location FROM tracks t JOIN files f ON f.id = t.fileId WHERE t.available")
    suspend fun songFiles(): List<SongFile>

    /** A scan may have taken songs away since the screen showed them. */
    @Sql("SELECT id FROM tracks WHERE id IN (:ids)") suspend fun existing(ids: List<Long>): List<Long>
    @Sql("SELECT COUNT(*) FROM playlists WHERE id = :id") suspend fun exists(id: Long): Int

    @Transaction suspend fun <T> batch(block: suspend () -> T): T = block()
}

/** Playlists and the folders they are kept in. */
internal class PlaylistStore(private val db: LibraryDatabase) {
    private val dao get() = db.playlists()

    val all: Flow<List<Playlist>> = db.playlists().playlists().distinctUntilChanged().map { rows ->
        rows.map { Playlist(it.id, it.parentId, PlaylistKind.entries[it.kind], it.name, it.rules?.let(Rules::decode), it.songs, it.durationMs) }
    }

    /** The list and its [songs] are saved in one step, so nobody finds it empty. */
    suspend fun create(name: String, kind: PlaylistKind, parent: Long?, rules: Rules? = null, songs: List<Long> = emptyList()): Long = dao.batch {
        dao.insert(PlaylistRow(0, parent, kind.ordinal, name, TextKey.of(name), rules?.encode())).also { put(it, songs) }
    }

    suspend fun rename(id: Long, name: String) = dao.rename(id, name, TextKey.of(name))
    suspend fun setRules(id: Long, rules: Rules) = dao.setRules(id, rules.encode())
    suspend fun delete(id: Long) = dao.delete(id)

    /** Puts a playlist or folder into another folder. Does nothing if that folder is inside of it. */
    suspend fun move(id: Long, parent: Long?) = dao.batch {
        val byId = all.first().associateBy { it.id }
        val above = generateSequence(parent) { byId[it]?.parentId }.take(byId.size + 1)
        if (id !in above && (parent == null || byId[parent]?.kind == PlaylistKind.FOLDER)) dao.setParent(id, parent)
    }

    suspend fun add(playlist: Long, songs: List<Long>) = dao.batch { if (dao.exists(playlist) > 0) put(playlist, songs) }

    private suspend fun put(playlist: Long, songs: List<Long>) {
        val there = songs.distinct().chunked(500).flatMap { dao.existing(it) }.toSet()
        val last = dao.lastPosition(playlist) ?: 0
        songs.filter { it in there }.mapIndexed { i, song -> PlaylistEntry(0, playlist, song, last + (i + 1) * GAP) }.chunked(500).forEach { dao.insert(it) }
    }

    suspend fun remove(entries: Collection<Long>): RemovedEntries = dao.batch {
        val parts = entries.chunked(500)
        RemovedEntries(parts.flatMap { dao.entries(it) }).also { parts.forEach { part -> dao.deleteEntries(part) } }
    }

    suspend fun putBack(removed: RemovedEntries) = dao.batch {
        removed.entries.filter { dao.exists(it.playlistId) > 0 }.chunked(500).forEach { part ->
            val there = dao.existing(part.map { it.trackId }).toSet()
            dao.insert(part.filter { it.trackId in there })
        }
    }

    /** Moves an entry to follow [after], or to the beginning. */
    suspend fun moveEntry(entry: Long, after: Long?) = dao.batch {
        val playlist = dao.entries(listOf(entry)).firstOrNull()?.playlistId ?: return@batch
        repeat(2) {
            val low = if (after == null) null else dao.entries(listOf(after)).firstOrNull()?.position ?: return@batch
            val high = dao.nextPosition(playlist, low ?: Long.MIN_VALUE, entry)
            val position = when {
                high == null -> (low ?: 0) + GAP
                low == null -> high - GAP
                high - low > 1 -> low + (high - low) / 2
                else -> null
            }
            if (position != null) { dao.setPosition(entry, position); return@batch }
            // No room between the two: number the whole playlist again.
            dao.order(playlist).forEachIndexed { i, id -> dao.setPosition(id, (i + 1) * GAP) }
        }
    }

    /** Everything that plays when [id] is played: for a folder what is in the folders and playlists in it, then its own songs. */
    suspend fun songs(id: Long): List<Song> {
        val nodes = all.first()
        val inside = nodes.groupBy { it.parentId }
        suspend fun of(playlist: Playlist): List<Song> = inside[playlist.id].orEmpty().flatMap { of(it) } + own(playlist)
        return nodes.find { it.id == id }?.let { of(it) }.orEmpty()
    }

    private suspend fun own(playlist: Playlist): List<Song> =
        db.browse().songList(Query.songs(playlist.scope, order(playlist.scope), Filter()).toRoom())

    suspend fun read(text: String, name: String, parent: Long?): ImportedPlaylist {
        val entries = M3u.parse(text)
        val finder = M3u.Finder(dao.songFiles())
        val songs = entries.map(finder::find)
        val found = songs.filterNotNull()
        val id = if (found.isEmpty()) 0 else create(name, PlaylistKind.SONGS, parent, songs = found)
        return ImportedPlaylist(id, name, found.size, entries.filterIndexed { i, _ -> songs[i] == null }.map { it.label })
    }

    suspend fun write(id: Long): String {
        val files = dao.songFiles().associateBy { it.id }
        val name = all.first().find { it.id == id }?.name.orEmpty()
        return M3u.write(name, songs(id).mapNotNull { files[it.id] })
    }

    companion object {
        private const val GAP = 1024L

        /** A playlist in its own order, a smart one as its rules say. */
        fun order(scope: Scope): List<Order<SongSort>> =
            if (scope is Scope.Smart) listOf(Order(scope.rules.sort, scope.rules.descending)) else listOf(Order(SongSort.POSITION))
    }
}
