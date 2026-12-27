// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.os.Bundle
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Field
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Mix
import io.github.abdelrahmanmahmoud237.nourman.library.MixKind
import io.github.abdelrahmanmahmoud237.nourman.library.Playlist
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Rule
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.Test as Check
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Draft as LyricsDraft
import io.github.abdelrahmanmahmoud237.nourman.lyrics.History
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** What comes back after Android ended the app in the background. */
@RunWith(AndroidJUnit4::class)
class RestoreTest {
    /** Android writes the bundle to another process and back. */
    private fun again(ui: LibraryUi): Pair<LibraryUi, List<Place>?> {
        val parcel = Parcel.obtain()
        parcel.writeBundle(ui.toBundle())
        parcel.setDataPosition(0)
        return LibraryUi().restored(parcel.readBundle(javaClass.classLoader)!!).also { parcel.recycle() }
    }

    @Test fun theOpenListComesBack() {
        val album = Place.OfGroup(GroupKind.ALBUM, Group("7", "Qamar", null, 12, 3000, "9-1"))
        val found = LibraryUi(tab = Tab.ALBUMS, trail = listOf(Place.OfScreen(Screen.SEARCH), album), search = "qam")
        assertEquals(found to null, again(found))
        val more = LibraryUi(tab = Tab.ARTISTS, trail = listOf(Place.OfScreen(Screen.MORE), Place.OfTab(Tab.GENRES)))
        assertEquals(more to null, again(more))
        // A mix is only made once, so it must not be another one.
        val mix = LibraryUi(trail = listOf(Place.OfMix(Mix(MixKind.SIMILAR, listOf(9, 3, 7), "Qamar")), album))
        assertEquals(mix to null, again(mix))
        // Playlists are read again before they open, and so is what was opened from them.
        val lists = LibraryUi(tab = Tab.PLAYLISTS, trail = listOf(
            Place.OfPlaylist(Playlist(3, null, PlaylistKind.FOLDER, "a", null, 0, 0)), Place.OfPlaylist(Playlist(4, 3, PlaylistKind.SONGS, "b", null, 0, 0)), album,
        ))
        val (now, later) = again(lists)
        assertEquals(LibraryUi(tab = Tab.PLAYLISTS), now)
        assertEquals(listOf(3L, 4L, null), later!!.map { (it as? Place.OfPlaylist)?.playlist?.id })
        assertEquals(album, later.last())
        // Nonsense from an older version does no harm.
        assertEquals(LibraryUi() to null, LibraryUi().restored(Bundle().apply { putString("tab", "GONE") }))
    }

    @Test fun unsavedPlaylistsAndVibesComeBack() {
        val named = LibraryUi(tab = Tab.PLAYLISTS, panel = Panel.NAME, draft = Draft(PlaylistKind.SONGS, name = "Nachts", parent = 3, songs = listOf(5, 9)))
        assertEquals(named to null, again(named))
        val vibe = LibraryUi(panel = Panel.RULES, draft = Draft(PlaylistKind.SMART, 8, "Calm", rules = Rules(rules = listOf(Rule(Field.TEMPO, Check.AT_MOST, "90"))), vibe = true))
        assertEquals(vibe to null, again(vibe))
    }

    @Test fun unsavedLyricsComeBack() {
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "unsaved.json").also { it.delete() }
        val store = UnsavedLyrics(file)
        assertNull(store.read())
        val draft = LyricsDraft.of(Lrc.parse("[00:01.00]<00:01.00>One <00:02.00>two\n[00:03.00]قمر\nlast"))
        val editor = Editor(7, Lyrics(emptyList()), History(draft), timing = true, byWord = true)
        store.write(editor)
        val back = store.read()!!
        assertEquals(listOf(draft, 7L, true, true, editor.original), listOf(back.draft, back.songId, back.timing, back.byWord, back.original))
        // Half a file is as good as none.
        file.writeText(file.readText().take(60))
        assertNull(store.read())
        // Nothing stays behind once everything is saved.
        store.write(editor)
        store.write(null)
        assertFalse(file.exists())
    }
}
