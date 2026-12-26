// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.log2

/** What holds the songs of a [Mix] together. */
enum class MixKind {
    /** As lively as the moon is bright. */
    TONIGHT,
    /** For the night too, but drawn by lot. */
    LOT,
    /** Played most in the last weeks. */
    ON_REPEAT,
    /** Played often once, and not for a long time. */
    REDISCOVER,
    /** What was played a year ago. */
    YEAR_AGO,
    /** From a genre that was heard a lot lately. */
    GENRE,
    /** Favorites that were not heard for some time. */
    FAVORITES,
    /** Never played. */
    UNHEARD,
    /** Sounds like one song. */
    SIMILAR,
}

/** A list that the app puts together. Its songs are in the order in which they play. [name] is the genre or the song it is about. */
data class Mix(val kind: MixKind, val songs: List<Long>, val name: String? = null) {
    val scope: Scope.Mix get() = Scope.Mix(songs)
}

/** The mix of one night. [byMoon] is false as long as too few songs were analyzed for the moon to choose, and [allHeard] says that none is left to analyze. */
data class Tonight(val songs: List<Song>, val byMoon: Boolean, val allHeard: Boolean = false) {
    val mix: Mix get() = Mix(if (byMoon) MixKind.TONIGHT else MixKind.LOT, songs.map { it.id })
}

/** A song as a mix looks at it. [artist] is any number that songs by the same people share. */
internal data class MixRow(
    val id: Long, val artist: Long, val year: Int?, val tempo: Int?, val energy: Int?, val brightness: Int?,
    /** Whether it has a genre, or an artist, in common with the song that is looked for. */
    val sameGenre: Boolean, val sameArtist: Boolean,
)

/**
 * Puts lists together from what is known about the songs and from the listening history, all of it on the phone. The same day always
 * gives the same songs, because chance is made from the number of the day.
 */
internal class Mixes(private val db: LibraryDatabase, private val listening: Listening) {
    /**
     * Songs as lively as [light] says, from 0 (the quietest of this library) to 1 (the liveliest). They begin quietly, rise to the
     * middle and set again. Without [light], or if hardly any song was analyzed, chance decides.
     */
    suspend fun tonight(light: Float?, day: Long): Tonight {
        val night = tonight(light, day, true)
        // Whoever has hardly anything but audio books, whole evenings or sounds wants to hear those.
        return if (night.songs.size >= FEW) night else tonight(light, day, false)
    }

    private suspend fun tonight(light: Float?, day: Long, songlike: Boolean): Tonight {
        // At most a third of the songs, or a quiet night would sound like a lively one.
        val chosen = if (light == null) emptyList() else ids(Query.byLight(light, day, 3 * SIZE, songlike)).let { it.take(it.size / 3) }
        if (chosen.size >= FEW) return Tonight(riseAndSet(songs(chosen)) { it.energy ?: 0 }, true)
        return Tonight(songs(ids(Query.byChance(day, SIZE, songlike))), false)
    }

    /** All mixes for [day] that have enough songs. */
    suspend fun of(day: Long): List<Mix> {
        val lately = Span(day - 27, day + 1)
        val yearAgo = LocalDate.ofEpochDay(day).minusYears(1).toEpochDay()
        suspend fun heard(span: Span) = listening.songs(span, SIZE).filter { it.here && it.times > 0 }.map { it.song.id }
        val genres = listening.groups(GroupKind.GENRE, Span(day - 59, day + 1), 3).filter { it.here && it.group.name != null }
        return listOf(
            Mix(MixKind.ON_REPEAT, listening.songs(lately, SIZE).filter { it.here && it.times > 1 }.map { it.song.id }),
            Mix(MixKind.REDISCOVER, ids(Query.forgotten(day, SIZE))),
            Mix(MixKind.YEAR_AGO, heard(Span(yearAgo - 14, yearAgo + 15))),
            *genres.map { Mix(MixKind.GENRE, ids(Query.ofGenre(it.group.key.toLong(), day, SIZE)), it.group.name) }.toTypedArray(),
            Mix(MixKind.FAVORITES, ids(Query.restedFavorites(day, SIZE))),
            Mix(MixKind.UNHEARD, ids(Query.unheard(day, SIZE))),
        ).filter { it.songs.size >= FEW }
    }

