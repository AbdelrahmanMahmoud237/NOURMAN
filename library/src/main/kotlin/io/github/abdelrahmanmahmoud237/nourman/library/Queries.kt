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
    /** Estimates, or null if the song was not heard yet. A song without a steady beat has no tempo. */
    val tempo: Int? = null, val energy: Int? = null,
) {
    /** Tells rows of one list apart, even when a playlist has the same song twice. */
    val key: Long get() = if (entry != 0L) entry else id
}

/** An album, artist, genre, folder or year. A null [name] means the songs that lack one. */
data class Group(val key: String, val name: String?, val detail: String?, val songs: Int, val durationMs: Long, val art: String?)

/** What the player shows about one song beyond its names. */
data class SongDetails(
    val albumId: Long?, val folder: String, val favorite: Boolean, val codec: String, val lossless: Boolean, val bits: Int, val sampleRate: Int, val bitrate: Int,
    /** Estimates. All but [tempo] are null together, if the song was not heard yet. */
    val tempo: Int? = null, val energy: Int? = null, val loudness: Int? = null, val brightness: Int? = null, val dynamics: Int? = null,
)

/** What an album page tells beyond its [Group]. [artist] is the key of the one artist, or null if its songs have several. */
data class AlbumFacts(val year: Int?, val artist: Long?)

data class BrokenFile(val name: String, val folder: String, val problem: Problem)

/** Which songs a list holds. */
sealed interface Scope {
    data object All : Scope
    data object RecentlyAdded : Scope
    data object RecentlyPlayed : Scope
    data object MostPlayed : Scope
    data object Favorites : Scope
    /** One group of [kind], identified by [Group.key]. */
    data class In(val kind: GroupKind, val key: String) : Scope
    /** The songs directly in a playlist or folder. */
    data class Playlist(val id: Long) : Scope
    data class Smart(val id: Long, val rules: Rules) : Scope
    /** These songs in this order. */
    data class Mix(val songs: List<Long>) : Scope
}

/** How a list is called where it has to be saved. Null for a mix, which is another one tomorrow. */
internal fun Scope.save(): String? = when (this) {
    Scope.All -> "all"
    Scope.RecentlyAdded -> "added"
    Scope.RecentlyPlayed -> "played"
    Scope.MostPlayed -> "most"
    Scope.Favorites -> "favorites"
    is Scope.In -> "in:${kind.name}:$key"
    is Scope.Playlist -> "playlist:$id"
    is Scope.Smart -> "playlist:$id"
    is Scope.Mix -> null
}

/** Smart playlists come back as ordinary ones, because only the database has their rules. */
internal fun scopeOf(saved: String): Scope? = when (saved.substringBefore(':')) {
    "all" -> Scope.All
    "added" -> Scope.RecentlyAdded
    "played" -> Scope.RecentlyPlayed
    "most" -> Scope.MostPlayed
    "favorites" -> Scope.Favorites
    "in" -> saved.split(':', limit = 3).let { parts -> GroupKind.entries.find { it.name == parts.getOrNull(1) }?.let { Scope.In(it, parts.getOrElse(2) { "" }) } }
    "playlist" -> saved.substringAfter(':').toLongOrNull()?.let(Scope::Playlist)
    else -> null
}

enum class GroupKind { ALBUM, ARTIST, ALBUM_ARTIST, GENRE, FOLDER, YEAR, VIBE }

enum class SongSort(internal vararg val sql: String) {
    TITLE("t.titleKey"), ARTIST("t.artistKey"), ALBUM("a.nameKey"), TRACK_NUMBER("IFNULL(t.disc, 1)", "t.track"), YEAR("t.year"),
    /** The order the user gave a playlist, or that of a mix. Only there. */
    POSITION("e.position"),
    DURATION("t.durationMs"), FORMAT("t.codec"), FILE_NAME("f.name COLLATE NOCASE"), ADDED("t.added"), PLAYS("t.plays"),
    TEMPO("y.tempo"), ENERGY("y.energy"), LAST_PLAYED("t.lastPlayed"),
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
            "t.favorite, t.plays, t.lastPlayed, IFNULL((SELECT positionMs FROM left_at WHERE trackId = t.id), 0) AS leftAtMs, y.tempo, y.energy, "
        private const val NO_ENTRY = "0 AS entry"
        private const val REST = "JOIN files f ON f.id = t.fileId LEFT JOIN albums a ON a.id = t.albumId LEFT JOIN analysis y ON y.trackId = t.id"
        private const val FROM = "FROM tracks t $REST"

