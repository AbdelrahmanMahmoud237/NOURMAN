// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.GroupSort
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort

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
    SongSort.DURATION -> R.string.sort_duration
    SongSort.FORMAT -> R.string.sort_format
    SongSort.FILE_NAME -> R.string.sort_file_name
    SongSort.ADDED -> R.string.sort_added
    SongSort.PLAYS -> R.string.sort_plays
}

internal val GroupSort.label get() = when (this) {
    GroupSort.NAME -> R.string.sort_name
    GroupSort.SONGS -> R.string.sort_songs
    GroupSort.DURATION -> R.string.sort_duration
    GroupSort.YEAR -> R.string.sort_year
    GroupSort.ADDED -> R.string.sort_added
}
