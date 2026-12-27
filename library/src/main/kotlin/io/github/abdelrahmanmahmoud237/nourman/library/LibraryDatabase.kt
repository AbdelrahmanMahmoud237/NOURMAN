// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.Context
import androidx.paging.PagingSource
import androidx.room3.Dao
import androidx.room3.DaoReturnTypeConverters
import androidx.room3.Database
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query as Sql
import androidx.room3.RawQuery
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.RoomRawQuery
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.migration.Migration
import androidx.room3.paging.PagingSourceDaoReturnTypeConverter
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

@Database(
    entities = [
        FileRow::class, TrackRow::class, ArtistRow::class, AlbumRow::class, GenreRow::class, TrackArtist::class, TrackGenre::class,
        LyricsRow::class, LookRow::class, ImportRow::class, SongText::class, LyricsText::class,
        PlaylistRow::class, PlaylistEntry::class, LeftAt::class, PageRow::class,
        AnalysisRow::class, VibeRow::class, VibeSong::class, ChoiceRow::class,
        ListenRow::class, WaitingListen::class, RecentRow::class,
    ],
    version = 7,
)
internal abstract class LibraryDatabase : RoomDatabase() {
    abstract fun browse(): BrowseDao
    abstract fun twins(): TwinsDao
    abstract fun scan(): ScanDao
    abstract fun lyrics(): LyricsDao
    abstract fun playlists(): PlaylistDao
    abstract fun pages(): PageDao
    abstract fun vibes(): VibeDao
    abstract fun listening(): ListeningDao

    companion object {
        fun open(context: Context) = build(Room.databaseBuilder<LibraryDatabase>(context, "library.db"))
        fun inMemory(context: Context) = build(Room.inMemoryDatabaseBuilder<LibraryDatabase>(context))

        private fun build(builder: Builder<LibraryDatabase>) =
            builder.setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).addMigrations(ArtAndFavorites, LyricsAndSearch, Playlists, Pages, Vibes, History).build()
    }
}

/** Adds pictures and favorites. Clearing the dates makes the next scan look into every file for its picture. */
internal object ArtAndFavorites : Migration(1, 2) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE files ADD COLUMN art INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE files ADD COLUMN cover TEXT")
        connection.execSQL("ALTER TABLE files ADD COLUMN coverModified INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE tracks ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("UPDATE files SET modified = -1")
    }
}

/** Adds lyrics and the search index. The next scan looks into every file again and fills both. */
internal object LyricsAndSearch : Migration(2, 3) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE files ADD COLUMN lyrics TEXT")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `lyrics` (`trackId` INTEGER NOT NULL, `source` INTEGER NOT NULL, `text` TEXT NOT " +
                "NULL, `sync` INTEGER NOT NULL, PRIMARY KEY(`trackId`, `source`), FOREIGN KEY(`trackId`) REFERENCES " +
                "`tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `lyrics_looks` (`trackId` INTEGER NOT NULL, `changes` TEXT NOT NULL, PRIMARY " +
                "KEY(`trackId`), FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `lyrics_imports` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT " +
                "NULL, `folder` TEXT NOT NULL, `text` TEXT NOT NULL, `songs` TEXT NOT NULL)",
        )
        connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_lyrics_imports_folder_name` ON `lyrics_imports` (`folder`, `name`)")
        connection.execSQL(
            "CREATE VIRTUAL TABLE IF NOT EXISTS `song_search` USING FTS5(`title`, `artist`, `album`, tokenize=`unicode61 " +
                "remove_diacritics 0 categories 'L* N* Co M*'`, prefix=`1 2 3`)",
        )
        connection.execSQL(
            "CREATE VIRTUAL TABLE IF NOT EXISTS `lyrics_search` USING FTS5(`text`, tokenize=`unicode61 remove_diacritics 0 " +
                "categories 'L* N* Co M*'`, prefix=`1 2 3`)",
        )
        connection.execSQL("UPDATE files SET modified = -1")
    }
}

