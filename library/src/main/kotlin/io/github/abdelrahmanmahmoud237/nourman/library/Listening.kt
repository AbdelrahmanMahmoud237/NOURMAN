// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.room3.Dao
import androidx.room3.DaoReturnTypeConverters
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query as Sql
import androidx.room3.RawQuery
import androidx.room3.RoomRawQuery
import androidx.room3.Transaction
import androidx.room3.paging.PagingSourceDaoReturnTypeConverter
import java.io.IOException
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

/** The days from [first] to the one before [end], counted since 1970, as the calendar on the wall showed them. */
data class Span(val first: Long, val end: Long) { val days: Int get() = (end - first).toInt() }

/** What was heard in a [Span]. [plays] are songs of which enough was heard, and [days] those with music. */
data class Totals(val heardMs: Long, val plays: Int, val songs: Int, val artists: Int, val albums: Int, val days: Int)

data class HeardDay(val day: Long, val heardMs: Long, val plays: Int)

/** [weekday] is 0 for Monday. */
data class HeardHour(val weekday: Int, val hour: Int, val heardMs: Long)

/** [here] is false if the song is not on the phone any more. */
data class HeardSong(@Embedded val song: Song, val heardMs: Long, val times: Int, val here: Boolean)
data class HeardGroup(val group: Group, val heardMs: Long, val times: Int, val here: Boolean)

/** A song as one point of a [Span]: the day it was first heard in it, how often it was played, and whether it was heard for the first time. */
data class HeardDot(val song: Long, val day: Long, val times: Int, val new: Boolean)

/** How the songs were, weighted by how long they were heard. [heardMs] is the time of those that were analyzed. */
data class Mood(val energy: Int, val tempo: Int?, val heardMs: Long)

/** One time a song was heard. [zone] says how many minutes the clock on the wall was ahead of UTC. */
data class Listen(@Embedded val song: Song, val startedAt: Long, val zone: Int, val heardMs: Long, val here: Boolean) {
    /** The day it began, as in [Span]. */
    val day: Long get() = Math.floorDiv(startedAt / 60_000 + zone, 1440L)
}

/** A list the user played from. [group] or [playlist] tell more about it, if it is one. */
data class Recent(val scope: Scope, val group: Group?, val playlist: Playlist?) {
    /** Finds it again, see [Library.recent]. */
    val id: String get() = scope.save().orEmpty()
}

/** Days in a row with music. [last] is the longest one's last day. */
data class Streak(val now: Int, val longest: Int, val last: Long) {
    companion object {
        /** [days] are in order. Today does not end a streak: it is not over yet. */
        fun of(days: List<HeardDay>, today: Long): Streak {
            var run = 0
            var before = Long.MIN_VALUE
            var best = Streak(0, 0, 0)
            for (day in days) if (day.plays > 0) {
                run = if (day.day == before + 1) run + 1 else 1
                before = day.day
                if (run > best.longest) best = Streak(0, run, before)
            }
            return best.copy(now = if (before >= today - 1) run else 0)
        }
    }
}

/**
 * One time a song was heard for some seconds or more. The history never leaves the phone, except in a backup that the user writes.
 * A song can begin only once at a time, so the time tells its listens apart.
 */