    /** [song] first, and then what is closest to it. Null if nothing is known that could be compared. */
    suspend fun similar(song: Song, chance: Long): Mix? {
        val rows = db.browse().mixRows(Query.around(song.id).toRoom())
        val to = rows.find { it.id == song.id } ?: return null
        if (to.energy == null && rows.none { it.id != song.id && (it.sameGenre || it.sameArtist) }) return null
        return Mix(MixKind.SIMILAR, listOf(song.id) + closest(to, rows - to, SIMILAR, chance), song.title)
    }

    /**
     * What can come after the last of [heard]: songs like it that are not in [heard], or any if nothing is known about it. In a small library
     * they run out. Then those come again that were heard the longest ago.
     */
    suspend fun following(heard: List<Long>, chance: Long): List<Song> {
        val last = heard.lastOrNull() ?: return emptyList()
        val rows = db.browse().mixRows(Query.around(last).toRoom())
        val to = rows.find { it.id == last } ?: return emptyList()
        val place = heard.withIndex().associate { it.value to it.index }
        val (known, new) = rows.partition { it.id in place }
        val found = closest(to, new, MORE, chance)
        return songs(found + known.filter { it !== to }.sortedBy { place[it.id] }.take(MORE - found.size).map { it.id })
    }

    private suspend fun ids(query: Query) = db.browse().ids(query.toRoom())
    private suspend fun songs(ids: List<Long>): List<Song> {
        if (ids.isEmpty()) return emptyList()
        val found = db.browse().songList(Query.songs(ids).toRoom()).associateBy { it.id }
        return ids.mapNotNull(found::get)
    }

    companion object {
        /** About two hours of music. */
        const val SIZE = 30
        private const val SIMILAR = 40
        private const val MORE = 10
        /** With fewer songs it is not worth a list. */
        const val FEW = 5
        /** How many songs of one artist may be in a mix, as long as there are others. */
        internal const val BY_ONE = 3

        /** Puts the smallest at both ends and the largest in the middle. */
        fun <T> riseAndSet(things: List<T>, by: (T) -> Int): List<T> {
            val sorted = things.sortedBy(by)
            return sorted.filterIndexed { i, _ -> i % 2 == 0 } + sorted.filterIndexed { i, _ -> i % 2 == 1 }.asReversed()
        }

        /** The [count] songs that are closest to [to], the closest first. Two by the same people only follow each other if nothing else is left. */
        internal fun closest(to: MixRow, rows: List<MixRow>, count: Int, chance: Long): List<Long> {
            val by = HashMap<Long, Int>()
            val (first, later) = rows.map { it to distance(to, it) + 0.9f * chance(it.id, chance) }.sortedWith(compareBy({ it.second }, { it.first.id })).partition { (row, _) ->
                val n = by.merge(row.artist, 1, Int::plus)!!
                n <= BY_ONE
            }
            val left = (first + later).take(count).mapTo(mutableListOf()) { it.first }
            var before = to.artist
            return List(left.size) { left.removeAt(left.indexOfFirst { it.artist != before }.coerceAtLeast(0)).also { before = it.artist }.id }
        }

        /** How different two songs are. 1 is a change people notice: a tenth of the tempo, a fifth of the energy, or a quarter of the brightness. */
        internal fun distance(a: MixRow, b: MixRow): Float {
            val sound = if (a.energy == null || b.energy == null) 3f else {
                val tempo = if (a.tempo == null && b.tempo == null) 0f else if (a.tempo == null || b.tempo == null) 1.5f else {
                    // Twice the tempo still fits, and the estimate is sometimes off by just that.
                    val apart = abs(log2(a.tempo.toFloat() / b.tempo))
                    minOf(apart, abs(apart - 1) + 0.05f) / 0.1375f
                }
                tempo + abs(a.energy - b.energy) / 20f + abs((a.brightness ?: 50) - (b.brightness ?: 50)) / 25f
            }
            val years = if (a.year == null || b.year == null) 0.8f else (abs(a.year - b.year) / 12f).coerceAtMost(1.6f)
            return sound + years - (if (b.sameGenre) 2f else 0f) - (if (b.sameArtist) 1f else 0f)
        }

        /** A number from 0 to 1 that looks like chance, but is the same for the same song and [seed]. */
        internal fun chance(id: Long, seed: Long) = Math.floorMod(id * 48_271 + seed * 16_807, 65_521L) / 65_521f
    }
}