        private fun image(kind: String, key: String) = "(SELECT image FROM pages WHERE page = '$kind:' || $key)"

        fun songs(scope: Scope, orders: List<Order<SongSort>>, filter: Filter) =
            songs(SONG + if (scope is Scope.Playlist) "e.id AS entry" else NO_ENTRY, scope, orders, filter)
        /** Songs whose title, artist or album have the words of [search]. Titles that begin with [text] come first. */
        fun search(search: SearchText, text: String, limit: Int): Query {
            val key = TextKey.of(text)
            return Query(
                "SELECT $SONG$NO_ENTRY FROM song_search JOIN tracks t ON t.id = song_search.rowid JOIN files f ON f.id = t.fileId " +
                    "LEFT JOIN albums a ON a.id = t.albumId LEFT JOIN analysis y ON y.trackId = t.id WHERE song_search MATCH ? AND t.available " +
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
                Scope.RecentlyPlayed -> where += "t.lastPlayed IS NOT NULL"
                Scope.MostPlayed -> where += "t.plays > 0"
                Scope.Favorites -> where += "t.favorite"
                is Scope.In -> where += inGroup(scope, args)
                is Scope.Playlist -> { where += "e.playlistId = ?"; args += scope.id }
                is Scope.Smart -> where += matching(scope.rules, args)
                is Scope.Mix -> Unit // the join leaves only its songs
            }
            // Only playlists and mixes have an order of their own.
            val known = if (scope is Scope.Playlist || scope is Scope.Mix) orders else orders.filter { it.by != SongSort.POSITION }
            val join = when (scope) {
                is Scope.Playlist -> "JOIN playlist_entries e ON e.trackId = t.id "
                is Scope.Mix -> "JOIN (${scope.songs.withIndex().joinToString(" UNION ALL ") { "SELECT ${it.value} AS id, ${it.index} AS position" }.ifEmpty { "SELECT 0 AS id, 0 AS position" }}) e ON e.id = t.id "
                else -> ""
            }
            if (filter.losslessOnly) where += "t.lossless"
            pattern(filter)?.let {
                where += "(t.titleKey LIKE ? ESCAPE '\\' OR t.artistKey LIKE ? ESCAPE '\\' OR a.nameKey LIKE ? ESCAPE '\\')"
                repeat(3) { _ -> args += it }
            }
            return Query(
                "SELECT $columns $FROM $join" +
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

        /**
         * What makes the songs of a vibe those that fit [rules], as far as the user did not decide otherwise. Without rules only the user
         * decides. With [songs], only these are looked at.
         */
        fun sort(vibe: Long, rules: Rules, songs: List<Long>?): List<Query> {
            val args = mutableListOf<Any>()
            val fits = if (rules.list.isEmpty()) "0" else matching(rules.copy(limit = null), args)
            val choice = "(SELECT belongs FROM vibe_choices WHERE vibeId = $vibe AND trackId = t.id)"
            fun among(column: String) = if (songs == null) "" else " AND $column IN (${songs.joinToString()})"
            val belonging = "SELECT t.id $FROM WHERE IFNULL($choice, IFNULL($fits, 0))${among("t.id")}"
            return listOf(
                Query("DELETE FROM vibe_songs WHERE vibeId = $vibe${among("trackId")} AND trackId NOT IN ($belonging)", args),
                Query("INSERT OR IGNORE INTO vibe_songs (vibeId, trackId) SELECT $vibe, id FROM ($belonging)", args),
            )
        }

        /** All vibes, even if they have no songs, and then the songs without one. */
        private fun vibes(orders: List<Order<GroupSort>>, filter: Filter): Query {
            val args = mutableListOf<Any>()
            val lossless = if (filter.losslessOnly) " AND t.lossless" else ""
            val columns = "COUNT(t.id) AS songs, IFNULL(SUM(t.durationMs), 0) AS durationMs, NULL AS art"
            val last = "MAX(t.year) AS year, MAX(t.added) AS added"
            val pattern = pattern(filter)?.also { args += it }
            val named = "SELECT CAST(g.id AS TEXT) AS \"key\", g.name AS name, NULL AS detail, $columns, g.nameKey AS nameKey, $last " +
                "FROM vibes g LEFT JOIN vibe_songs x ON x.vibeId = g.id LEFT JOIN tracks t ON t.id = x.trackId AND t.available$lossless " +
                (if (pattern == null) "" else "WHERE g.nameKey LIKE ? ESCAPE '\\' ") + "GROUP BY g.id"
            val others = "SELECT '', NULL, NULL, $columns, NULL, $last FROM tracks t " +
                "WHERE t.available$lossless AND NOT EXISTS (SELECT 1 FROM vibe_songs x WHERE x.trackId = t.id) HAVING COUNT(*) > 0"
            return Query(
                "SELECT * FROM ($named${if (pattern == null) " UNION ALL $others" else ""}) " +
                    "ORDER BY ${order(orders.map { listOf(it.by.sql) to it.descending }, "nameKey")}", args,
            )
        }

        /** [within] leaves only groups with songs in another one, such as the albums of an artist. [key] leaves only this one. */
        fun groups(
            kind: GroupKind, orders: List<Order<GroupSort>>, filter: Filter, limit: Int? = null, within: Scope.In? = null, key: String? = null,
        ): Query {
            if (kind == GroupKind.VIBE) return vibes(orders, filter).let { all -> if (key == null) all else Query("SELECT * FROM (${all.sql}) WHERE \"key\" = ?", all.args + key) }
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
                GroupKind.YEAR, GroupKind.VIBE -> listOf("t.year", "CAST(t.year AS TEXT)", "t.year", "")
            }
            // Albums show their artist, unless their songs disagree on it.
            val detail = if (kind != GroupKind.ALBUM) "NULL"
                else "CASE WHEN COUNT(DISTINCT t.albumArtistId) = 1 THEN (SELECT name FROM artists WHERE id = t.albumArtistId) END"
            val art = if (kind == GroupKind.ALBUM) "COALESCE(${image("album", "g.id")}, MIN($CERTAIN_ART), MIN($FILE_ART))"
                else if (kind == GroupKind.GENRE || kind == GroupKind.YEAR) "NULL" else image(if (kind == GroupKind.FOLDER) "folder" else "artist", id)
            val where = mutableListOf("t.available")
            if (filter.losslessOnly) where += "t.lossless"
            pattern(filter)?.let { where += "$nameKey LIKE ? ESCAPE '\\'"; args += it }
            if (within != null) where += inGroup(within, args)
            if (key != null) {
                where += inGroup(Scope.In(kind, key), args) // finds the songs by an index
                if (key.isNotEmpty()) { where += "CAST($id AS TEXT) = ?"; args += key } // a song can have several artists and genres
            }
            return Query(
                "SELECT IFNULL(CAST($id AS TEXT), '') AS \"key\", $name AS name, $detail AS detail, COUNT(*) AS songs, " +
                    "SUM(t.durationMs) AS durationMs, $art AS art, $nameKey AS nameKey, MAX(t.year) AS year, MAX(t.added) AS added " +
                    "FROM tracks t $join WHERE ${where.joinToString(" AND ")} GROUP BY $id " +
                    "ORDER BY ${order(orders.map { listOf(it.by.sql) to it.descending }, "nameKey")}" + if (limit == null) "" else " LIMIT $limit", args,
            )
        }

        /** The pictures of up to [limit] different albums in [scope], in the order of a playlist or else the newest first. */
        fun covers(scope: Scope, limit: Int): Query {
            val order = if (scope is Scope.Playlist || scope is Scope.Mix) "e.position" else "-IFNULL(t.year, 0)"
            val all = songs("$ART AS art, IFNULL(t.albumId, -t.id) AS album, $order AS place", scope, emptyList(), Filter())
            return Query("SELECT art, MIN(place) FROM (${all.sql}) WHERE art IS NOT NULL GROUP BY album ORDER BY MIN(place), album LIMIT $limit", all.args)
        }

        /** How many songs of [scope] were played at least once. */
        fun heard(scope: Scope): Query = songs("t.plays AS plays", scope, emptyList(), Filter()).let { Query("SELECT COUNT(*) FROM (${it.sql}) WHERE plays > 0", it.args) }

        private fun inside(span: Span): String {
            val day = "(l.startedAt / 60000 + l.zone) / 1440"
            // The first two conditions are only there for the index.
            return "l.startedAt >= ${(span.first - 1) * 86_400_000} AND l.startedAt < ${(span.end + 1) * 86_400_000} AND $day >= ${span.first} AND $day < ${span.end}"
        }

        /** The songs played most often in [span], also those that are gone. */
        fun topSongs(span: Span, limit: Int): Query {
            val top = "SELECT l.trackId, SUM(l.heardMs) AS heardMs, SUM(l.counted) AS times FROM listens l WHERE ${inside(span)} GROUP BY l.trackId " +
                "ORDER BY times DESC, heardMs DESC, l.trackId LIMIT $limit"
            return Query("SELECT $SONG$NO_ENTRY, h.heardMs, h.times, t.available AS here FROM ($top) h JOIN tracks t ON t.id = h.trackId $REST ORDER BY h.times DESC, h.heardMs DESC, t.id", emptyList())
        }

        /** The albums, artists or genres heard longest in [span]. */
        fun topGroups(kind: GroupKind, span: Span, limit: Int): Query {
            val (id, table, join) = when (kind) {
                GroupKind.ALBUM -> listOf("t.albumId", "albums", "")
                GroupKind.ARTIST -> listOf("x.artistId", "artists", "JOIN track_artists x ON x.trackId = l.trackId")
                GroupKind.GENRE -> listOf("x.genreId", "genres", "JOIN track_genres x ON x.trackId = l.trackId")
                else -> throw IllegalArgumentException("$kind")
            }
            val top = "SELECT $id AS id, SUM(l.heardMs) AS heardMs, SUM(l.counted) AS times FROM listens l JOIN tracks t ON t.id = l.trackId $join " +
                "WHERE ${inside(span)} AND $id IS NOT NULL GROUP BY 1 ORDER BY heardMs DESC, times DESC, 1 LIMIT $limit"
            return Query("SELECT CAST(g.id AS TEXT) AS \"key\", g.name, h.heardMs, h.times FROM ($top) h JOIN $table g ON g.id = h.id ORDER BY h.heardMs DESC, h.times DESC, g.id", emptyList())
        }

        fun history(): Query =
            Query("SELECT $SONG$NO_ENTRY, l.startedAt, l.zone, l.heardMs, t.available AS here FROM listens l JOIN tracks t ON t.id = l.trackId $REST ORDER BY l.startedAt DESC, l.trackId", emptyList())

        /** Looks like chance, but is the same for the same song on the same [day]. [Mixes.chance] does the same. */
        private fun chance(day: Long) = "((t.id * 48271 + $day * 16807) % 65521) / 65521.0"
        private const val ARTIST = "IFNULL(t.albumArtistId, -t.id)"
        /** Neither jingles nor recordings of whole evenings. */
        private const val SONGLIKE = "t.available AND t.durationMs BETWEEN 45000 AND 900000"

        /** The best songs by [score] (the lowest first). No artist gets more than a few of the places as long as there are others. */
        private fun mix(score: String, where: String, limit: Int, from: String = "FROM tracks t", songlike: Boolean = true) = Query(
            "SELECT id FROM (SELECT id, score, ROW_NUMBER() OVER (PARTITION BY artist ORDER BY score, id) AS place FROM " +
                "(SELECT t.id AS id, $ARTIST AS artist, $score AS score $from WHERE ${if (songlike) SONGLIKE else "t.available"} AND $where)) ORDER BY place > ${Mixes.BY_ONE}, score, id LIMIT $limit", emptyList(),
        )

        /** Songs whose place between the quietest and the liveliest one is close to [light]. */
        fun byLight(light: Float, day: Long, limit: Int, songlike: Boolean = true) = mix(
            "ABS(PERCENT_RANK() OVER (ORDER BY y.energy) - ${light.coerceIn(0f, 1f).toDouble()}) + 0.3 * ${chance(day)} - 0.06 * t.favorite", "y.energy IS NOT NULL", limit,
            "FROM tracks t JOIN analysis y ON y.trackId = t.id", songlike,
        )
        fun byChance(day: Long, limit: Int, songlike: Boolean = true) = mix(chance(day), "1", limit, songlike = songlike)
        fun unheard(day: Long, limit: Int) = mix(chance(day), "t.plays = 0 AND NOT EXISTS (SELECT 1 FROM listens l WHERE l.trackId = t.id)", limit)
        fun restedFavorites(day: Long, limit: Int) = mix(chance(day), "t.favorite AND IFNULL(t.lastPlayed, 0) < ${(day - 30) * 86_400_000}", limit)
        fun ofGenre(genre: Long, day: Long, limit: Int) = mix("${chance(day)} - 0.1 * t.favorite", "t.id IN (SELECT trackId FROM track_genres WHERE genreId = $genre)", limit)
        /** Of the songs that were played most until two months ago, some others each day. */
        fun forgotten(day: Long, limit: Int) = mix(
            chance(day), "t.id IN (SELECT id FROM tracks WHERE available AND plays > 2 AND lastPlayed < ${(day - 60) * 86_400_000} ORDER BY plays DESC, id LIMIT ${4 * limit})", limit,
        )

        /** What there is to compare all songs with [song]. */
        fun around(song: Long): Query {
            fun shares(table: String, id: String) = "t.id IN (SELECT a.trackId FROM $table a WHERE a.$id IN (SELECT b.$id FROM $table b WHERE b.trackId = $song))"
            return Query(
                "SELECT t.id, $ARTIST AS artist, t.year, y.tempo, y.energy, y.brightness, ${shares("track_genres", "genreId")} AS sameGenre, ${shares("track_artists", "artistId")} AS sameArtist " +
                    "FROM tracks t LEFT JOIN analysis y ON y.trackId = t.id WHERE $SONGLIKE OR t.id = $song", emptyList(),
            )
        }

        private fun inGroup(scope: Scope.In, args: MutableList<Any>): String {
            val none = scope.key.isEmpty()
            if (!none) args += if (scope.kind == GroupKind.FOLDER) scope.key else scope.key.toLong()
            fun column(name: String) = if (none) "$name IS NULL" else "$name = ?"
            fun link(table: String, id: String) =
                if (none) "NOT EXISTS (SELECT 1 FROM $table x WHERE x.trackId = t.id)"
                else "t.id IN (SELECT x.trackId FROM $table x WHERE x.$id = ?)" // begins with the few songs of the group
            return when (scope.kind) {
                GroupKind.ALBUM -> column("t.albumId")
                GroupKind.ALBUM_ARTIST -> column("t.albumArtistId")
                GroupKind.YEAR -> column("t.year")
                GroupKind.FOLDER -> if (none) { args += ""; "f.folder = ?" } else "f.folder = ?"
                GroupKind.ARTIST -> link("track_artists", "artistId")
                GroupKind.GENRE -> link("track_genres", "genreId")
                GroupKind.VIBE -> link("vibe_songs", "vibeId")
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
