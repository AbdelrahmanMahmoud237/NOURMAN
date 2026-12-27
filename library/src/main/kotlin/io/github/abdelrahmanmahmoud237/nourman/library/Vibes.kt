// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Transaction
import androidx.room3.useWriterConnection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.room3.Query as Sql

/** A mood of music. Songs belong to it because of its [rules], or because the user said so. */
data class Vibe(val id: Long, val name: String, val rules: Rules) {
    companion object {
        /** What rules of a vibe can look at: how a song sounds, and what does not change by listening to it. */
        val FIELDS = listOf(
            Field.ENERGY, Field.TEMPO, Field.BRIGHTNESS, Field.DYNAMICS, Field.LOUDNESS, Field.GENRE, Field.ARTIST, Field.ALBUM_ARTIST, Field.ALBUM,
            Field.TITLE, Field.FOLDER, Field.YEAR, Field.MINUTES,
        )

        /** Short, on one line, and without the sign that separates names from values in settings. */
        fun cleanName(name: String) = name.replace(Regex("[\\s=]+"), " ").trim().take(40)

        private fun rules(vararg rules: Rule) = Rules(rules = rules.toList())
        private fun atLeast(field: Field, value: Int) = Rule(field, Test.AT_LEAST, "$value")
        private fun atMost(field: Field, value: Int) = Rule(field, Test.AT_MOST, "$value")

        /** The vibes everybody begins with, in the order of the names in the resources. */
        internal val DEFAULTS = listOf(
            rules(atMost(Field.ENERGY, 45), atMost(Field.TEMPO, 115)), // Chill
            rules(atLeast(Field.ENERGY, 70), atLeast(Field.TEMPO, 100)), // Hype
            rules(atMost(Field.BRIGHTNESS, 45), atLeast(Field.ENERGY, 35)), // Dark
            rules(atMost(Field.DYNAMICS, 6), atLeast(Field.ENERGY, 20), atMost(Field.ENERGY, 60)), // Focus
            rules(atMost(Field.ENERGY, 38), atMost(Field.BRIGHTNESS, 50)), // Melancholy
        )
    }
}

/** What the user said about a song and a vibe. */
enum class VibeChoice { NEVER, ALWAYS }

/** The vibes of one song. A vibe without a choice of the user is there because of its rules. */
data class SongVibes(val fitting: Set<Long> = emptySet(), val choices: Map<Long, VibeChoice> = emptyMap())

/** A vibe in a backup. */
data class PortableVibe(val name: String, val rules: String)

@Entity("vibes")
internal data class VibeRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val nameKey: String, val rules: String)

