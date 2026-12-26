// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.os.Bundle
import android.util.Log
import androidx.core.os.BundleCompat
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Mix
import io.github.abdelrahmanmahmoud237.nourman.library.MixKind
import io.github.abdelrahmanmahmoud237.nourman.library.Playlist
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Draft as LyricsDraft
import io.github.abdelrahmanmahmoud237.nourman.lyrics.History
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Line
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Word
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/*
 * Android ends apps in the background whenever it needs memory. What the user was looking at comes back afterwards, and
 * so does what was typed but not saved.
 */

/** Android keeps this small bundle itself. Opened playlists are found again by their numbers, because they may have changed. */
internal fun LibraryUi.toBundle() = Bundle().apply {
    putString("tab", tab.name)
    putParcelableArrayList("trail", trail.takeWhile { it != Place.OfScreen(Screen.MISSING) }.mapTo(ArrayList()) { it.toBundle() })
    putString("search", search.take(200))
    draft?.takeIf { it.songs.size <= 5000 }?.let {
        putStringArray("draft", arrayOf(it.kind.name, it.name.take(1000), it.rules.encode()))
        putLong("draftId", it.id ?: 0)
        putLong("draftParent", it.parent ?: 0)
        putLongArray("draftSongs", it.songs.toLongArray())
        putBoolean("vibe", it.vibe)
    }
}

private fun Place.toBundle() = Bundle().apply {
    when (this@toBundle) {
        is Place.OfTab -> putString("tab", tab.name)
        is Place.OfScreen -> putString("screen", screen.name)
        is Place.OfPlaylist -> putLong("playlist", playlist.id)
        is Place.OfMix -> {
            putString("mix", mix.kind.name)
            putString("name", mix.name)
            putLongArray("songs", mix.songs.toLongArray())
        }
        is Place.OfGroup -> {
            putString("kind", kind.name)
            putStringArray("group", arrayOf(group.key, group.name, group.detail, group.art))
            putInt("songs", group.songs)
            putLong("duration", group.durationMs)
        }
    }
}

private fun place(from: Bundle): Place? = when {
    from.containsKey("tab") -> Tab.entries.find { it.name == from.getString("tab") }?.let(Place::OfTab)
    from.containsKey("screen") -> Screen.entries.find { it.name == from.getString("screen") }?.let(Place::OfScreen)
    from.containsKey("mix") -> MixKind.entries.find { it.name == from.getString("mix") }?.let { Place.OfMix(Mix(it, from.getLongArray("songs")?.toList().orEmpty(), from.getString("name"))) }
    from.containsKey("playlist") -> Place.OfPlaylist(Playlist(from.getLong("playlist"), null, PlaylistKind.SONGS, "", null, 0, 0))
    else -> from.getStringArray("group")?.let { group ->
        val kind = GroupKind.entries.find { it.name == from.getString("kind") } ?: return null
        Place.OfGroup(kind, Group(group[0] ?: return null, group[1], group[2], from.getInt("songs"), from.getLong("duration"), group[3]))
    }
}

/** Reads what [toBundle] wrote. The trail from the first playlist on comes apart, because the playlists have to be read first. */
internal fun LibraryUi.restored(from: Bundle): Pair<LibraryUi, List<Place>?> {
    val draft = from.getStringArray("draft")?.let { saved ->
        Draft(
            PlaylistKind.entries.find { it.name == saved[0] } ?: return@let null, from.getLong("draftId").takeIf { it > 0 }, saved[1].orEmpty(),
            from.getLong("draftParent").takeIf { it > 0 }, from.getLongArray("draftSongs")?.toList().orEmpty(), Rules.decode(saved[2]), from.getBoolean("vibe"),
        )
    }
    val tab = Tab.entries.find { it.name == from.getString("tab") } ?: return this to null
    val trail = BundleCompat.getParcelableArrayList(from, "trail", Bundle::class.java).orEmpty().map(::place).takeWhile { it != null }.filterNotNull()
    val known = trail.takeWhile { it !is Place.OfPlaylist }
    return copy(
        tab = tab, trail = known, search = from.getString("search").orEmpty(), draft = draft,
        panel = draft?.let { if (it.kind == PlaylistKind.SMART) Panel.RULES else Panel.NAME },
    ) to trail.drop(known.size).takeIf { it.isNotEmpty() }
}

/** Lyrics that are being edited, in a file: they can be larger than what Android keeps for an app. Steps back are lost. */
internal class UnsavedLyrics(private val file: File) {
    fun write(editor: Editor?) {
        try {
            if (editor?.changed != true) { file.delete(); return }
            val json = JSONObject().put("song", editor.songId).put("timing", editor.timing).put("byWord", editor.byWord)
                .put("original", lines(editor.original.lines)).put("lines", lines(editor.draft.lines)).put("line", editor.draft.line).put("word", editor.draft.word)
            val new = File(file.path + ".new")
            try { new.writeText(json.toString()); new.renameTo(file) } finally { new.delete() }
        } catch (e: IOException) {
            Log.w("nourman", "Cannot keep unsaved lyrics: ${e.message}")
        }
    }

    fun read(): Editor? = try {
        if (!file.exists()) null else JSONObject(file.readText()).run {
            val old = LyricsDraft(lines(getJSONArray("lines")), getInt("line"), getInt("word"))
            Editor(getLong("song"), Lyrics(lines(getJSONArray("original"))), History(old), getBoolean("timing"), getBoolean("byWord"))
        }
    } catch (e: IOException) { null } catch (e: JSONException) { null }

    private fun lines(lines: List<Line>) = JSONArray(lines.map { line ->
        JSONArray().put(line.text).put(line.startMs ?: -1).put(line.endMs ?: -1).apply { line.words.forEach { put(it.startMs).put(it.start).put(it.end) } }
    })

    private fun lines(saved: JSONArray) = List(saved.length()) { i ->
        val line = saved.getJSONArray(i)
        val text = line.getString(0)
        val words = (3..line.length() - 3 step 3).map { Word(line.getLong(it), line.getInt(it + 1), line.getInt(it + 2)) }.filter { it.start in 0..it.end && it.end <= text.length }
        Line(text, line.getLong(1).takeIf { it >= 0 }, words, line.getLong(2).takeIf { it >= 0 })
    }
}
