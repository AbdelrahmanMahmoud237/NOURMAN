// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library


/** A song as lists show it. */
data class Song(
    val id: Long, val title: String, val artist: String?, val album: String?, val durationMs: Long, val codec: String,
    val track: Int?, val uri: String, val startMs: Long, val endMs: Long?,
    /** Identifies the picture for [Library.artwork]. Null if there is none. Changes when the picture may have changed. */
    val art: String?,
    /** Which entry of a playlist this is. 0 outside of playlists. */
    val entry: Long = 0,
    val favorite: Boolean = false, val plays: Int = 0, val lastPlayed: Long? = null,
    /** Where a long recording was left. */
    val leftAtMs: Long = 0,
) {
    /** Tells rows of one list apart, even when a playlist has the same song twice. */
    val key: Long get() = if (entry != 0L) entry else id
}

/** An album, artist, genre, folder or year. A null [name] means the songs that lack one. */
data class Group(val key: String, val name: String?, val detail: String?, val songs: Int, val durationMs: Long, val art: String?)

/** What the player shows about one song beyond its names. */
data class SongDetails(
    val albumId: Long?, val folder: String, val favorite: Boolean, val codec: String, val lossless: Boolean, val bits: Int, val sampleRate: Int, val bitrate: Int,
)

data class BrokenFile(val name: String, val folder: String, val problem: Problem)

/** Which songs a list holds. */
sealed interface Scope {
    data object All : Scope
    data object RecentlyAdded : Scope
    data object MostPlayed : Scope
    data object Favorites : Scope
    /** One group of [kind], identified by [Group.key]. */
    data class In(val kind: GroupKind, val key: String) : Scope
    /** The songs directly in a playlist or folder. */
    data class Playlist(val id: Long) : Scope
    data class Smart(val id: Long, val rules: Rules) : Scope
}

enum class GroupKind { ALBUM, ARTIST, ALBUM_ARTIST, GENRE, FOLDER, YEAR }

enum class SongSort(internal vararg val sql: String) {
    TITLE("t.titleKey"), ARTIST("t.artistKey"), ALBUM("a.nameKey"), TRACK_NUMBER("IFNULL(t.disc, 1)", "t.track"), YEAR("t.year"),
    /** The order the user gave a playlist. Only there. */
    POSITION("e.position"),
    DURATION("t.durationMs"), FORMAT("t.codec"), FILE_NAME("f.name COLLATE NOCASE"), ADDED("t.added"), PLAYS("t.plays"),
}

enum class GroupSort(internal val sql: String) { NAME("nameKey"), SONGS("songs"), DURATION("durationMs"), YEAR("year"), ADDED("added") }

/** One level of sorting. Lists sort by several, in order. */
data class Order<T>(val by: T, val descending: Boolean = false)

data class Filter(val text: String = "", val losslessOnly: Boolean = false)

