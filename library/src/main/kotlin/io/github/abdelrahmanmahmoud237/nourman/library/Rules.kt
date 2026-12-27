// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

/** How a property of a song is compared. [NUMBER]s are whole, except the length in minutes. [DAYS] count back from now. */
enum class FieldKind(val tests: List<Test>) {
    TEXT(listOf(Test.CONTAINS, Test.LACKS, Test.IS, Test.IS_NOT, Test.BEGINS)),
    NUMBER(listOf(Test.AT_LEAST, Test.AT_MOST, Test.EQUALS)),
    DAYS(listOf(Test.WITHIN, Test.NOT_WITHIN)),
    FLAG(listOf(Test.YES, Test.NO)),
}

enum class Test { CONTAINS, LACKS, IS, IS_NOT, BEGINS, AT_LEAST, AT_MOST, EQUALS, WITHIN, NOT_WITHIN, YES, NO }

/**
 * In [sql], `%s` stands for the comparison, where the property is not simply a column. Fields with a [range] are estimates of how
 * a song sounds, which songs that were not heard yet do not have.
 */
enum class Field(val kind: FieldKind, internal val sql: String, val range: IntRange? = null) {
    TITLE(FieldKind.TEXT, "t.titleKey"),
    ARTIST(FieldKind.TEXT, "t.artistKey"),
    ALBUM(FieldKind.TEXT, "a.nameKey"),
    ALBUM_ARTIST(FieldKind.TEXT, "(SELECT g.key FROM artists g WHERE g.id = t.albumArtistId)"),
    GENRE(FieldKind.TEXT, "EXISTS (SELECT 1 FROM track_genres x JOIN genres g ON g.id = x.genreId WHERE x.trackId = t.id AND g.key %s)"),
    FOLDER(FieldKind.TEXT, "f.folder"),
    FORMAT(FieldKind.TEXT, "t.codec"),
    YEAR(FieldKind.NUMBER, "t.year"),
    MINUTES(FieldKind.NUMBER, "t.durationMs"),
    BITRATE(FieldKind.NUMBER, "t.bitrate"),
    PLAYS(FieldKind.NUMBER, "t.plays"),
    LAST_PLAYED(FieldKind.DAYS, "t.lastPlayed"),
    ADDED(FieldKind.DAYS, "t.added"),
    FAVORITE(FieldKind.FLAG, "t.favorite"),
    LOSSLESS(FieldKind.FLAG, "t.lossless"),
    LYRICS(FieldKind.FLAG, "EXISTS (SELECT 1 FROM lyrics_search WHERE rowid = t.id)"),
    VIBE(FieldKind.TEXT, "EXISTS (SELECT 1 FROM vibe_songs x JOIN vibes g ON g.id = x.vibeId WHERE x.trackId = t.id AND g.nameKey %s)"),
    ENERGY(FieldKind.NUMBER, "y.energy", 0..100),
    TEMPO(FieldKind.NUMBER, "y.tempo", 40..220),
    BRIGHTNESS(FieldKind.NUMBER, "y.brightness", 0..100),
    /** dB between quiet and loud passages. */
    DYNAMICS(FieldKind.NUMBER, "y.dynamics", 0..30),
    /** LUFS. */
    LOUDNESS(FieldKind.NUMBER, "y.loudness", -40..0),
}

data class Rule(val field: Field, val test: Test, val value: String = "") {
    private val number get() = value.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in (if (field.range == null) 0.0 else -100.0)..1e6 }

    /** A rule the user has not finished typing does not count yet. */
    val isComplete get() = test in field.kind.tests && when (field.kind) {
        FieldKind.TEXT -> value.isNotBlank()
        FieldKind.NUMBER, FieldKind.DAYS -> number != null
        FieldKind.FLAG -> true
    }

    internal fun sql(args: MutableList<Any>, nowMs: Long): String {
        fun positive(comparison: String) = if ("%s" in field.sql) field.sql.replace("%s", comparison) else "${field.sql} $comparison"
        fun like(before: String, after: String): String {
            // Folders and formats are stored as they are, everything else as keys.
            val text = if (field == Field.FOLDER || field == Field.FORMAT) value.trim() else TextKey.of(value)
            args += before + Query.escaped(text) + after
            return "LIKE ? ESCAPE '\\'"
        }
        return when (test) {
            Test.CONTAINS -> positive(like("%", "%"))
            Test.LACKS -> "NOT IFNULL(${positive(like("%", "%"))}, 0)"
            Test.IS -> positive(like("", ""))
            Test.IS_NOT -> "NOT IFNULL(${positive(like("", ""))}, 0)"
            Test.BEGINS -> positive(like("", "%"))
            Test.AT_LEAST, Test.AT_MOST, Test.EQUALS -> {
                args += (number!! * if (field == Field.MINUTES) 60_000 else 1).toLong()
                positive(when (test) { Test.AT_LEAST -> ">= ?"; Test.AT_MOST -> "<= ?"; else -> "= ?" })
            }
            Test.WITHIN -> { args += nowMs - (number!! * DAY_MS).toLong(); positive(">= ?") }
            Test.NOT_WITHIN -> { args += nowMs - (number!! * DAY_MS).toLong(); "IFNULL(${field.sql}, 0) < ?" }
            Test.YES -> field.sql
            Test.NO -> "NOT ${field.sql}"
        }
    }

    companion object {
        private const val DAY_MS = 86_400_000.0

        /** A rule to begin with. Estimates start in the middle. */
        fun of(field: Field) = Rule(field, field.kind.tests[0], field.range?.let { "${(it.first + it.last) / 2}" }.orEmpty())
    }
}

/** What a smart playlist holds: songs that pass [all] rules or any of them, in an order, and perhaps only the first [limit]. */
data class Rules(
    val all: Boolean = true, val rules: List<Rule> = emptyList(), val sort: SongSort = SongSort.ADDED, val descending: Boolean = true,
    val limit: Int? = null,
) {
    /** The rules that count. */
    internal val list get() = rules.filter { it.isComplete }

    internal fun encode(): String = (
        listOf(listOf(if (all) "ALL" else "ANY", sort.name, if (descending) "DESC" else "ASC", limit?.toString().orEmpty())) +
            rules.map { listOf(it.field.name, it.test.name, it.value.replace(Regex("[\\t\\r\\n]"), " ")) }
        ).joinToString("\n") { it.joinToString("\t") }

    companion object {
        /** Orders that make sense without a playlist. */
        val SORTS = SongSort.entries - SongSort.POSITION
        const val MAX_LIMIT = 10_000

        internal fun decode(text: String?): Rules {
            val lines = text.orEmpty().split('\n').map { it.split('\t') }
            val head = lines[0]
            return Rules(
                head[0] != "ANY",
                lines.drop(1).mapNotNull { (listOf(it, listOf("", "", "")).flatten()).let { (field, test, value) ->
                    val f = Field.entries.find { it.name == field } ?: return@mapNotNull null
                    Rule(f, Test.entries.find { it.name == test } ?: return@mapNotNull null, value)
                } },
                SORTS.find { it.name == head.getOrNull(1) } ?: SongSort.ADDED, head.getOrNull(2) != "ASC",
                head.getOrNull(3)?.toIntOrNull()?.coerceIn(1, MAX_LIMIT),
            )
        }
    }
}
