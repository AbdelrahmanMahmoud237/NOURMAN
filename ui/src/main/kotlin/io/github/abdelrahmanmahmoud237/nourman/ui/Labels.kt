// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.library.Field
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.GroupSort
import io.github.abdelrahmanmahmoud237.nourman.library.PageKind
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort
import io.github.abdelrahmanmahmoud237.nourman.library.Test
import io.github.abdelrahmanmahmoud237.nourman.theme.Backdrop
import io.github.abdelrahmanmahmoud237.nourman.theme.Density
import io.github.abdelrahmanmahmoud237.nourman.theme.IconStyle
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons

internal val Tab.label get() = when (this) {
    Tab.HOME -> R.string.tab_home
    Tab.SONGS -> R.string.tab_songs
    Tab.ALBUMS -> R.string.tab_albums
    Tab.ARTISTS -> R.string.tab_artists
    Tab.VIBES -> R.string.tab_vibes
    Tab.ALBUM_ARTISTS -> R.string.tab_album_artists
    Tab.GENRES -> R.string.tab_genres
    Tab.FOLDERS -> R.string.tab_folders
    Tab.YEARS -> R.string.tab_years
    Tab.RECENT -> R.string.tab_recent
    Tab.MOST_PLAYED -> R.string.tab_most_played
    Tab.FAVORITES -> R.string.tab_favorites
    Tab.PLAYLISTS -> R.string.tab_playlists
    Tab.RECENTLY_PLAYED -> R.string.tab_recently_played
    Tab.LISTENING -> R.string.tab_listening
}

internal val Tab.icon get() = when (this) {
    Tab.HOME -> Icons.Home
    Tab.SONGS -> Icons.Song
    Tab.ALBUMS -> Icons.Album
    Tab.ARTISTS, Tab.ALBUM_ARTISTS -> Icons.Artist
    Tab.VIBES -> Icons.Vibe
    Tab.GENRES -> Icons.Radio
    Tab.FOLDERS -> Icons.Folder
    Tab.YEARS -> Icons.Orbit
    Tab.RECENT -> Icons.Add
    Tab.MOST_PLAYED -> Icons.Repeat
    Tab.RECENTLY_PLAYED -> Icons.Clock
    Tab.LISTENING -> Icons.Statistics
    Tab.FAVORITES -> Icons.Heart
    Tab.PLAYLISTS -> Icons.Playlist
}

internal val LowPower.label get() = when (this) {
    LowPower.AUTO -> R.string.low_power_auto
    LowPower.ON -> R.string.on
    LowPower.OFF -> R.string.off
}

