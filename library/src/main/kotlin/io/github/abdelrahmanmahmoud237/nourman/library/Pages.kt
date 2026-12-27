// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import androidx.room3.Query as Sql

enum class PageKind { SONG, ALBUM, ARTIST, FOLDER, PLAYLIST }

/** Something that can have a look and a picture of its own. [key] is an id, or the path of a folder. */
data class Page(val kind: PageKind, val key: String) {
    constructor(kind: PageKind, id: Long) : this(kind, id.toString())
    internal val id get() = "${kind.name.lowercase()}:$key"

    internal companion object {
        fun of(id: String): Page? = PageKind.entries.find { it.name.lowercase() == id.substringBefore(':') }?.let { Page(it, id.substringAfter(':')) }
    }
}

/** What the user changed about a page. [look] holds only the values that differ, and [image] names a picture in [Pictures]. */
data class PageStyle(val look: Map<String, String> = emptyMap(), val image: String? = null)

/**
 * What the user changed about a page, described so that another phone finds the page again: a song by its place and content,
 * an album or artist by its name, a playlist by its name and the folders it is in.
 */
data class PortablePage(val kind: PageKind, val place: List<String>, val style: PageStyle)

/** [page] is a [Page.id]. While a page from a backup is not in the library, it waits under [WAITING] and its place. */
@Entity("pages")
internal data class PageRow(@PrimaryKey val page: String, val look: String, val image: String?)

private const val WAITING = "waiting/"
/** Lyrics have a look of their own. In a [PortablePage] it travels with the other values. */
private const val LYRICS = "lyrics."
/** So does what the user said about the vibes of a song. */
private const val VIBE = "vibe."

internal data class SongPlace(val id: Long, val location: String, val segment: Int, val hash: String) {
    /** Lets another phone find the song again. */
    fun place() = listOf(location, segment.toString(), hash)
}

/** Finds songs by what [SongPlace.place] said about them: at the same place, or else the only one with the same content. */
internal class SongFinder(songs: List<SongPlace>) {
    private val byPlace = songs.associateBy { it.location to it.segment.toString() }
    private val byContent = songs.groupBy { it.hash to it.segment.toString() }

    fun find(place: List<String>): Long? =
        if (place.size != 3) null else (byPlace[place[0] to place[1]] ?: byContent[place[2] to place[1]]?.singleOrNull())?.id
}

@Dao
internal interface PageDao {
    @Sql("SELECT * FROM pages") fun all(): Flow<List<PageRow>>
    @Sql("SELECT * FROM pages WHERE page = :page") suspend fun page(page: String): PageRow?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(row: PageRow)
    @Sql("DELETE FROM pages WHERE page = :page") suspend fun delete(page: String)
    @Sql("DELETE FROM pages WHERE page LIKE 'playlist:%' AND CAST(substr(page, 10) AS INTEGER) NOT IN (SELECT id FROM playlists)")
    suspend fun deleteLostPlaylists()

    @Sql("SELECT t.id, f.location, t.segment, f.hash FROM tracks t JOIN files f ON f.id = t.fileId") suspend fun songs(): List<SongPlace>
    @Sql("SELECT id, `key` FROM albums") suspend fun albums(): List<KeyedId>
    @Sql("SELECT id, `key` FROM artists") suspend fun artists(): List<KeyedId>
    @Sql("SELECT id, parentId, kind, name, nameKey, rules FROM playlists") suspend fun playlists(): List<PlaylistRow>
    @Sql("SELECT * FROM lyrics_looks") suspend fun lyricsLooks(): List<LookRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(look: LookRow)

    @Sql("SELECT COUNT(*) FROM tracks t WHERE t.available AND t.albumId = :album") suspend fun songsInAlbum(album: Long): Int
    @Sql("SELECT COUNT(*) FROM tracks t JOIN files f ON f.id = t.fileId WHERE t.available AND f.folder = :folder") suspend fun songsInFolder(folder: String): Int

    @Transaction suspend fun <T> batch(block: suspend () -> T): T = block()
}

/** Looks and pictures of single pages. */
internal class PageStore(db: LibraryDatabase, private val vibes: VibeStore = VibeStore(db)) {
    private val dao = db.pages()

    val all: Flow<Map<Page, PageStyle>> = dao.all().distinctUntilChanged().map { rows ->
        rows.mapNotNull { row -> Page.of(row.page)?.let { it to row.style() } }.toMap()
    }

    suspend fun setLook(page: Page, look: Map<String, String>) = change(page) { it.copy(look = encode(look)) }
    suspend fun setImage(page: Page, image: String?) = change(page) { it.copy(image = image) }

    private suspend fun change(page: Page, change: (PageRow) -> PageRow) = dao.batch {
        val row = change(dao.page(page.id) ?: PageRow(page.id, "", null))
        if (row.look.isEmpty() && row.image == null) dao.delete(page.id) else dao.insert(row)
    }

    suspend fun playlistsDeleted() = dao.deleteLostPlaylists()