/** Adds playlists and the places where long recordings were left. */
internal object Playlists : Migration(3, 4) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `parentId` INTEGER, `kind` INTEGER " +
                "NOT NULL, `name` TEXT NOT NULL, `nameKey` TEXT NOT NULL, `rules` TEXT, FOREIGN KEY(`parentId`) REFERENCES `playlists`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_playlists_parentId` ON `playlists` (`parentId`)")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `playlist_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlistId` INTEGER NOT NULL, " +
                "`trackId` INTEGER NOT NULL, `position` INTEGER NOT NULL, FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO " +
                "ACTION ON DELETE CASCADE , FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_entries_playlistId_position` ON `playlist_entries` (`playlistId`, `position`)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_entries_trackId` ON `playlist_entries` (`trackId`)")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `left_at` (`trackId` INTEGER NOT NULL, `positionMs` INTEGER NOT NULL, PRIMARY KEY(`trackId`), " +
                "FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}

/** Adds looks and pictures of single pages. */
internal object Pages : Migration(4, 5) {
    override suspend fun migrate(connection: SQLiteConnection) =
        connection.execSQL("CREATE TABLE IF NOT EXISTS `pages` (`page` TEXT NOT NULL, `look` TEXT NOT NULL, `image` TEXT, PRIMARY KEY(`page`))")
}

/** Adds what was heard in songs, and vibes. */
internal object Vibes : Migration(5, 6) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `analysis` (`trackId` INTEGER NOT NULL, `hash` TEXT NOT NULL, `version` INTEGER NOT NULL, `tempo` INTEGER, " +
                "`energy` INTEGER, `loudness` INTEGER, `brightness` INTEGER, `dynamics` INTEGER, PRIMARY KEY(`trackId`), " +
                "FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `vibes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `nameKey` TEXT NOT NULL, `rules` TEXT NOT NULL)",
        )
        for ((table, more) in listOf("vibe_songs" to "", "vibe_choices" to "`belongs` INTEGER NOT NULL, ")) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `$table` (`vibeId` INTEGER NOT NULL, `trackId` INTEGER NOT NULL, ${more}PRIMARY KEY(`vibeId`, `trackId`), " +
                    "FOREIGN KEY(`vibeId`) REFERENCES `vibes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                    "FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_${table}_trackId` ON `$table` (`trackId`)")
        }
    }
}

/** Adds what was heard and when. Plays from before stay the numbers they are. */
internal object History : Migration(6, 7) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `listens` (`startedAt` INTEGER NOT NULL, `trackId` INTEGER NOT NULL, `zone` INTEGER NOT NULL, `heardMs` INTEGER NOT NULL, " +
                "`counted` INTEGER NOT NULL, PRIMARY KEY(`startedAt`, `trackId`), FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_listens_trackId` ON `listens` (`trackId`)")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `listens_waiting` (`place` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `zone` INTEGER NOT NULL, `heardMs` INTEGER NOT NULL, " +
                "`counted` INTEGER NOT NULL, PRIMARY KEY(`place`, `startedAt`))",
        )
        connection.execSQL("CREATE TABLE IF NOT EXISTS `recents` (`scope` TEXT NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`scope`))")
    }
}

/** Where to look for a song's picture. */
internal data class ArtSource(val uri: String, val location: String, val name: String, val art: Boolean, val cover: String?)

internal fun Query.toRoom() = RoomRawQuery(sql) { statement ->
    args.forEachIndexed { i, arg ->
        if (arg is Long) statement.bindLong(i + 1, arg) else statement.bindText(i + 1, arg as String)
    }
}

@Dao
@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)
internal interface BrowseDao {
    @RawQuery(observedEntities = [TrackRow::class, FileRow::class, AlbumRow::class, PlaylistEntry::class, PageRow::class, AnalysisRow::class, VibeSong::class])
    fun songs(query: RoomRawQuery): PagingSource<Int, Song>

    @RawQuery(observedEntities = [TrackRow::class, FileRow::class, AlbumRow::class, ArtistRow::class, GenreRow::class, PageRow::class, VibeRow::class, VibeSong::class])
    fun groups(query: RoomRawQuery): PagingSource<Int, Group>

    @RawQuery(observedEntities = [TrackRow::class, FileRow::class, PlaylistEntry::class, PageRow::class, VibeSong::class])
    fun covers(query: RoomRawQuery): Flow<List<String>>
    @RawQuery(observedEntities = [TrackRow::class, PlaylistEntry::class, VibeSong::class])
    fun number(query: RoomRawQuery): Flow<Int>
    @RawQuery(observedEntities = [TrackRow::class, FileRow::class, AlbumRow::class, PageRow::class])
    fun groupsNow(query: RoomRawQuery): Flow<List<Group>>

    @RawQuery suspend fun ids(query: RoomRawQuery): List<Long>
    @RawQuery suspend fun mixRows(query: RoomRawQuery): List<MixRow>
    /** The albums whose songs came last. */
    @Sql("SELECT albumId FROM tracks WHERE available AND albumId IS NOT NULL GROUP BY albumId ORDER BY MAX(added) DESC, albumId DESC LIMIT :limit")
    fun newAlbums(limit: Int): Flow<List<Long>>

