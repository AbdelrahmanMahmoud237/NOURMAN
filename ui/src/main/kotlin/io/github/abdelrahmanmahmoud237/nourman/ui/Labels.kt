// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.library.Field
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.GroupSort
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort
import io.github.abdelrahmanmahmoud237.nourman.library.Test

internal val Tab.label get() = when (this) {
    Tab.SONGS -> R.string.tab_songs
    Tab.ALBUMS -> R.string.tab_albums
    Tab.ARTISTS -> R.string.tab_artists
    Tab.ALBUM_ARTISTS -> R.string.tab_album_artists
    Tab.GENRES -> R.string.tab_genres
    Tab.FOLDERS -> R.string.tab_folders
    Tab.YEARS -> R.string.tab_years
    Tab.RECENT -> R.string.tab_recent
    Tab.MOST_PLAYED -> R.string.tab_most_played
    Tab.FAVORITES -> R.string.tab_favorites
    Tab.PLAYLISTS -> R.string.tab_playlists
}

internal val GroupKind.unknown get() = when (this) {
    GroupKind.ALBUM -> R.string.unknown_album
    GroupKind.ARTIST, GroupKind.ALBUM_ARTIST -> R.string.unknown_artist
    GroupKind.GENRE -> R.string.unknown_genre
    GroupKind.YEAR -> R.string.unknown_year
    GroupKind.FOLDER -> R.string.unknown_file
}

internal val SongSort.label get() = when (this) {
    SongSort.TITLE -> R.string.sort_title
    SongSort.ARTIST -> R.string.sort_artist
    SongSort.ALBUM -> R.string.sort_album
    SongSort.TRACK_NUMBER -> R.string.sort_track_number
    SongSort.YEAR -> R.string.sort_year
    SongSort.POSITION -> R.string.sort_position
    SongSort.DURATION -> R.string.sort_duration
    SongSort.FORMAT -> R.string.sort_format
    SongSort.FILE_NAME -> R.string.sort_file_name
    SongSort.ADDED -> R.string.sort_added
    SongSort.PLAYS -> R.string.sort_plays
}

internal val Field.label get() = when (this) {
    Field.TITLE -> R.string.sort_title
    Field.ARTIST -> R.string.sort_artist
    Field.ALBUM -> R.string.sort_album
    Field.ALBUM_ARTIST -> R.string.field_album_artist
    Field.GENRE -> R.string.field_genre
    Field.FOLDER -> R.string.field_folder
    Field.FORMAT -> R.string.sort_format
    Field.YEAR -> R.string.sort_year
    Field.MINUTES -> R.string.field_minutes
    Field.BITRATE -> R.string.field_bitrate
    Field.PLAYS -> R.string.sort_plays
    Field.LAST_PLAYED -> R.string.field_last_played
    Field.ADDED -> R.string.sort_added
    Field.FAVORITE -> R.string.favorite
    Field.LOSSLESS -> R.string.field_lossless
    Field.LYRICS -> R.string.lyrics
}

internal val Test.label get() = when (this) {
    Test.CONTAINS -> R.string.test_contains
    Test.LACKS -> R.string.test_lacks
    Test.IS -> R.string.test_is
    Test.IS_NOT -> R.string.test_is_not
    Test.BEGINS -> R.string.test_begins
    Test.AT_LEAST -> R.string.test_at_least
    Test.AT_MOST -> R.string.test_at_most
    Test.EQUALS -> R.string.test_equals
    Test.WITHIN -> R.string.test_within
    Test.NOT_WITHIN -> R.string.test_not_within
    Test.YES -> R.string.test_yes
    Test.NO -> R.string.test_no
}

internal val GroupSort.label get() = when (this) {
    GroupSort.NAME -> R.string.sort_name
    GroupSort.SONGS -> R.string.sort_songs
    GroupSort.DURATION -> R.string.sort_duration
    GroupSort.YEAR -> R.string.sort_year
    GroupSort.ADDED -> R.string.sort_added
}
