// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.os.Bundle
import android.util.Log
import io.github.abdelrahmanmahmoud237.nourman.library.Group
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

/** Android keeps this small bundle itself. The opened playlist is found again by its number, because it may have changed. */
internal fun LibraryUi.toBundle() = Bundle().apply {
    putString("tab", tab.name)
    opened?.let { putStringArray("opened", arrayOf(it.key, it.name, it.detail, it.art)); putInt("songs", it.songs); putLong("duration", it.durationMs) }
    place?.let { putLong("place", it.id) }
    if (panel == Panel.SEARCH || opened != null) putString("search", search.take(200))
    putBoolean("searching", panel == Panel.SEARCH)
    draft?.takeIf { it.songs.size <= 5000 }?.let {
        putStringArray("draft", arrayOf(it.kind.name, it.name.take(1000), it.rules.encode()))
        putLong("draftId", it.id ?: 0)
        putLong("draftParent", it.parent ?: 0)
        putLongArray("draftSongs", it.songs.toLongArray())
        putBoolean("vibe", it.vibe)
    }
}

/** Reads what [toBundle] wrote. The opened playlist is only given as a number in the second value. */
internal fun LibraryUi.restored(from: Bundle): Pair<LibraryUi, Long?> {
    val opened = from.getStringArray("opened")?.let { Group(it[0] ?: return@let null, it[1], it[2], from.getInt("songs"), from.getLong("duration"), it[3]) }
    val draft = from.getStringArray("draft")?.let { saved ->
        Draft(
            PlaylistKind.entries.find { it.name == saved[0] } ?: return@let null, from.getLong("draftId").takeIf { it > 0 }, saved[1].orEmpty(),
            from.getLong("draftParent").takeIf { it > 0 }, from.getLongArray("draftSongs")?.toList().orEmpty(), Rules.decode(saved[2]), from.getBoolean("vibe"),
        )
    }
    val tab = Tab.entries.find { it.name == from.getString("tab") } ?: return this to null
    return copy(
        tab = tab, opened = opened.takeIf { tab.kind != null }, search = from.getString("search").orEmpty(), draft = draft,
        panel = when { draft != null -> if (draft.kind == PlaylistKind.SMART) Panel.RULES else Panel.NAME; from.getBoolean("searching") -> Panel.SEARCH; else -> null },
    ) to from.getLong("place").takeIf { it > 0 }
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