    /** Songs went from one page to others, because their files or tags changed. If all of them went to the same place, so does the style. */
    suspend fun follow(moves: Map<Page, Set<Page>>) {
        for ((from, to) in moves) {
            val row = dao.page(from.id) ?: continue
            val target = to.singleOrNull() ?: continue
            val left = if (from.kind == PageKind.FOLDER) dao.songsInFolder(from.key) else dao.songsInAlbum(from.key.toLong())
            if (left == 0) dao.batch {
                if (dao.page(target.id) == null) { dao.insert(row.copy(page = target.id)); dao.delete(row.page) }
            }
        }
    }

    suspend fun export(): List<PortablePage> {
        val songs = dao.songs().associateBy { it.id }
        val albums = dao.albums().associate { it.id to it.key }
        val artists = dao.artists().associate { it.id to it.key }
        val playlists = playlistPaths()
        val pages = LinkedHashMap<Pair<PageKind, List<String>>, PageStyle>()
        for (row in dao.all().first()) {
            if (row.page.startsWith(WAITING)) { waiting(row)?.let { pages[it.kind to it.place] = it.style }; continue }
            val page = Page.of(row.page) ?: continue
            val place = when (page.kind) {
                PageKind.SONG -> songs[page.key.toLong()]?.place()
                PageKind.ALBUM -> albums[page.key.toLong()]?.let(::listOf)
                PageKind.ARTIST -> artists[page.key.toLong()]?.let(::listOf)
                PageKind.FOLDER -> listOf(page.key)
                PageKind.PLAYLIST -> playlists[page.key.toLong()]
            }
            if (place != null) pages[page.kind to place] = row.style()
        }
        for (row in dao.lyricsLooks()) {
            val key = PageKind.SONG to (songs[row.trackId]?.place() ?: continue)
            val old = pages[key] ?: PageStyle()
            pages[key] = old.copy(look = old.look + decode(row.changes).mapKeys { LYRICS + it.key })
        }
        for ((song, choices) in vibes.exportChoices()) {
            val key = PageKind.SONG to (songs[song]?.place() ?: continue)
            val old = pages[key] ?: PageStyle()
            pages[key] = old.copy(look = old.look + choices.mapKeys { VIBE + it.key })
        }
        return pages.map { (key, style) -> PortablePage(key.first, key.second, style) }
    }

    /** Pages that are not here yet wait for a scan to find them. */
    suspend fun import(pages: List<PortablePage>) {
        dao.batch { for (page in pages) dao.insert(PageRow(WAITING + Page(page.kind, JSONArray(page.place).toString()).id, encode(page.style.look), page.style.image)) }
        arrive()
    }

    /** Gives styles that wait to pages that are here now. */
    suspend fun arrive() {
        val waiting = dao.all().first().filter { it.page.startsWith(WAITING) }.ifEmpty { return }
        val songs = SongFinder(dao.songs())
        val albums = dao.albums().associate { it.key to it.id }
        val artists = dao.artists().associate { it.key to it.id }
        val playlists = playlistPaths().entries.associate { it.value to it.key }
        dao.batch {
            for (row in waiting) {
                val page = waiting(row)
                val place = page?.place
                val key = when (page?.kind) {
                    null -> { dao.delete(row.page); continue }
                    PageKind.SONG -> songs.find(place!!)?.toString()
                    PageKind.ALBUM -> albums[place!!.first()]?.toString()
                    PageKind.ARTIST -> artists[place!!.first()]?.toString()
                    PageKind.FOLDER -> place!!.first().takeIf { dao.songsInFolder(it) > 0 }
                    PageKind.PLAYLIST -> playlists[place]?.toString()
                } ?: continue
                val (choices, looks) = page.style.look.entries.partition { it.key.startsWith(VIBE) }
                val (lyrics, look) = looks.partition { it.key.startsWith(LYRICS) }
                if (look.isNotEmpty() || page.style.image != null)
                    dao.insert(PageRow(Page(page.kind, key).id, encode(look.associate { it.toPair() }), page.style.image))
                if (lyrics.isNotEmpty() && page.kind == PageKind.SONG)
                    dao.insert(LookRow(key.toLong(), encode(lyrics.associate { it.key.removePrefix(LYRICS) to it.value })))
                if (choices.isNotEmpty() && page.kind == PageKind.SONG)
                    vibes.importChoices(key.toLong(), choices.associate { it.key.removePrefix(VIBE) to it.value })
                dao.delete(row.page)
            }
        }
    }

    private fun waiting(row: PageRow): PortablePage? = Page.of(row.page.removePrefix(WAITING))?.let { page ->
        val place = try { JSONArray(page.key).let { all -> List(all.length(), all::getString) } } catch (e: JSONException) { return null }
        if (place.isEmpty()) null else PortablePage(page.kind, place, row.style())
    }

    /** The names of the folders a playlist is in, and its own. */
    private suspend fun playlistPaths(): Map<Long, List<String>> {
        val all = dao.playlists().associateBy { it.id }
        return all.mapValues { (_, row) -> generateSequence(row) { all[it.parentId] }.map { it.name }.toList().asReversed() }
    }

    private fun PageRow.style() = PageStyle(decode(look), image)

    private companion object {
        fun encode(look: Map<String, String>) = look.entries.joinToString("\n") { "${it.key}=${it.value}" }
        fun decode(text: String) = text.lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
    }
}
