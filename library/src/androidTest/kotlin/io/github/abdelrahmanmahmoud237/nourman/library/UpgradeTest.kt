// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Builds databases of older versions from their exported schemas and opens them with the current app. */
@RunWith(AndroidJUnit4::class)
class UpgradeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun fromVersion1() = upgrade(1)
    @Test fun fromVersion2() = upgrade(2) { it.execSQL("UPDATE tracks SET favorite = 1") }

    @Test fun fromVersion3() = upgrade(3)
    @Test fun fromVersion4() = upgrade(4)
    @Test fun fromVersion5() = upgrade(5)
    @Test fun fromVersion6() = upgrade(6)

    private fun upgrade(version: Int, change: (SQLiteConnection) -> Unit = {}) = runBlocking {
        context.deleteDatabase("library.db")
        val file = context.getDatabasePath("library.db").apply { parentFile!!.mkdirs() }
        val old: SQLiteConnection = BundledSQLiteDriver().open(file.path)
        val name = "io.github.abdelrahmanmahmoud237.nourman.library.LibraryDatabase/$version.json"
        val schema = JSONObject(asset(name).decodeToString()).getJSONObject("database")
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            fun run(sql: String) = old.execSQL(sql.replace("\${TABLE_NAME}", entity.getString("tableName")))
            run(entity.getString("createSql"))
            entity.optJSONArray("indices")?.let { all -> for (n in 0 until all.length()) run(all.getJSONObject(n).getString("createSql")) }
        }
        schema.getJSONArray("setupQueries").let { all -> for (n in 0 until all.length()) old.execSQL(all.getString(n)) }
        old.execSQL("INSERT INTO files (id, location, uri, name, folder, size, modified, hash, missing) VALUES (7, 'test:a.mp3', 'file:///a.mp3', 'a.mp3', '/', 5, 9, 'h', 0)")
        old.execSQL(
            "INSERT INTO tracks (id, fileId, segment, startMs, title, titleKey, artistKey, durationMs, codec, lossless, sampleRate, channels, bits, bitrate, available, added, plays) " +
                "VALUES (41, 7, 0, 0, 'Kept', 'kept', '', 1000, 'mp3', 0, 44100, 2, 0, 128, 1, 1, 3)",
        )
        change(old)
        old.execSQL("PRAGMA user_version = $version")
        old.close()

        val new = LibraryDatabase.open(context)
        try {
            val song = new.browse().songList(Query.songs(Scope.MostPlayed, emptyList(), Filter()).toRoom()).single()
            assertEquals(41L to "Kept", song.id to song.title)
            assertNull(song.art)
            assertEquals(version == 2, new.browse().details(41).first()?.favorite)
            assertEquals("the next scan must look for pictures and lyrics", version < 3, new.scan().files().single().modified < 0)
            val lists = PlaylistStore(new)
            lists.add(lists.create("New", PlaylistKind.SONGS, null), listOf(41))
            assertEquals(1, lists.all.first().single().songs)
            new.browse().setLeftAt(41, 5000)
            assertEquals(5000L, new.browse().songList(Query.songs(listOf(41L)).toRoom()).single().leftAtMs)
            PageStore(new).setImage(Page(PageKind.SONG, 41), "0".repeat(32))
            assertEquals("0".repeat(32), new.browse().songList(Query.songs(listOf(41L)).toRoom()).single().art)
            val vibes = VibeStore(new)
            vibes.save(new.vibes().toHear(Estimates.VERSION).map { AnalysisRow(it.id, it.hash, Estimates.VERSION, 90, 30, -20, 40, 5) })
            vibes.choose(vibes.save(null, "Night", Rules()), listOf(41), VibeChoice.ALWAYS)
            assertEquals(1, new.browse().groupList(Query.groups(GroupKind.VIBE, emptyList(), Filter()).toRoom()).single().songs)
            new.listening().note(41, 1_700_000_000_000, 60, 90_000, true)
            assertEquals(90_000L, new.listening().days(0, 100_000).single().heardMs)
            assertEquals("plays from before the history stay", 3, new.browse().songList(Query.songs(listOf(41L)).toRoom()).single().plays)
            val store = LyricsStore(new)
            store.save(41, io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc.parse("Still here"))
            assertEquals("Still here", store.search("here").lines.single().line)
        } finally {
            new.close()
            context.deleteDatabase("library.db")
        }
    }
}