internal val GroupKind.unknown get() = when (this) {
    GroupKind.ALBUM -> R.string.unknown_album
    GroupKind.ARTIST, GroupKind.ALBUM_ARTIST -> R.string.unknown_artist
    GroupKind.GENRE -> R.string.unknown_genre
    GroupKind.YEAR -> R.string.unknown_year
    GroupKind.FOLDER -> R.string.unknown_file
    GroupKind.VIBE -> R.string.no_vibe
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
    SongSort.LAST_PLAYED -> R.string.field_last_played
    SongSort.TEMPO -> R.string.tempo
    SongSort.ENERGY -> R.string.energy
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
    Field.VIBE -> R.string.vibe
    Field.ENERGY -> R.string.energy
    Field.TEMPO -> R.string.tempo
    Field.BRIGHTNESS -> R.string.brightness_of_sound
    Field.DYNAMICS -> R.string.dynamics
    Field.LOUDNESS -> R.string.loudness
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

internal val Column.label get() = when (this) {
    Column.COVER -> R.string.cover
    Column.NUMBER -> R.string.sort_track_number
    Column.ARTIST -> R.string.sort_artist
    Column.ALBUM -> R.string.sort_album
    Column.PLAYS -> R.string.sort_plays
    Column.TIME -> R.string.sort_duration
    Column.FORMAT -> R.string.sort_format
    Column.TEMPO -> R.string.tempo
    Column.ENERGY -> R.string.energy
}

internal val Module.label get() = when (this) {
    Module.COVER -> R.string.cover
    Module.NAMES -> R.string.module_names
    Module.TIMELINE -> R.string.position
    Module.CONTROLS -> R.string.controls
    Module.LYRICS -> R.string.module_lyrics
    Module.QUEUE -> R.string.up_next
}

internal val Control.label get() = when (this) {
    Control.SHUFFLE -> R.string.shuffle
    Control.PREVIOUS -> R.string.previous
    Control.SEEK_BACK -> R.string.seek_back
    Control.PLAY -> R.string.play
    Control.SEEK_FORWARD -> R.string.seek_forward
    Control.NEXT -> R.string.next
    Control.REPEAT -> R.string.repeat
    Control.FAVORITE -> R.string.favorite
}

internal val Tool.label get() = when (this) {
    Tool.SOUND -> R.string.sound_and_sleep
    Tool.OUTPUTS -> R.string.outputs
    Tool.LOOK -> R.string.look_of_song
    Tool.VIBES -> R.string.vibes_of_song
    Tool.SIMILAR -> R.string.similar_songs
    Tool.LYRICS -> R.string.lyrics
    Tool.QUEUE -> R.string.queue
}

internal val Gesture.label get() = when (this) {
    Gesture.ROW_TO_END -> R.string.gesture_row_to_end
    Gesture.ROW_TO_START -> R.string.gesture_row_to_start
    Gesture.COVER_SWIPE -> R.string.gesture_cover_swipe
    Gesture.COVER_TAP_LEFT -> R.string.gesture_cover_tap_left
    Gesture.COVER_TAP_RIGHT -> R.string.gesture_cover_tap_right
    Gesture.COVER_HOLD -> R.string.gesture_cover_hold
    Gesture.MINI_SWIPE -> R.string.gesture_mini_swipe
    Gesture.GRID_PINCH -> R.string.gesture_grid_pinch
    Gesture.PAGE_SWIPE -> R.string.gesture_page_swipe
}

internal val GestureAction.label get() = when (this) {
    GestureAction.NONE -> R.string.nothing
    GestureAction.SKIP -> R.string.action_skip
    GestureAction.COLUMNS -> R.string.covers_per_row
    GestureAction.PAGES -> R.string.action_pages
    GestureAction.PLAY_NEXT -> R.string.play_next
    GestureAction.ADD_TO_QUEUE -> R.string.add_to_queue
    GestureAction.FAVORITE -> R.string.favorite
    GestureAction.ADD_TO_PLAYLIST -> R.string.add_to_playlist
    GestureAction.VIBES -> R.string.vibes_of_song
    GestureAction.SIMILAR -> R.string.similar_songs
    GestureAction.SEEK_BACK -> R.string.seek_back
    GestureAction.SEEK_FORWARD -> R.string.seek_forward
    GestureAction.PREVIOUS -> R.string.previous
    GestureAction.NEXT -> R.string.next
    GestureAction.PLAY_PAUSE -> R.string.action_play_pause
    GestureAction.OPEN_LYRICS -> R.string.open_lyrics
    GestureAction.OPEN_QUEUE -> R.string.open_queue
    GestureAction.OPEN_SOUND -> R.string.sound_and_sleep
}

internal val GestureAction.icon get() = when (this) {
    GestureAction.PLAY_NEXT -> Icons.PlayNext
    GestureAction.ADD_TO_QUEUE -> Icons.AddToQueue
    GestureAction.FAVORITE -> Icons.Heart
    GestureAction.ADD_TO_PLAYLIST -> Icons.Playlist
    GestureAction.VIBES -> Icons.Vibe
    GestureAction.SIMILAR -> Icons.Radio
    else -> Icons.More
}

internal val IconStyle.label get() = when (this) {
    IconStyle.SHARP -> R.string.icons_sharp; IconStyle.FINE -> R.string.icons_fine; IconStyle.BOLD -> R.string.icons_bold; IconStyle.ROUND -> R.string.icons_round
}

internal val Density.label get() = when (this) {
    Density.COMPACT -> R.string.density_compact; Density.NORMAL -> R.string.density_normal; Density.ROOMY -> R.string.density_roomy
}

internal val Backdrop.label get() = when (this) {
    Backdrop.PLAIN -> R.string.backdrop_plain; Backdrop.GRADIENT -> R.string.backdrop_gradient; Backdrop.IMAGE -> R.string.backdrop_image
}

internal val PageKind.label get() = when (this) {
    PageKind.SONG -> R.string.this_song; PageKind.ALBUM -> R.string.this_album; PageKind.ARTIST -> R.string.this_artist
    PageKind.FOLDER -> R.string.this_folder; PageKind.PLAYLIST -> R.string.this_playlist
}