/** The songs of each vibe, as its rules and the choices of the user make them. Kept up to date by [VibeStore.sort]. */
@Entity(
    "vibe_songs", primaryKeys = ["vibeId", "trackId"], indices = [Index("trackId")],
    foreignKeys = [
        ForeignKey(VibeRow::class, ["id"], ["vibeId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
)
internal data class VibeSong(val vibeId: Long, val trackId: Long)

/** The user's word on a song, which counts more than the rules. */
@Entity(
    "vibe_choices", primaryKeys = ["vibeId", "trackId"], indices = [Index("trackId")],
    foreignKeys = [
        ForeignKey(VibeRow::class, ["id"], ["vibeId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
)
internal data class ChoiceRow(val vibeId: Long, val trackId: Long, val belongs: Boolean)

/** What was heard in a song. Everything is null if there was nothing to hear, and [tempo] also if nothing repeats steadily. */
@Entity("analysis", foreignKeys = [ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)])
internal data class AnalysisRow(
    @PrimaryKey val trackId: Long,
    /** The content that was heard. Another one has to be heard again. */
    val hash: String,
    /** [Estimates.VERSION] at that time. */
    val version: Int,
    /** Beats per minute. */
    val tempo: Int?,
    /** 0 to 100. */
    val energy: Int?,
    /** LUFS, below 0. */
    val loudness: Int?,
    /** 0 to 100. */
    val brightness: Int?,
    /** dB between quiet and loud passages. */
    val dynamics: Int?,
)

internal data class SongToHear(val id: Long, val uri: String, val name: String, val hash: String, val startMs: Long, val endMs: Long?)

/** How many songs there are, and how many of them were heard or turned out to have nothing to hear. */
data class AnalysisCount(val songs: Int, val heard: Int, val silent: Int) { val left get() = songs - heard - silent }

@Dao
internal interface VibeDao {
    @Sql("SELECT * FROM vibes ORDER BY nameKey, id") fun vibes(): Flow<List<VibeRow>>
    @Sql("SELECT * FROM vibes ORDER BY id") suspend fun all(): List<VibeRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(vibe: VibeRow): Long
    @Sql("UPDATE vibes SET name = :name, nameKey = :key, rules = :rules WHERE id = :id") suspend fun change(id: Long, name: String, key: String, rules: String)
    @Sql("DELETE FROM vibes WHERE id = :id") suspend fun delete(id: Long)
    @Sql("DELETE FROM vibes") suspend fun deleteAll()

    @Sql("SELECT vibeId FROM vibe_songs WHERE trackId = :song") fun of(song: Long): Flow<List<Long>>
    @Sql("SELECT * FROM vibe_choices WHERE trackId = :song") fun choices(song: Long): Flow<List<ChoiceRow>>
    @Sql("SELECT * FROM vibe_choices") suspend fun choices(): List<ChoiceRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(choices: List<ChoiceRow>)
    @Sql("DELETE FROM vibe_choices WHERE vibeId = :vibe AND trackId IN (:songs)") suspend fun deleteChoices(vibe: Long, songs: List<Long>)
    @Sql("SELECT id FROM tracks WHERE id IN (:ids)") suspend fun existing(ids: List<Long>): List<Long>

    /** The songs that are played most come first, so that waiting pays off soon. */
    @Sql(
        "SELECT t.id, f.uri, f.name, f.hash, t.startMs, t.endMs FROM tracks t JOIN files f ON f.id = t.fileId LEFT JOIN analysis y ON y.trackId = t.id " +
            "WHERE t.available AND (y.trackId IS NULL OR y.hash != f.hash OR y.version != :version) ORDER BY t.plays DESC, t.added DESC, t.id",
    )
    suspend fun toHear(version: Int): List<SongToHear>

    @Sql(
        "SELECT COUNT(*) AS songs, IFNULL(SUM(y.hash = f.hash AND y.version = :version AND y.energy IS NOT NULL), 0) AS heard, " +
            "IFNULL(SUM(y.hash = f.hash AND y.version = :version AND y.energy IS NULL), 0) AS silent " +
            "FROM tracks t JOIN files f ON f.id = t.fileId LEFT JOIN analysis y ON y.trackId = t.id WHERE t.available",
    )
    fun count(version: Int): Flow<AnalysisCount>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertHeard(rows: List<AnalysisRow>)

    @Transaction suspend fun <T> batch(block: suspend () -> T): T = block()
}

/** Vibes, and which songs belong to them. */
internal class VibeStore(private val db: LibraryDatabase) {
    private val dao = db.vibes()

    val all: Flow<List<Vibe>> = dao.vibes().distinctUntilChanged().map { rows -> rows.map { Vibe(it.id, it.name, Rules.decode(it.rules)) } }
    fun count(): Flow<AnalysisCount> = dao.count(Estimates.VERSION).distinctUntilChanged()

    fun of(song: Long): Flow<SongVibes> = combine(dao.of(song), dao.choices(song)) { fitting, choices ->
        SongVibes(fitting.toSet(), choices.associate { it.vibeId to if (it.belongs) VibeChoice.ALWAYS else VibeChoice.NEVER })
    }.distinctUntilChanged()

    /** Makes a vibe, or changes the one with [id]. Returns its id. */
    suspend fun save(id: Long?, name: String, rules: Rules): Long = dao.batch {
        val clean = Vibe.cleanName(name)
        val now = if (id == null) dao.insert(VibeRow(0, clean, TextKey.of(clean), rules.encode())) else id.also { dao.change(it, clean, TextKey.of(clean), rules.encode()) }
        sort(listOf(VibeRow(now, clean, "", rules.encode())), null)
        now
    }

    suspend fun delete(id: Long) = dao.delete(id)

    /** Adds the vibes everybody begins with, except those whose name is taken. */
    suspend fun addDefaults(names: List<String>) = dao.batch {
        val taken = dao.all().map { it.nameKey }
        names.zip(Vibe.DEFAULTS).filter { (name) -> TextKey.of(name) !in taken }.forEach { (name, rules) -> save(null, name, rules) }
    }

    /** Null leaves it to the rules again. */
    suspend fun choose(vibe: Long, songs: Collection<Long>, choice: VibeChoice?) = dao.batch {
        val row = dao.all().filter { it.id == vibe }.ifEmpty { return@batch }
        for (part in songs.distinct().chunked(500)) {
            if (choice == null) dao.deleteChoices(vibe, part)
            else dao.insert(dao.existing(part).map { ChoiceRow(vibe, it, choice == VibeChoice.ALWAYS) })
            sort(row, part)
        }
    }

    suspend fun save(heard: List<AnalysisRow>) = dao.batch {
        // A scan may have taken songs away in the meantime.
        val there = dao.existing(heard.map { it.trackId }).toSet()
        dao.insertHeard(heard.filter { it.trackId in there })
        sort(dao.all(), there.toList())
    }

    /** Looks again which songs fit. Rows that stay the same are not touched, so lists on screen only look again if they have to. */
    suspend fun sortAll() = dao.batch { sort(dao.all(), null) }

    /** Null means all songs. Has to run inside of [VibeDao.batch]. */
    private suspend fun sort(vibes: List<VibeRow>, songs: List<Long>?) = db.useWriterConnection { connection ->
        for (vibe in vibes) for (query in Query.sort(vibe.id, Rules.decode(vibe.rules), songs)) connection.usePrepared(query.sql) { statement ->
            query.args.forEachIndexed { i, arg -> if (arg is Long) statement.bindLong(i + 1, arg) else statement.bindText(i + 1, arg as String) }
            statement.step()
        }
    }

    // Backup.

    suspend fun export(): List<PortableVibe> = dao.all().map { PortableVibe(it.name, it.rules) }

    /** Replaces all vibes. */
    suspend fun import(vibes: List<PortableVibe>) = dao.batch {
        dao.deleteAll()
        for (vibe in vibes.distinctBy { TextKey.of(it.name) }.take(MAX)) {
            val rules = Rules.decode(vibe.rules)
            if (Vibe.cleanName(vibe.name).isNotEmpty()) save(null, vibe.name, rules.copy(rules = rules.rules.filter { it.field in Vibe.FIELDS }.take(MAX)))
        }
    }

    /** The choices of the user by song: the names of vibes, and whether the song belongs to them. */
    suspend fun exportChoices(): Map<Long, Map<String, String>> {
        val names = dao.all().associate { it.id to it.name }
        return dao.choices().groupBy { it.trackId }.mapValues { (_, rows) -> rows.associate { names.getValue(it.vibeId) to if (it.belongs) YES else NO } }
    }
    suspend fun importChoices(song: Long, choices: Map<String, String>) {
        val ids = dao.all().associate { it.nameKey to it.id }
        for ((name, value) in choices) ids[TextKey.of(name)]?.let { choose(it, listOf(song), if (value == NO) VibeChoice.NEVER else VibeChoice.ALWAYS) }
    }

    private companion object {
        const val YES = "yes"
        const val NO = "no"
        const val MAX = 100
    }
}