    @RawQuery suspend fun songList(query: RoomRawQuery): List<Song>
    @RawQuery suspend fun groupList(query: RoomRawQuery): List<Group>

    @Sql("SELECT name, folder, problem FROM files WHERE problem IS NOT NULL AND NOT missing ORDER BY folder, name")
    fun broken(): Flow<List<BrokenFile>>

    @Sql("SELECT COUNT(*) FROM tracks WHERE available")
    fun songCount(): Flow<Int>

    @Sql("SELECT MAX(year) AS year, CASE WHEN COUNT(DISTINCT albumArtistId) = 1 THEN MIN(albumArtistId) END AS artist FROM tracks WHERE available AND albumId = :album")
    fun albumFacts(album: Long): Flow<AlbumFacts>
    /** The artists of a song in the order of their names in it. */
    @Sql("SELECT x.artistId FROM track_artists x JOIN artists a ON a.id = x.artistId JOIN tracks t ON t.id = x.trackId WHERE x.trackId = :song ORDER BY INSTR(t.artist, a.name)")
    suspend fun artistsOf(song: Long): List<Long>

    @Sql("UPDATE tracks SET plays = plays + 1, lastPlayed = :now WHERE id = :id")
    suspend fun countPlay(id: Long, now: Long)

    @Sql("SELECT t.albumId, f.folder, t.favorite, t.codec, t.lossless, t.bits, t.sampleRate, t.bitrate, y.tempo, y.energy, y.loudness, y.brightness, y.dynamics " +
        "FROM tracks t JOIN files f ON f.id = t.fileId LEFT JOIN analysis y ON y.trackId = t.id WHERE t.id = :id")
    fun details(id: Long): Flow<SongDetails?>

    @Sql("UPDATE tracks SET favorite = :favorite WHERE id IN (:ids)")
    suspend fun setFavorite(ids: List<Long>, favorite: Boolean)

    @Sql("INSERT OR REPLACE INTO left_at SELECT id, :positionMs FROM tracks WHERE id = :song") suspend fun setLeftAt(song: Long, positionMs: Long)
    @Sql("DELETE FROM left_at WHERE trackId = :song") suspend fun forgetLeftAt(song: Long)

    @Sql("SELECT f.uri, f.location, f.name, f.art, f.cover FROM files f JOIN tracks t ON t.fileId = f.id WHERE t.id = :song")
    suspend fun artSource(song: Long): ArtSource?
}

/** For recognizing the songs of another phone. */
@Dao
internal interface TwinsDao {
    @Sql(
        "SELECT t.id, f.hash, f.size, t.startMs, t.title, t.artist, a.name AS album, t.durationMs, f.name, f.uri, f.cue IS NOT NULL AS shared " +
            "FROM tracks t JOIN files f ON f.id = t.fileId LEFT JOIN albums a ON a.id = t.albumId WHERE t.available AND t.id IN (:songs)",
    )
    suspend fun files(songs: List<Long>): List<FiledSong>
    @Sql("SELECT t.id, f.hash, f.size, t.startMs FROM files f JOIN tracks t ON t.fileId = f.id WHERE t.available AND f.hash IN (:hashes)")
    suspend fun byHash(hashes: List<String>): List<FileMark>
    @Sql("SELECT t.id, t.titleKey, t.artistKey, a.name AS album, t.durationMs FROM tracks t LEFT JOIN albums a ON a.id = t.albumId WHERE t.available AND t.titleKey IN (:titles)")
    suspend fun byTitle(titles: List<String>): List<NameMark>
}

internal data class KeyedId(val id: Long, val key: String)

@Dao
internal interface ScanDao {
    @Sql("SELECT * FROM files") suspend fun files(): List<FileRow>
    @Sql("SELECT * FROM files WHERE missing AND hash = :hash AND size = :size") suspend fun lost(hash: String, size: Long): List<FileRow>
    @Insert suspend fun insert(file: FileRow): Long
    @Update suspend fun update(file: FileRow)
    @Update suspend fun update(files: List<FileRow>)

    @Sql("UPDATE tracks SET available = NOT (SELECT f.missing OR f.problem IS NOT NULL FROM files f WHERE f.id = fileId) WHERE fileId IN (:files)")
    suspend fun updateAvailable(files: List<Long>)

