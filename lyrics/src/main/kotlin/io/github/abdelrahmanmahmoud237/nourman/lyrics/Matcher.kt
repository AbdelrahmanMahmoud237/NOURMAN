// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.lyrics

import kotlin.math.abs

/** What is known about a song. [file] is its file name without the ending, [folder] the last part of its folder. */
data class SongFacts(val id: Long, val title: String, val artist: String?, val file: String, val folder: String, val durationMs: Long)

/** [songs] are certain when [sure] is true, several if the same recording is there more than once. Otherwise the best guess comes first. */
data class Match(val songs: List<Long>, val sure: Boolean)

/**
 * Finds the song a lyrics file belongs to, by what the file says inside, its name, its folder and its length. It is
 * only sure when two things agree and no other song comes close. [fold] makes spellings comparable.
 */
class Matcher(songs: List<SongFacts>, private val fold: (String) -> String) {
    private inner class Song(val facts: SongFacts) {
        val file = plain(facts.file)
        val title = plain(facts.title)
        val bare = bare(facts.title)
        val artist = facts.artist?.let(::plain).orEmpty()
        val folder = plain(facts.folder)
    }

    private val all = songs.map(::Song)
    private val byFile = all.groupBy { it.file }
    private val byTitle = all.groupBy { it.bare }
    private val byWord: Map<String, List<Song>> = HashMap<String, MutableList<Song>>().also { map ->
        for (song in all) song.bare.split(' ').toSet().forEach { map.getOrPut(it) { ArrayList() } += song }
    }

    fun match(fileName: String, folder: String, info: LrcInfo): Match {
        val stem = fileName.substringBeforeLast('.')
        val parts = stem.replace('_', ' ').replace(NUMBER, "").split(DASH).filter { it.isNotBlank() }
        val file = plain(stem)
        // Without tags every part of the name can be the title or the artist.
        val titles = (listOfNotNull(info.title) + parts + stem.replace(NUMBER, "")).distinct()
        val plainTitles = titles.map(::plain).filterTo(HashSet()) { it.isNotEmpty() }
        val bareTitles = titles.map(::bare).filterTo(HashSet()) { it.isNotEmpty() }
        val artists = (listOfNotNull(info.artist) + if (parts.size > 1) parts else emptyList()).map(::plain).filterTo(HashSet()) { it.isNotEmpty() }
        val inFolder = plain(folder)

        fun score(song: Song): Int {
            var score = 0
            if (song.file == file) score += 70
            score += when {
                song.title in plainTitles -> 60
                // The file may say "(Remastered)". A song that says "(Live)" when the file does not is less likely.
                song.bare in bareTitles -> if (song.bare == song.title) 50 else 40
                bareTitles.any { similar(it, song.bare) } -> 40
                // Good enough to ask about, never enough to be sure.
                bareTitles.any { within(it, song.bare) } -> 20
                else -> 0
            }
            if (score == 0) return 0
            if (song.artist.isNotEmpty()) {
                if (artists.any { contains(it, song.artist) || contains(song.artist, it) }) score += 35
                else if (info.artist != null) score -= 20
            }
            if (info.lengthMs != null && song.facts.durationMs > 0) {
                val apart = abs(info.lengthMs - song.facts.durationMs)
                if (apart <= 3000) score += 10 else if (apart > 15_000) score -= 25
            }
            if (inFolder.isNotEmpty() && song.folder == inFolder) score += if (song.file == file) 20 else 10
            return score
        }

        val near = LinkedHashSet<Song>()
        byFile[file]?.let(near::addAll)
        bareTitles.forEach { title -> byTitle[title]?.let(near::addAll) }
        if (near.isEmpty()) for (title in bareTitles) {
            // Only the rarest words are looked up, because "the" is in every other title.
            val rare = title.split(' ').mapNotNull { byWord[it] }.sortedBy { it.size }.take(2)
            rare.forEach { songs -> near += songs.asSequence().filter { within(title, it.bare) }.take(50) }
            rare.forEach { near += it.take(300) }
        }
        val ranked = near.map { it to score(it) }.filter { it.second >= WORTH_ASKING }.sortedByDescending { it.second }
        val best = ranked.firstOrNull() ?: return Match(emptyList(), false)
        val twins = ranked.filter { (song, points) ->
            best.second - points < CLEAR && song.title == best.first.title && song.artist == best.first.artist &&
                abs(song.facts.durationMs - best.first.facts.durationMs) <= 3000
        }
        val rival = ranked.firstOrNull { it !in twins }
        // Songs without an artist can share a title without being the same.
        val alone = twins.size == 1 || best.first.artist.isNotEmpty()
        val sure = best.second >= SURE && alone && (rival == null || best.second - rival.second >= CLEAR)
        return if (sure) Match(twins.map { it.first.facts.id }, true) else Match(ranked.take(5).map { it.first.facts.id }, false)
    }

    private fun plain(text: String) = fold(text).replace(SYMBOLS, " ").trim()

    /** Without "(Remastered)", "feat. Somebody" and the like. A title made only of that keeps it. */
    private fun bare(text: String) = plain(fold(text).replace(BRACKETS, " ").replace(GUESTS, "")).ifEmpty { plain(text) }

    /** One title is a part of the other. A single word says too little. */
    private fun within(a: String, b: String) = if (a.length < b.length) ' ' in a && contains(b, a) else ' ' in b && contains(a, b)

    private fun contains(whole: String, part: String) = " $whole ".contains(" $part ")

    private companion object {
        const val SURE = 90
        const val CLEAR = 15
        const val WORTH_ASKING = 20
        val NUMBER = Regex("^\\s*\\d{1,3}(?:-\\d{1,3})?(?:\\s*[.)\\-]\\s*|\\s+)(?=\\S)")
        val DASH = Regex("\\s+[-–—]\\s+")
        val SYMBOLS = Regex("[^\\p{L}\\p{M}\\p{N}]+")
        val BRACKETS = Regex("\\([^)]*\\)|\\[[^]]*]")
        val GUESTS = Regex("\\s(?:feat|ft|featuring)\\b.*")

        /** True if at most one letter in six differs. */
        fun similar(a: String, b: String): Boolean {
            val limit = maxOf(a.length, b.length) / 6
            if (limit == 0 || abs(a.length - b.length) > limit) return a == b
            var row = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val next = IntArray(b.length + 1)
                next[0] = i
                for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                row = next
            }
            return row[b.length] <= limit
        }
    }
}