@Entity(
    "listens", primaryKeys = ["startedAt", "trackId"], indices = [Index("trackId")],
    foreignKeys = [ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
)
internal data class ListenRow(
    /** Milliseconds since 1970. */
    val startedAt: Long,
    val trackId: Long,
    /** Minutes the clock on the wall was ahead of UTC. Whoever travels keeps their evenings. */
    val zone: Int,
    val heardMs: Long,
    /** Whether it was enough for a play. */
    val counted: Boolean,
)

/** Rows of a backup whose song was not found yet. [place] is written like that of a [PortablePage]. */
@Entity("listens_waiting", primaryKeys = ["place", "startedAt"])
internal data class WaitingListen(val place: String, val startedAt: Long, val zone: Int, val heardMs: Long, val counted: Boolean)

/** When a list was last played from. [scope] is what [save] makes of it. */
@Entity("recents")
internal data class RecentRow(@PrimaryKey val scope: String, val at: Long)

/** All listens of one song: four numbers for each, as in [ListenRow]. */
class PortableListens(val place: List<String>, val numbers: LongArray)

private const val DAY = "((l.startedAt / 60000 + l.zone) / 1440)"
// The first two conditions are only there for the index.
private const val INSIDE = "l.startedAt >= (:first - 1) * 86400000 AND l.startedAt < (:end + 1) * 86400000 AND $DAY >= :first AND $DAY < :end"
private const val FIRST_HEARD = "(SELECT l.trackId, MIN($DAY) AS day, SUM(l.counted) AS times FROM listens l GROUP BY l.trackId)"

@Dao
@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)
internal interface ListeningDao {
    @Sql(
        "INSERT INTO listens (startedAt, trackId, zone, heardMs, counted) SELECT :startedAt, id, :zone, :heardMs, :counted FROM tracks WHERE id = :song " +
            "ON CONFLICT (startedAt, trackId) DO UPDATE SET heardMs = MAX(heardMs, excluded.heardMs), counted = MAX(counted, excluded.counted)",
    )
    suspend fun note(song: Long, startedAt: Long, zone: Int, heardMs: Long, counted: Boolean)

    /** Emits a new number whenever something changed. */
    @Sql("SELECT IFNULL(SUM(heardMs), 0) + COUNT(*) FROM listens") fun changes(): Flow<Long>
    @Sql("SELECT (l.startedAt / 60000 + l.zone) / 1440 FROM listens l ORDER BY l.startedAt LIMIT 1") fun firstDay(): Flow<Long?>

    @Sql(
        "SELECT IFNULL(SUM(l.heardMs), 0) AS heardMs, IFNULL(SUM(l.counted), 0) AS plays, COUNT(DISTINCT l.trackId) AS songs, " +
            "(SELECT COUNT(DISTINCT x.artistId) FROM listens l JOIN track_artists x ON x.trackId = l.trackId WHERE $INSIDE) AS artists, " +
            "(SELECT COUNT(DISTINCT t.albumId) FROM listens l JOIN tracks t ON t.id = l.trackId WHERE $INSIDE) AS albums, " +
            "COUNT(DISTINCT $DAY) AS days FROM listens l WHERE $INSIDE",
    )
    suspend fun totals(first: Long, end: Long): Totals

    @Sql("SELECT $DAY AS day, SUM(l.heardMs) AS heardMs, SUM(l.counted) AS plays FROM listens l WHERE $INSIDE GROUP BY 1 ORDER BY 1")
    suspend fun days(first: Long, end: Long): List<HeardDay>

    // The first day of 1970 was a Thursday.
    @Sql("SELECT ($DAY + 3) % 7 AS weekday, (l.startedAt / 60000 + l.zone) / 60 % 24 AS hour, SUM(l.heardMs) AS heardMs FROM listens l WHERE $INSIDE GROUP BY 1, 2")
    suspend fun hours(first: Long, end: Long): List<HeardHour>

    /** Songs that were played before there was a history are not new. */
    @Sql("SELECT COUNT(*) FROM $FIRST_HEARD h JOIN tracks t ON t.id = h.trackId WHERE h.day >= :first AND h.day < :end AND h.times > 0 AND t.plays <= h.times")
    suspend fun newSongs(first: Long, end: Long): Int
    @Sql(
        "SELECT COUNT(*) FROM (SELECT x.artistId FROM track_artists x JOIN tracks t ON t.id = x.trackId LEFT JOIN $FIRST_HEARD h ON h.trackId = t.id " +
            "GROUP BY x.artistId HAVING MIN(h.day) >= :first AND MIN(h.day) < :end AND SUM(h.times) > 0 AND MAX(t.plays - IFNULL(h.times, 0)) <= 0)",
    )
    suspend fun newArtists(first: Long, end: Long): Int

