// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Test as Check
import io.github.abdelrahmanmahmoud237.nourman.player.SoundAnalysis.Measures
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(AndroidJUnit4::class)
class VibeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LibraryDatabase.inMemory(context)
    private val dao = db.scan()
    private val vibes = VibeStore(db)
    private val notes = File(context.cacheDir, "hearing").apply { delete() }

    @After fun close() = db.close()

    private suspend fun add(title: String, hash: String = title, genre: Long? = null, plays: Int = 0, to: LibraryDatabase = db): Long {
        val file = to.scan().insert(FileRow(0, "primary:Music/$title.mp3", "file:///$title", "$title.mp3", "Music", 1, 1, hash, null, null))
        val id = to.scan().insert(
            TrackRow(0, file, 0, 0, null, title, TextKey.of(title), null, "", null, null, null, null, null, 180_000, "mp3", false, 44100, 2, 0, 128, true, 1, plays),
        )
        if (genre != null) to.scan().insertGenres(listOf(TrackGenre(id, genre)))
        return id
    }
    private suspend fun heard(song: Long, tempo: Int?, energy: Int?, brightness: Int = 50) {
        val hash = db.vibes().toHear(Estimates.VERSION).first { it.id == song }.hash
        vibes.save(listOf(AnalysisRow(song, hash, Estimates.VERSION, tempo, energy, -14, brightness, 8)))
    }
    private suspend fun songs(vibe: Long?, by: SongSort = SongSort.TITLE) = db.browse().songList(
        Query.songs(Scope.In(GroupKind.VIBE, vibe?.toString().orEmpty()), listOf(Order(by)), Filter()).toRoom(),
    ).joinToString("") { it.title }
    private suspend fun groups(filter: Filter = Filter()) =
        db.browse().groupList(Query.groups(GroupKind.VIBE, listOf(Order(GroupSort.NAME)), filter).toRoom()).map { it.name to it.songs }

    @Test fun rulesDecideAndTheUserDecidesMore() = runBlocking {
        val calm = vibes.save(null, " Very\n calm=1 ", Rules(rules = listOf(Rule(Field.ENERGY, Check.AT_MOST, "40"))))
        assertEquals("Very calm 1", vibes.all.first().single().name)
        val own = vibes.save(null, "By hand", Rules())
        val (a, b, c, d) = "abcd".map { add("$it") }
        assertEquals("nothing was heard yet", "" to "abcd", songs(calm) to songs(null))
        heard(a, 90, 20); heard(b, null, 40); heard(c, 130, 80)
        assertEquals("ab" to "", songs(calm) to songs(own))
        assertEquals(listOf("By hand" to 0, "Very calm 1" to 2, null to 2), groups())
        assertEquals(listOf("Very calm 1" to 2), groups(Filter("very")))

        vibes.choose(calm, listOf(b), VibeChoice.NEVER)
        vibes.choose(calm, listOf(c, d), VibeChoice.ALWAYS)
        vibes.choose(own, listOf(a, 999), VibeChoice.ALWAYS) // a song that is gone does no harm
        assertEquals("acd" to "a", songs(calm) to songs(own))
        assertEquals(SongVibes(setOf(calm, own), mapOf(own to VibeChoice.ALWAYS)), vibes.of(a).first())

        // Choices outlive changed rules, new estimates, and another name.
        vibes.save(calm, "Calmer", Rules(rules = listOf(Rule(Field.TEMPO, Check.AT_LEAST, "200"))))
        assertEquals("cd", songs(calm))
        vibes.choose(calm, listOf(b, c, d), null)
        assertEquals("", songs(calm))
        vibes.delete(own)
        assertEquals(SongVibes(), vibes.of(a).first())
    }

    /** Vibes can also look at names, which change with a scan. */
    @Test fun otherRulesCountAsWell() = runBlocking {
        val ambient = dao.insert(GenreRow(0, "Ambient", "ambient"))
        val calm = vibes.save(null, "Calm", Rules(false, listOf(Rule(Field.GENRE, Check.IS, "ambient"), Rule(Field.ENERGY, Check.AT_MOST, "30"))))
        add("a", genre = ambient); val b = add("b"); add("c")
        assertEquals("", songs(calm))
        vibes.sortAll()
        assertEquals("a", songs(calm))
        heard(b, 100, 30)
        assertEquals("ab", songs(calm))

        // Smart playlists can ask for vibes and estimates, and lists can be sorted by them.
        suspend fun found(vararg rules: Rule) = db.browse().songList(Query.songs(Scope.Smart(0, Rules(rules = rules.toList())), listOf(Order(SongSort.TITLE)), Filter()).toRoom()).joinToString("") { it.title }
        assertEquals("ab", found(Rule(Field.VIBE, Check.IS, "Calm")))
        assertEquals("c", found(Rule(Field.VIBE, Check.IS_NOT, "Calm")))
        assertEquals("b", found(Rule(Field.LOUDNESS, Check.AT_LEAST, "-20")))
        val sorted = db.browse().songList(Query.songs(Scope.All, listOf(Order(SongSort.TEMPO)), Filter()).toRoom())
        assertEquals("b" to 100, sorted.first().title to sorted.first().tempo)
        assertNull(sorted.last().energy)
        assertEquals(-14, db.browse().details(b).first()?.loudness)
    }

    @Test fun startsWithVibesThatFitTheirNames() = runBlocking {
        vibes.addDefaults(listOf("Chill", "Hype", "Dark", "Focus", "Melancholy"))
        val chill = vibes.all.first().first { it.name == "Chill" }
        vibes.delete(vibes.all.first().first { it.name == "Dark" }.id)
        vibes.save(chill.id, "Chill", Rules())
        vibes.addDefaults(listOf("Chill", "Hype", "Dark", "Focus", "Melancholy"))
        assertEquals(listOf("Chill", "Dark", "Focus", "Hype", "Melancholy"), vibes.all.first().map { it.name })
        assertTrue("a changed vibe stays as it is", vibes.all.first().first().rules.rules.isEmpty())
        val party = add("party")
        heard(party, 128, 85, 70)
        assertEquals(setOf("Hype"), vibes.of(party).first().fitting.map { id -> vibes.all.first().first { it.id == id }.name }.toSet())
    }

    // Hearing.

    private val order = ConcurrentLinkedQueue<String>()
    private val something = Measures(120f, 0.8f, -12f, 6f, 2000f, 4f)
    private fun analyzer(open: (String) -> ParcelFileDescriptor? = { pipe() }, measure: (SongToHear, () -> Boolean) -> Measures?) =
        Analyzer(db, vibes, notes, open) { _, song, stop -> order += song.name.substringBefore('.'); measure(song, stop) }
    private fun pipe() = ParcelFileDescriptor.createPipe().let { (read, write) -> write.close(); read }

    @Test fun goesOnWhereItWasStopped() = runBlocking {
        for (i in 0 until 50) add("s$i", plays = 100 - i)
        val reached = CompletableDeferred<Unit>()
        val job = launch {
            analyzer { song, stop ->
                if (song.name == "s30.mp3") { reached.complete(Unit); while (!stop()) Thread.sleep(1); null } else something
            }.run(1, 0)
        }
        reached.await()
        job.cancelAndJoin()
        assertEquals("the most played first, and nothing is lost", AnalysisCount(50, 30, 0), vibes.count().first())
        assertEquals("", notes.readText())
        order.clear()
        analyzer { _, _ -> something }.run(2, 0)
        assertEquals((30 until 50).map { "s$it" }.toSet() to 20, order.toSet() to order.size)
        assertEquals(AnalysisCount(50, 50, 0), vibes.count().first())
        order.clear()
        analyzer { _, _ -> something }.run(1, 0)
        assertTrue("nothing is heard twice", order.isEmpty())

        // Unless the file has another content now.
        dao.update(dao.files().first { it.name == "s7.mp3" }.copy(hash = "new"))
        assertEquals(1, vibes.count().first().left)
        analyzer { _, _ -> something }.run(1, 0)
        assertEquals(listOf("s7"), order.toList())
    }

    @Test fun theSongTheUserWaitsForComesFirst() = runBlocking {
        for (i in 0 until 5) add("s$i", plays = 100 - i)
        val wanted = add("wanted")
        var saved = false
        analyzer { song, _ ->
            if (song.name == "s0.mp3") saved = runBlocking { db.browse().details(wanted).first()?.energy != null }
            something
        }.run(1, 0, wanted)
        assertEquals("wanted s0 s1 s2 s3 s4", order.joinToString(" "))
        assertTrue("saved before the next one", saved)
    }

    @Test fun copesWithFilesThatCannotBeHeard() = runBlocking {
        add("silent"); add("locked"); val crash = add("crash"); val fine = add("fine")
        // The app ended twice while it heard this one.
        notes.writeText("$crash:2")
        analyzer({ if ("locked" in it) throw FileNotFoundException() else pipe() }) { song, _ -> if (song.name == "silent.mp3") null else something }.run(2, 0)
        assertEquals(setOf("silent", "fine"), order.toSet())
        assertEquals("a locked file gets another chance", AnalysisCount(4, 1, 2), vibes.count().first())
        assertEquals(listOf("locked"), db.vibes().toHear(Estimates.VERSION).map { it.name.substringBefore('.') })
        assertEquals(120, db.browse().details(fine).first()?.tempo)
        notes.writeText("nonsense 5: :")
        assertTrue(Attempts(notes).begin(1))
    }

    /** Another phone has other ids, but the same names and files. */
    @Test fun travelsInABackup() = runBlocking {
        vibes.save(null, "Night", Rules(rules = listOf(Rule(Field.ENERGY, Check.AT_MOST, "30"))))
        val day = vibes.save(null, "Day", Rules())
        val a = add("a"); val b = add("b")
        vibes.choose(day, listOf(a), VibeChoice.ALWAYS)
        vibes.choose(vibes.all.first().last().id, listOf(b), VibeChoice.NEVER)
        val pages = PageStore(db).export()

        val other = LibraryDatabase.inMemory(context)
        try {
            val there = VibeStore(other)
            there.addDefaults(listOf("Chill"))
            there.import(vibes.export())
            PageStore(other).import(pages)
            add("x", to = other); val b2 = add("b", to = other); val a2 = add("a", to = other)
            PageStore(other).arrive()
            val names = there.all.first().associate { it.id to it.name }
            assertEquals(listOf("Day", "Night"), names.values.toList())
            assertEquals(mapOf("Day" to VibeChoice.ALWAYS), there.of(a2).first().choices.mapKeys { names[it.key] })
            assertEquals(mapOf("Night" to VibeChoice.NEVER), there.of(b2).first().choices.mapKeys { names[it.key] })
            assertEquals("30", there.all.first().last().rules.rules.single().value)
            assertTrue("nothing waits any more", PageStore(other).all.first().isEmpty())
        } finally {
            other.close()
        }
    }
}
