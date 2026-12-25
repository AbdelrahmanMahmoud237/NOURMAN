// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Fts5
import androidx.room3.FtsOptions
import androidx.room3.Index
import androidx.room3.PrimaryKey

/** Why a file is listed but cannot be played. */
enum class Problem { DRM, UNREADABLE }

/**
 * A file on the device. A row outlives its file: when the file goes away the row is marked missing,
 * and when the same content turns up elsewhere the row moves there with everything attached to it.
 */
@Entity("files", indices = [Index("location", unique = true), Index("hash")])
internal data class FileRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Identifies the place, whichever way it was found: `primary:Music/a.mp3`. */
    val location: String,
    val uri: String,
    val name: String,
    val folder: String,
    val size: Long,
    /** Seconds. Zero if unknown. */
    val modified: Long,
    val hash: String,
    /** Identifies the CUE sheet that split this file, if any. */
    val cue: String?,
    val problem: Problem?,
    val missing: Boolean = false,
    /** Whether the file has a picture: [NO_ART], [PERHAPS_ART] or [HAS_ART]. */
    @ColumnInfo(defaultValue = "0") val art: Int = NO_ART,
    /** A picture next to the file, such as `cover.jpg`, and when it was changed. */
    val cover: String? = null,
    @ColumnInfo(defaultValue = "0") val coverModified: Long = 0,
    /** Identifies the lyrics file that was read for this one, such as `song.lrc` next to `song.mp3`. */
    val lyrics: String? = null,
)

internal const val NO_ART = 0
/** Only Android can tell, when it is asked for the picture. */
internal const val PERHAPS_ART = 1
internal const val HAS_ART = 2

/** A song. Its id is permanent: playlists, lyrics, art and statistics refer to it. */
@Entity(
    "tracks",
    indices = [
        Index("fileId", "segment", unique = true), Index("albumId"), Index("albumArtistId"), Index("titleKey"), Index("added"),
    ],
    foreignKeys = [ForeignKey(FileRow::class, ["id"], ["fileId"], onDelete = ForeignKey.CASCADE)],
)
internal data class TrackRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileId: Long,
    /** 0 for a whole file, otherwise the track number in its CUE sheet. */
    val segment: Int,
    val startMs: Long,
    val endMs: Long?,
    val title: String,
    val titleKey: String,
    /** All artists as shown, for example `A, B`. Null if unknown. */
    val artist: String?,
    val artistKey: String,
    val albumId: Long?,
    val albumArtistId: Long?,
    val track: Int?,
    val disc: Int?,
    val year: Int?,
    val durationMs: Long,
    val codec: String,
    val lossless: Boolean,
    val sampleRate: Int,
    val channels: Int,
    val bits: Int,
    val bitrate: Int,
    /** False while the file is missing. Copied here because every list needs it. */
    val available: Boolean,
    /** Milliseconds since 1970. */
    val added: Long,
    @ColumnInfo(defaultValue = "0") val plays: Int = 0,
    val lastPlayed: Long? = null,
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
)

@Entity("artists", indices = [Index("key", unique = true)])
internal data class ArtistRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val key: String)

/** [key] also holds the album artist or folder, so that two different "Greatest Hits" stay apart. */
@Entity("albums", indices = [Index("key", unique = true)])
internal data class AlbumRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val nameKey: String, val key: String)

@Entity("genres", indices = [Index("key", unique = true)])
internal data class GenreRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val key: String)

@Entity(
    "track_artists", primaryKeys = ["trackId", "artistId"], indices = [Index("artistId")],
    foreignKeys = [ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
)
internal data class TrackArtist(val trackId: Long, val artistId: Long)

@Entity(
    "track_genres", primaryKeys = ["trackId", "genreId"], indices = [Index("genreId")],
    foreignKeys = [ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
)
internal data class TrackGenre(val trackId: Long, val genreId: Long)

/** Lyrics of a song. Each source has a row of its own, so that the user's lyrics never overwrite those of the file. */
@Entity(
    "lyrics", primaryKeys = ["trackId", "source"],
    foreignKeys = [ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
)
internal data class LyricsRow(
    val trackId: Long,
    /** The order of [LyricsSource]. */
    val source: Int,
    /** An LRC file, or plain text. Empty if the user wants no lyrics here. */
    val text: String,
    /** The order of `Sync`. */
    val sync: Int,
)

/** What a song changes about the look of its lyrics. */
@Entity("lyrics_looks", foreignKeys = [ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)])
internal data class LookRow(@PrimaryKey val trackId: Long, val changes: String)

/**
 * A playlist, a folder that holds playlists, folders and songs, or a smart playlist. These folders exist only in the app.
 * Everything in a folder goes away with it, except the songs themselves.
 */
@Entity(
    "playlists", indices = [Index("parentId")],
    foreignKeys = [ForeignKey(PlaylistRow::class, ["id"], ["parentId"], onDelete = ForeignKey.CASCADE)],
)
internal data class PlaylistRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The folder it is in. Null at the top. */
    val parentId: Long?,
    /** The order of [PlaylistKind]. */
    val kind: Int,
    val name: String,
    val nameKey: String,
    /** What a smart playlist looks for, as [Rules] write it. */
    val rules: String? = null,
)

/** A song in a playlist or folder. It can be there more than once. Entries of missing files stay and come back with them. */
@Entity(
    "playlist_entries", indices = [Index("playlistId", "position"), Index("trackId")],
    foreignKeys = [
        ForeignKey(PlaylistRow::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
)
internal data class PlaylistEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val trackId: Long,
    /** Entries are far apart, so that moving one rarely touches the others. */
    val position: Long,
)

/** Where a long recording was left. Apart from the songs, because it changes while they play and lists must not reload then. */
@Entity("left_at", foreignKeys = [ForeignKey(TrackRow::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)])
internal data class LeftAt(@PrimaryKey val trackId: Long, val positionMs: Long)

/** An imported file that waits for the user to say which song it belongs to. */
@Entity("lyrics_imports", indices = [Index("folder", "name", unique = true)])
internal data class ImportRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val folder: String,
    val text: String,
    /** Ids of songs that may fit, the best first, with commas between them. */
    val songs: String,
)

/** The search index. Its rows have the id of their song and hold what [SearchText.index] makes of the texts. */
@Entity("song_search")
@Fts5(tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics", "0", "categories", "'L* N* Co M*'"], prefix = [1, 2, 3])
internal data class SongText(@PrimaryKey @ColumnInfo("rowid") val id: Long, val title: String, val artist: String, val album: String)

/** Apart from [SongText], because lyrics rarely change when tags do. */
@Entity("lyrics_search")
@Fts5(tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics", "0", "categories", "'L* N* Co M*'"], prefix = [1, 2, 3])
internal data class LyricsText(@PrimaryKey @ColumnInfo("rowid") val id: Long, val text: String)
