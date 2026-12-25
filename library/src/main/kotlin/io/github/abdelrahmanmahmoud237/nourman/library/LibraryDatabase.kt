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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

@Database(
    entities = [
        FileRow::class, TrackRow::class, ArtistRow::class, AlbumRow::class, GenreRow::class, TrackArtist::class, TrackGenre::class,
    ],
    version = 2,
)
internal abstract class LibraryDatabase : RoomDatabase() {
    abstract fun browse(): BrowseDao
    abstract fun scan(): ScanDao

    companion object {
        fun open(context: Context) = build(Room.databaseBuilder<LibraryDatabase>(context, "library.db"))
        fun inMemory(context: Context) = build(Room.inMemoryDatabaseBuilder<LibraryDatabase>(context))

        private fun build(builder: Builder<LibraryDatabase>) =
            builder.setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).addMigrations(ArtAndFavorites).build()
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

/** Where to look for a song's picture. */
internal data class ArtSource(val uri: String, val name: String, val art: Boolean, val cover: String?)

internal fun Query.toRoom() = RoomRawQuery(sql) { statement ->
    args.forEachIndexed { i, arg ->
        if (arg is Long) statement.bindLong(i + 1, arg) else statement.bindText(i + 1, arg as String)
    }
}

@Dao
@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)
internal interface BrowseDao {
    @RawQuery(observedEntities = [TrackRow::class, FileRow::class, AlbumRow::class])
    fun songs(query: RoomRawQuery): PagingSource<Int, Song>

    @RawQuery(observedEntities = [TrackRow::class, FileRow::class, AlbumRow::class, ArtistRow::class, GenreRow::class])
    fun groups(query: RoomRawQuery): PagingSource<Int, Group>

    @RawQuery suspend fun ids(query: RoomRawQuery): List<Long>

    @RawQuery suspend fun songList(query: RoomRawQuery): List<Song>

    @Sql("SELECT name, folder, problem FROM files WHERE problem IS NOT NULL AND NOT missing ORDER BY folder, name")
    fun broken(): Flow<List<BrokenFile>>

    @Sql("SELECT COUNT(*) FROM tracks WHERE available")
    fun songCount(): Flow<Int>

    @Sql("UPDATE tracks SET plays = plays + 1, lastPlayed = :now WHERE id = :id")
    suspend fun countPlay(id: Long, now: Long)

    @Sql("SELECT albumId, favorite, codec, lossless, bits, sampleRate, bitrate FROM tracks WHERE id = :id")
    fun details(id: Long): Flow<SongDetails?>

    @Sql("UPDATE tracks SET favorite = :favorite WHERE id IN (:ids)")
    suspend fun setFavorite(ids: List<Long>, favorite: Boolean)

    @Sql("SELECT f.uri, f.name, f.art, f.cover FROM files f JOIN tracks t ON t.fileId = f.id WHERE t.id = :song")
    suspend fun artSource(song: Long): ArtSource?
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