    @Sql(
        "SELECT l.trackId AS song, MIN($DAY) AS day, SUM(l.counted) AS times, (h.day >= :first AND h.times > 0 AND t.plays <= h.times) AS new FROM listens l " +
            "JOIN $FIRST_HEARD h ON h.trackId = l.trackId JOIN tracks t ON t.id = l.trackId WHERE $INSIDE GROUP BY l.trackId ORDER BY MIN(l.startedAt), l.trackId",
    )
    suspend fun dots(first: Long, end: Long): List<HeardDot>

    @Sql("SELECT $DAY AS day, SUM(l.heardMs) AS heardMs, SUM(l.counted) AS plays FROM listens l WHERE l.trackId = :song AND $INSIDE GROUP BY 1 ORDER BY 1")
    suspend fun daysOf(song: Long, first: Long, end: Long): List<HeardDay>

    @Sql(
        "SELECT * FROM (SELECT SUM(l.heardMs * y.energy) / SUM(l.heardMs) AS energy, SUM(l.heardMs * y.tempo) / SUM(CASE WHEN y.tempo IS NOT NULL THEN l.heardMs END) AS tempo, " +
            "SUM(l.heardMs) AS heardMs FROM listens l JOIN analysis y ON y.trackId = l.trackId WHERE y.energy IS NOT NULL AND $INSIDE) WHERE heardMs > 0",
    )
    suspend fun mood(first: Long, end: Long): Mood?
    @Sql("SELECT CAST(AVG(y.energy) AS INTEGER) FROM analysis y JOIN tracks t ON t.id = y.trackId WHERE t.available AND y.energy IS NOT NULL")
    suspend fun usualEnergy(): Int?

    @RawQuery suspend fun songs(query: RoomRawQuery): List<HeardSong>
    @RawQuery suspend fun groups(query: RoomRawQuery): List<TopRow>
    @RawQuery(observedEntities = [ListenRow::class, TrackRow::class, FileRow::class, PageRow::class]) fun history(query: RoomRawQuery): PagingSource<Int, Listen>

    @Sql("INSERT OR REPLACE INTO recents (scope, at) VALUES (:scope, :at)") suspend fun setRecent(scope: String, at: Long)
    @Sql("DELETE FROM recents WHERE scope NOT IN (SELECT scope FROM recents ORDER BY at DESC LIMIT 40)") suspend fun trimRecents()
    @Sql("SELECT scope FROM recents ORDER BY at DESC") fun recents(): Flow<List<String>>

    @Sql("DELETE FROM listens") suspend fun clear()
    @Sql("DELETE FROM listens_waiting") suspend fun clearWaiting()
    @Sql("DELETE FROM recents") suspend fun clearRecents()

    @Sql("SELECT * FROM listens ORDER BY trackId, startedAt") suspend fun all(): List<ListenRow>
    @Sql("SELECT * FROM listens_waiting ORDER BY place, startedAt") suspend fun allWaiting(): List<WaitingListen>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun wait(rows: List<WaitingListen>)
    @Sql("SELECT DISTINCT place FROM listens_waiting") suspend fun waiting(): List<String>
    @Sql("INSERT OR IGNORE INTO listens (startedAt, trackId, zone, heardMs, counted) SELECT startedAt, :song, zone, heardMs, counted FROM listens_waiting WHERE place = :place")
    suspend fun arrive(place: String, song: Long)
    @Sql("DELETE FROM listens_waiting WHERE place = :place") suspend fun arrived(place: String)
    /** The number of plays is as large as the history says, at least. */
    @Sql(
        "UPDATE tracks SET plays = MAX(plays, (SELECT IFNULL(SUM(counted), 0) FROM listens WHERE trackId = :song)), " +
            "lastPlayed = MAX(IFNULL(lastPlayed, 0), (SELECT MAX(startedAt) FROM listens WHERE trackId = :song)) WHERE id = :song",
    )
    suspend fun countAgain(song: Long)