    @Sql("SELECT * FROM tracks WHERE fileId = :file") suspend fun tracks(file: Long): List<TrackRow>
    @Insert suspend fun insert(track: TrackRow): Long
    @Update suspend fun update(track: TrackRow)
    @Sql("DELETE FROM tracks WHERE id IN (:ids)") suspend fun deleteTracks(ids: List<Long>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(text: SongText)
    @Sql("DELETE FROM song_search WHERE rowid IN (:ids)") suspend fun deleteTexts(ids: List<Long>)

    @Sql("SELECT id, `key` FROM artists") suspend fun artistKeys(): List<KeyedId>
    @Sql("SELECT id, `key` FROM albums") suspend fun albumKeys(): List<KeyedId>
    @Sql("SELECT id, `key` FROM genres") suspend fun genreKeys(): List<KeyedId>
    @Insert suspend fun insert(artist: ArtistRow): Long
    @Insert suspend fun insert(album: AlbumRow): Long
    @Insert suspend fun insert(genre: GenreRow): Long

    @Sql("DELETE FROM track_artists WHERE trackId = :track") suspend fun clearArtists(track: Long)
    @Sql("DELETE FROM track_genres WHERE trackId = :track") suspend fun clearGenres(track: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertArtists(links: List<TrackArtist>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertGenres(links: List<TrackGenre>)

    /** Runs [block] as one transaction, which is far faster than one per row. */
    @Transaction suspend fun <T> batch(block: suspend () -> T): T = block()
}

internal data class FoundLyrics(val trackId: Long, val text: String)

@Dao
internal interface LyricsDao {
    /** The user's version first, then the one with more times. */
    @Sql("SELECT * FROM lyrics WHERE trackId = :song ORDER BY source = 0 DESC, sync DESC, source") fun lyrics(song: Long): Flow<List<LyricsRow>>
    @Sql("SELECT text FROM lyrics WHERE trackId = :song ORDER BY source = 0 DESC, sync DESC, source LIMIT 1") suspend fun shown(song: Long): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(lyrics: LyricsRow)
    @Sql("DELETE FROM lyrics WHERE trackId = :song AND source = :source") suspend fun delete(song: Long, source: Int)

    /** Saves the lyrics of one source, or removes them if [text] is null. Call [index] afterwards. */
    @Transaction suspend fun put(song: Long, source: LyricsSource, text: String?) {
        if (text == null) delete(song, source.ordinal) else insert(LyricsRow(song, source.ordinal, text, Lrc.parse(text).sync.ordinal))
    }

    /** Makes the lyrics that are shown for a song searchable. */
    @Transaction suspend fun index(song: Long) {
        val words = shown(song)?.let { SearchText.index(Lrc.parse(it).text) }.orEmpty()
        if (words.isEmpty()) deleteTexts(listOf(song)) else insert(LyricsText(song, words))
    }
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(text: LyricsText)
    @Sql("DELETE FROM lyrics_search WHERE rowid IN (:songs)") suspend fun deleteTexts(songs: List<Long>)

    // The search table is asked first and on its own, so that it can stop at the limit.
    @Sql(
        "SELECT s.id AS trackId, (SELECT l.text FROM lyrics l WHERE l.trackId = s.id ORDER BY l.source = 0 DESC, l.sync DESC, l.source LIMIT 1) AS text " +
            "FROM (SELECT rowid AS id FROM lyrics_search WHERE lyrics_search MATCH :match LIMIT :limit) s JOIN tracks t ON t.id = s.id WHERE t.available",
    )
    suspend fun search(match: String, limit: Int): List<FoundLyrics>

    @Sql("SELECT t.id, t.title, t.artist, f.name, f.folder, t.durationMs FROM tracks t JOIN files f ON f.id = t.fileId") suspend fun facts(): List<FactsRow>
    @Sql("SELECT text FROM lyrics WHERE trackId = :song AND source = 0") suspend fun own(song: Long): String?
    @Sql("SELECT trackId FROM lyrics WHERE source = 0") suspend fun songsWithOwnLyrics(): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(waiting: ImportRow)
    @Sql("SELECT * FROM lyrics_imports ORDER BY songs = '', folder, name") fun imports(): Flow<List<ImportRow>>
    @Sql("SELECT * FROM lyrics_imports WHERE id = :id") suspend fun waiting(id: Long): ImportRow?
    @Sql("DELETE FROM lyrics_imports WHERE id = :id") suspend fun deleteImport(id: Long)
    @Sql("DELETE FROM lyrics_imports WHERE folder = :folder AND name = :name") suspend fun forgetImport(folder: String, name: String)
    @Sql("DELETE FROM lyrics_imports") suspend fun deleteImports()
    @Sql("SELECT COUNT(*) FROM lyrics_imports") fun importCount(): Flow<Int>

    @Sql("SELECT changes FROM lyrics_looks WHERE trackId = :song") fun look(song: Long): Flow<String?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(look: LookRow)
    @Sql("DELETE FROM lyrics_looks WHERE trackId = :song") suspend fun deleteLook(song: Long)
}