/** Builds the browsing queries. Values from the user are always bound, never part of the SQL. */
internal class Query private constructor(val sql: String, val args: List<Any>) {
    companion object {
        private const val FILE_ART = "CASE WHEN f.art OR f.cover IS NOT NULL THEN t.id || '-' || (f.modified + f.coverModified) END"
        private const val CERTAIN_ART = "CASE WHEN f.art = $HAS_ART OR f.cover IS NOT NULL THEN $FILE_ART END"
        /** The user's picture for the song comes first, then the one for its album. */
        private val ART = "COALESCE(${image("song", "t.id")}, ${image("album", "t.albumId")}, $FILE_ART)"
        private val SONG = "t.id, t.title, t.artist, a.name AS album, t.durationMs, t.codec, t.track, f.uri, t.startMs, t.endMs, $ART AS art, " +
            "t.favorite, t.plays, t.lastPlayed, IFNULL((SELECT positionMs FROM left_at WHERE trackId = t.id), 0) AS leftAtMs, "
        private const val NO_ENTRY = "0 AS entry"
        private const val FROM = "FROM tracks t JOIN files f ON f.id = t.fileId LEFT JOIN albums a ON a.id = t.albumId"

        private fun image(kind: String, key: String) = "(SELECT image FROM pages WHERE page = '$kind:' || $key)"

        fun songs(scope: Scope, orders: List<Order<SongSort>>, filter: Filter) =
            songs(SONG + if (scope is Scope.Playlist) "e.id AS entry" else NO_ENTRY, scope, orders, filter)
        /** Songs whose title, artist or album have the words of [search]. Titles that begin with [text] come first. */
        fun search(search: SearchText, text: String, limit: Int): Query {
            val key = TextKey.of(text)
            return Query(
                "SELECT $SONG$NO_ENTRY FROM song_search JOIN tracks t ON t.id = song_search.rowid JOIN files f ON f.id = t.fileId " +
                    "LEFT JOIN albums a ON a.id = t.albumId WHERE song_search MATCH ? AND t.available " +
                    "ORDER BY t.titleKey = ? DESC, t.titleKey LIKE ? ESCAPE '\\' DESC, bm25(song_search, 10.0, 4.0, 2.0), t.id LIMIT ?",
                listOf(search.allWords(), key, escaped(key) + "%", limit.toLong()),
            )
        }

        /** These songs, in no particular order. */
        fun songs(ids: List<Long>) = Query(
            "SELECT $SONG$NO_ENTRY $FROM WHERE t.available AND t.id IN (${ids.joinToString()})", emptyList(),
        )

        fun songIds(scope: Scope, orders: List<Order<SongSort>>, filter: Filter) = songs("t.id", scope, orders, filter)

        private fun songs(columns: String, scope: Scope, orders: List<Order<SongSort>>, filter: Filter): Query {
            val args = mutableListOf<Any>()
            val where = mutableListOf("t.available")
            when (scope) {
                Scope.All, Scope.RecentlyAdded -> Unit
                Scope.MostPlayed -> where += "t.plays > 0"
                Scope.Favorites -> where += "t.favorite"
                is Scope.In -> where += inGroup(scope, args)
                is Scope.Playlist -> { where += "e.playlistId = ?"; args += scope.id }
                is Scope.Smart -> where += matching(scope.rules, args)
            }
            // Only playlists have an order of their own.
            val known = if (scope is Scope.Playlist) orders else orders.filter { it.by != SongSort.POSITION }
            if (filter.losslessOnly) where += "t.lossless"
            pattern(filter)?.let {
                where += "(t.titleKey LIKE ? ESCAPE '\\' OR t.artistKey LIKE ? ESCAPE '\\' OR a.nameKey LIKE ? ESCAPE '\\')"
                repeat(3) { _ -> args += it }
            }
            return Query(
                "SELECT $columns $FROM ${if (scope is Scope.Playlist) "JOIN playlist_entries e ON e.trackId = t.id " else ""}" +
                    "WHERE ${where.joinToString(" AND ")} ORDER BY ${order(known.map { it.by.sql.toList() to it.descending }, if (scope is Scope.Playlist) "e.id" else "t.id")}", args,
            )
        }

        /** With a limit, the songs that count are found first, so that a filter over them does not let others move up. */
        private fun matching(rules: Rules, args: MutableList<Any>): String {
            val now = System.currentTimeMillis()
            val tests = rules.list.map { it.sql(args, now) }
            val all = if (tests.isEmpty()) "1" else tests.joinToString(if (rules.all) " AND " else " OR ", "(", ")")
            val limit = rules.limit ?: return all
            return "t.id IN (SELECT t.id $FROM WHERE t.available AND $all ORDER BY ${order(listOf(rules.sort.sql.toList() to rules.descending), "t.id")} LIMIT $limit)"
        }

        fun groups(kind: GroupKind, orders: List<Order<GroupSort>>, filter: Filter, limit: Int? = null): Query {
            val args = mutableListOf<Any>()
            // Songs without the property form one group with an empty key, shown last by name.
            val (id, name, nameKey, join) = when (kind) {
                GroupKind.ALBUM -> listOf("g.id", "g.name", "g.nameKey", "JOIN files f ON f.id = t.fileId LEFT JOIN albums g ON g.id = t.albumId")
                GroupKind.ALBUM_ARTIST -> listOf("g.id", "g.name", "g.key", "LEFT JOIN artists g ON g.id = t.albumArtistId")
                GroupKind.ARTIST -> listOf(
                    "g.id", "g.name", "g.key",
                    "LEFT JOIN track_artists x ON x.trackId = t.id LEFT JOIN artists g ON g.id = x.artistId",
                )
                GroupKind.GENRE -> listOf(
                    "g.id", "g.name", "g.key",
                    "LEFT JOIN track_genres x ON x.trackId = t.id LEFT JOIN genres g ON g.id = x.genreId",
                )
                GroupKind.FOLDER -> listOf("f.folder", "f.folder", "f.folder COLLATE NOCASE", "JOIN files f ON f.id = t.fileId")
                GroupKind.YEAR -> listOf("t.year", "CAST(t.year AS TEXT)", "t.year", "")
            }
            // Albums show their artist, unless their songs disagree on it.
            val detail = if (kind != GroupKind.ALBUM) "NULL"
                else "CASE WHEN COUNT(DISTINCT t.albumArtistId) = 1 THEN (SELECT name FROM artists WHERE id = t.albumArtistId) END"
            val art = if (kind == GroupKind.ALBUM) "COALESCE(${image("album", "g.id")}, MIN($CERTAIN_ART), MIN($FILE_ART))"
                else if (kind == GroupKind.GENRE || kind == GroupKind.YEAR) "NULL" else image(if (kind == GroupKind.FOLDER) "folder" else "artist", id)
            val where = mutableListOf("t.available")
            if (filter.losslessOnly) where += "t.lossless"
            pattern(filter)?.let { where += "$nameKey LIKE ? ESCAPE '\\'"; args += it }
            return Query(
                "SELECT IFNULL(CAST($id AS TEXT), '') AS \"key\", $name AS name, $detail AS detail, COUNT(*) AS songs, " +
                    "SUM(t.durationMs) AS durationMs, $art AS art, $nameKey AS nameKey, MAX(t.year) AS year, MAX(t.added) AS added " +
                    "FROM tracks t $join WHERE ${where.joinToString(" AND ")} GROUP BY $id " +
                    "ORDER BY ${order(orders.map { listOf(it.by.sql) to it.descending }, "nameKey")}" + if (limit == null) "" else " LIMIT $limit", args,
            )
        }

        private fun inGroup(scope: Scope.In, args: MutableList<Any>): String {
            val none = scope.key.isEmpty()
            if (!none) args += if (scope.kind == GroupKind.FOLDER) scope.key else scope.key.toLong()
            fun column(name: String) = if (none) "$name IS NULL" else "$name = ?"
            fun link(table: String, id: String) =
                if (none) "NOT EXISTS (SELECT 1 FROM $table x WHERE x.trackId = t.id)"
                else "EXISTS (SELECT 1 FROM $table x WHERE x.trackId = t.id AND x.$id = ?)"
            return when (scope.kind) {
                GroupKind.ALBUM -> column("t.albumId")
                GroupKind.ALBUM_ARTIST -> column("t.albumArtistId")
                GroupKind.YEAR -> column("t.year")
                GroupKind.FOLDER -> if (none) { args += ""; "f.folder = ?" } else "f.folder = ?"
                GroupKind.ARTIST -> link("track_artists", "artistId")
                GroupKind.GENRE -> link("track_genres", "genreId")
            }
        }

        private fun pattern(filter: Filter): String? = TextKey.of(filter.text).takeIf(String::isNotEmpty)
            ?.let { "%${escaped(it)}%" }

        internal fun escaped(key: String) = key.replace(Regex("[\\\\%_]")) { "\\" + it.value }

        /** Missing values go last in either direction. */
        private fun order(levels: List<Pair<List<String>, Boolean>>, last: String): String =
            (levels + (listOf(last) to false)).flatMap { (columns, descending) ->
                columns.map { "$it ${if (descending) "DESC" else "ASC"} NULLS LAST" }
            }.joinToString()
    }
}