    @Transaction suspend fun <T> batch(block: suspend () -> T): T = block()
}

internal data class TopRow(val key: String, val name: String, val heardMs: Long, val times: Int)

/** What was heard, when, and what that adds up to. Everything stays on this phone. */
class Listening internal constructor(private val db: LibraryDatabase, private val settings: DataStore<Preferences>) {
    private val dao get() = db.listening()

    /** Whether listening is remembered. */
    val on: Flow<Boolean> = settings.data.map { it[ON] ?: true }.distinctUntilChanged()
    suspend fun setOn(on: Boolean) { settings.edit { it[ON] = on } }

    /** Forgets everything, but not how often each song was played, because lists use that. */
    suspend fun clear() = dao.batch { dao.clear(); dao.clearWaiting(); dao.clearRecents() }

    /** Emits at once, and again whenever more was heard. */
    val changes: Flow<Unit> get() = dao.changes().distinctUntilChanged().map { }
    /** The first day of the history. */
    val firstDay: Flow<Long?> get() = dao.firstDay().distinctUntilChanged()

    internal suspend fun note(song: Long, startedAt: Long, heardMs: Long, counted: Boolean, zone: Int = TimeZone.getDefault().getOffset(startedAt) / 60_000) {
        if (on.first()) dao.note(song, startedAt, zone, heardMs, counted)
    }

    suspend fun totals(span: Span): Totals = dao.totals(span.first, span.end)
    /** Only the days with music, in order. */
    suspend fun days(span: Span): List<HeardDay> = dao.days(span.first, span.end)
    suspend fun hours(span: Span): List<HeardHour> = dao.hours(span.first, span.end)
    /** How many songs were heard for the first time, and how many artists. */
    suspend fun discovered(span: Span): Pair<Int, Int> = dao.newSongs(span.first, span.end) to dao.newArtists(span.first, span.end)
    /** Every song that was heard, in the order of the first time. */
    suspend fun dots(span: Span): List<HeardDot> = dao.dots(span.first, span.end)
    /** The days on which this song was heard. */
    suspend fun daysOf(song: Long, span: Span): List<HeardDay> = dao.daysOf(song, span.first, span.end)
    /** Null if none of the songs was analyzed. */
    suspend fun mood(span: Span): Mood? = dao.mood(span.first, span.end)
    /** The average energy of all songs here. */
    suspend fun usualEnergy(): Int? = dao.usualEnergy()

    /** The songs played most often. */
    suspend fun songs(span: Span, limit: Int): List<HeardSong> = withContext(Dispatchers.IO) { dao.songs(Query.topSongs(span, limit).toRoom()) }

    /** The albums, artists or genres that were heard longest. */
    suspend fun groups(kind: GroupKind, span: Span, limit: Int): List<HeardGroup> = withContext(Dispatchers.IO) {
        dao.groups(Query.topGroups(kind, span, limit).toRoom()).map { row ->
            val group = db.browse().groupList(Query.groups(kind, emptyList(), Filter(), key = row.key).toRoom()).firstOrNull()
            HeardGroup(group ?: Group(row.key, row.name, null, 0, 0, null), row.heardMs, row.times, group != null)
        }
    }

    /** Everything that was heard, the latest first. */
    fun history(): Flow<PagingData<Listen>> = Pager(PagingConfig(pageSize = 60, maxSize = 420)) { dao.history(Query.history().toRoom()) }.flow

    internal suspend fun played(scope: Scope) {
        val name = scope.save() ?: return
        if (on.first()) dao.batch { dao.setRecent(name, System.currentTimeMillis()); dao.trimRecents() }
    }
    internal val recents: Flow<List<Scope>> get() = dao.recents().distinctUntilChanged().map { all -> all.mapNotNull(::scopeOf) }

    /** Everything for a backup, one song after the other. */
    internal suspend fun export(): List<PortableListens> {
        val songs = db.pages().songs().associateBy { it.id }
        val here = dao.all().groupBy { it.trackId }.mapNotNull { (song, rows) ->
            songs[song]?.let { place -> PortableListens(place.place(), numbers(rows.size) { rows[it].run { longArrayOf(startedAt, zone.toLong(), heardMs, if (counted) 1 else 0) } }) }
        }
        val waiting = dao.allWaiting().groupBy { it.place }.mapNotNull { (place, rows) ->
            places(place)?.let { PortableListens(it, numbers(rows.size) { i -> rows[i].run { longArrayOf(startedAt, zone.toLong(), heardMs, if (counted) 1 else 0) } }) }
        }
        return here + waiting
    }

    /** Adds the listens of a backup to those that are here. What is in both counts once. */
    internal suspend fun import(all: List<PortableListens>) {
        dao.batch {
            for (one in all) {
                val place = JSONArray(one.place).toString()
                List(one.numbers.size / 4) { i ->
                    WaitingListen(place, one.numbers[4 * i], one.numbers[4 * i + 1].toInt(), one.numbers[4 * i + 2], one.numbers[4 * i + 3] != 0L)
                }.chunked(500).forEach { dao.wait(it) }
            }
        }
        arrive(db)
    }

    private fun numbers(rows: Int, row: (Int) -> LongArray) = LongArray(rows * 4).also { all -> for (i in 0 until rows) row(i).copyInto(all, i * 4) }

    companion object {
        internal val ON = booleanPreferencesKey("history.on")

        /** Gives listens that wait to songs that are here now. */
        internal suspend fun arrive(db: LibraryDatabase) {
            val dao = db.listening()
            val waiting = dao.waiting().ifEmpty { return }
            val finder = SongFinder(db.pages().songs())
            dao.batch {
                for (text in waiting) {
                    val song = places(text)?.let(finder::find) ?: continue
                    dao.arrive(text, song)
                    dao.arrived(text)
                    dao.countAgain(song)
                }
            }
        }

        private fun places(text: String): List<String>? = try { JSONArray(text).let { all -> List(all.length(), all::getString) } } catch (e: JSONException) { null }

        /** One line for each song and one for each time it was heard. */
        fun write(all: List<PortableListens>, out: Appendable) {
            for (song in all) {
                out.append(JSONArray(song.place).toString()).append('\n')
                for (i in song.numbers.indices) out.append(song.numbers[i].toString()).append(if (i % 4 == 3) '\n' else ' ')
            }
        }

        /** Reads what [write] wrote. Everything is checked, because the file can come from anywhere. */
        fun read(lines: Sequence<String>): List<PortableListens> {
            val all = ArrayList<PortableListens>()
            var place: List<String>? = null
            var numbers = LongArray(64)
            var size = 0
            fun finish() { place?.let { all += PortableListens(it, numbers.copyOf(size)) }; size = 0 }
            for (line in lines) {
                if (line.isEmpty()) continue
                if (line[0] == '[') {
                    finish()
                    place = places(line) ?: throw IOException("a song without a place")
                    continue
                }
                val row = line.split(' ').map { it.toLongOrNull() ?: throw IOException("not a number") }
                val fits = place != null && row.size == 4 && row[0] in 0..MAX_TIME && row[1] in -MAX_ZONE..MAX_ZONE && row[2] in 0..MAX_HEARD && row[3] in 0..1
                if (!fits) throw IOException("not a listen")
                if (size + 4 > numbers.size) numbers = numbers.copyOf(size * 2)
                for (n in row) numbers[size++] = n
            }
            finish()
            return all
        }

        private const val MAX_TIME = 4_102_444_800_000 // the year 2100
        private const val MAX_ZONE = 18 * 60L
        private const val MAX_HEARD = 7 * 86_400_000L
    }
}
