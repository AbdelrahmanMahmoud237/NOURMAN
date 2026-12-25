// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Sync
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LyricsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = LibraryDatabase.inMemory(context)
    private val folder = TestFolder(File(context.cacheDir, "lyrics"))
    private val scanner = Scanner(db, folder)
    private val store = LyricsStore(db)

    @After fun close() = db.close()

    private fun frame(id: String, body: ByteArray) = id.toByteArray() + ByteBuffer.allocate(4).putInt(body.size).array() + byteArrayOf(0, 0) + body
    private fun text(id: String, value: String) = frame(id, byteArrayOf(1) + value.toByteArray(Charsets.UTF_16))
    /** Plain lyrics as ID3 stores them. */
    private fun plain(value: String) =
        frame("USLT", byteArrayOf(1) + "eng".toByteArray() + "".utf16() + value.toByteArray(Charsets.UTF_16))
    /** Lyrics with times in milliseconds. */
    private fun timed(vararg lines: Pair<Int, String>) = frame(
        "SYLT", lines.fold(byteArrayOf(1) + "eng".toByteArray() + byteArrayOf(2, 1) + "".utf16()) { all, (ms, line) ->
            all + line.utf16() + ByteBuffer.allocate(4).putInt(ms).array()
        },
    )
    private fun String.utf16() = byteArrayOf(-1, -2) + toByteArray(Charsets.UTF_16LE) + byteArrayOf(0, 0)

    private fun mp3(vararg frames: ByteArray): ByteArray {
        val audio = asset("mp3.mp3").let { all ->
            if (all.copyOf(3).decodeToString() != "ID3") all
            else all.copyOfRange(10 + (6..9).fold(0) { n, i -> n shl 7 or all[i].toInt() }, all.size)
        }
        val body = frames.fold(ByteArray(0)) { all, frame -> all + frame }
        return "ID3".toByteArray() + byteArrayOf(3, 0, 0) + ByteArray(4) { (body.size shr (21 - it * 7) and 127).toByte() } + body + audio
    }

    private suspend fun songs() = db.browse().songList(Query.songs(Scope.All, listOf(Order(SongSort.FILE_NAME)), Filter()).toRoom())
    private suspend fun shown(song: Long) = store.of(song).first()
    private suspend fun lines(query: String) = store.search(query).lines.map { it.line }

    @Test fun readsLyricsInsideFiles() = runBlocking {
        folder.write("a.mp3", mp3(plain("One\nقمر من ورق"), timed(1000 to "One", 2500 to "قمر من ورق")))
        folder.write("b.mp3", mp3(plain("Only text")))
        folder.write("c.mp3", mp3(text("TIT2", "No words")))
        scanner.scan()
        val (a, b, c) = songs()
        assertEquals("the ones with times win", listOf(1000L, 2500L), shown(a.id)?.lyrics?.lines?.map { it.startMs })
        assertEquals("قمر من ورق", shown(a.id)?.lyrics?.lines?.get(1)?.text)
        assertEquals(Sync.NONE to LyricsSource.TAGS, shown(b.id)?.let { it.lyrics.sync to it.source })
        assertNull("nothing is invented", shown(c.id))
        assertEquals(2500L, store.search("القمر").lines.single().startMs)
    }

    private fun little(value: Int) = ByteArray(4) { (value shr it * 8).toByte() }
    private fun big(value: Int) = ByteBuffer.allocate(4).putInt(value).array()
    private fun box(name: String, body: ByteArray) = big(body.size + 8) + name.toByteArray(Charsets.ISO_8859_1) + body

    /** Adds a comment block right after the first block, which describes the sound. */
    private fun flac(field: String): ByteArray {
        val audio = asset("flac.flac")
        val comment = field.toByteArray().let { little(1) + "x".toByteArray() + little(1) + little(it.size) + it }
        return audio.copyOf(42) + byteArrayOf(4) + big(comment.size).copyOfRange(1, 4) + comment + audio.copyOfRange(42, audio.size).withoutComments()
    }

    private fun ByteArray.withoutComments(): ByteArray {
        var at = 0
        var out = ByteArray(0)
        do {
            val last = this[at].toInt() and 128 != 0
            val end = at + 4 + ByteBuffer.wrap(byteArrayOf(0) + copyOfRange(at + 1, at + 4)).getInt()
            // Padding instead of the comment, so that the last block stays the last.
            out += (if (this[at].toInt() and 127 == 4) byteArrayOf((if (last) 129 else 1).toByte()) else byteArrayOf(this[at])) + copyOfRange(at + 1, end)
            at = end
        } while (!last)
        return out + copyOfRange(at, size)
    }

    /** An APE tag goes to the end of the file. */
    private fun ape(value: String): ByteArray {
        val item = value.toByteArray().let { little(it.size) + little(0) + "Lyrics".toByteArray() + byteArrayOf(0) + it }
        return asset("ape.ape") + item + "APETAGEX".toByteArray() + little(2000) + little(item.size + 32) + little(1) + little(0) + ByteArray(8)
    }

    /** The description is the last part of the file, so nothing else moves. */
    private fun m4a(value: String): ByteArray {
        val file = asset("aac.m4a")
        val start = file.decodeToString(Charsets.ISO_8859_1).lastIndexOf("moov") - 4
        val old = file.copyOfRange(start + 8, file.size)
        val udta = old.decodeToString(Charsets.ISO_8859_1).lastIndexOf("udta").let { if (it < 0) old.size else it - 4 }
        val item = box("\u00a9lyr", box("data", big(1) + big(0) + value.toByteArray()))
        val handler = box("hdlr", ByteArray(8) + "mdirappl".toByteArray() + ByteArray(9))
        return file.copyOf(start) + box("moov", old.copyOf(udta) + box("udta", box("meta", ByteArray(4) + handler + box("ilst", item))))
    }

    private fun ByteArray.decodeToString(charset: Charset) = String(this, charset)

    @Test fun readsLyricsOfOtherFormats() = runBlocking {
        folder.write("a.flac", flac("LYRICS=[00:01.00]قمر"))
        folder.write("b.flac", flac("UNSYNCEDLYRICS=Plain"))
        folder.write("c.ape", ape("Monkey"))
        folder.write("d.m4a", m4a("Apple\nTwo"))
        scanner.scan()
        assertEquals(listOf("قمر", "Plain", "Monkey", "Apple\nTwo"), songs().map { shown(it.id)?.lyrics?.text })
        assertEquals(1000L, shown(songs()[0].id)?.lyrics?.lines?.single()?.startMs)
    }

    @Test fun readsLyricsNextToFiles() = runBlocking {
        folder.write("one/Song.mp3", mp3(plain("Inside")))
        folder.write("one/song.LRC", "[00:01.00]Beside".toByteArray())
        folder.write("one/song.txt", "Text".toByteArray())
        folder.write("one/other.lrc", "[00:01.00]Unrelated".toByteArray())
        folder.write("two/Song.mp3", mp3())
        folder.write("two/Song.txt", "وكنت أعد أقمار الورق\nوالليل طويل".toByteArray(Charset.forName("windows-1256")))
        scanner.scan()
        val (one, two) = songs().sortedBy { it.uri }
        assertEquals("Beside" to LyricsSource.FILE, shown(one.id)?.let { it.lyrics.text to it.source })
        assertEquals("وكنت أعد أقمار الورق\nوالليل طويل", shown(two.id)?.lyrics?.text)
        assertEquals(emptyList<String>(), lines("inside") + lines("unrelated"))

        // A changed lyrics file is read without opening the music again, and without it the tags count again.
        val opened = folder.opened
        folder.write("one/song.LRC", "[00:01.00]Changed".toByteArray(), modified = 1_700_000_500)
        scanner.scan()
        assertEquals("only the lyrics file is opened", opened + 1, folder.opened)
        assertEquals(listOf("Changed"), lines("changed"))
        folder.delete("one/song.LRC")
        folder.delete("one/song.txt")
        scanner.scan()
        assertEquals("Inside", shown(one.id)?.lyrics?.text)
        assertEquals(emptyList<String>(), lines("changed"))
        scanner.scan()
        assertEquals("nothing is left to do", opened + 1, folder.opened)
    }

    @Test fun theUsersLyricsStay() = runBlocking {
        folder.write("a.mp3", mp3(plain("From the tags")))
        scanner.scan()
        val id = songs().single().id
        store.save(id, Lrc.parse("[00:01.00]Mine"))
        folder.write("a.mp3", mp3(plain("New tags"), text("TIT2", "New title")), modified = 1_700_000_100)
        scanner.scan()
        folder.move("a.mp3", "b/c.mp3")
        scanner.scan()
        assertEquals("Mine", shown(id)?.lyrics?.text)
        assertEquals(true, shown(id)?.others)
        assertEquals(listOf("Mine"), lines("mine"))
        assertEquals(emptyList<String>(), lines("tags"))
        assertEquals("New title", store.search("title new").songs.single().title)
        store.save(id, Lyrics(emptyList()))
        assertEquals("hidden", true, shown(id)?.lyrics?.isEmpty)
        assertEquals(emptyList<String>(), lines("tags") + lines("mine"))
        store.save(id, null)
        assertEquals("New tags", shown(id)?.lyrics?.text)
        assertEquals(listOf("New tags"), lines("tags"))
        assertEquals("other files are left out while they are gone", 0, run { folder.delete("b/c.mp3"); scanner.scan(); store.search("tags").lines.size })
    }

    @Test fun importsWhatIsCertainAndAsksAboutTheRest() = runBlocking {
        fun song(title: String) = mp3(text("TIT2", title), text("TPE1", "Lune Atlas"))
        folder.write("1.mp3", song("Paper Moons"))
        folder.write("2.mp3", song("Harbour"))
        folder.write("3.mp3", song("Glass Letters"))
        scanner.scan()
        val (moons, harbour, glass) = songs()
        store.save(glass.id, Lrc.parse("Mine"))
        fun file(name: String, text: ByteArray) = LyricsStore.FileText(name, "Lyrics") { ByteArrayInputStream(text) }
        val files = listOf(
            file("Lune Atlas - Paper Moons.lrc", "[00:01.00]Counting moons".toByteArray()),
            file("Harbour.lrc", "[00:01.00]Lights".toByteArray()),
            file("Lune Atlas - Glass Letters.lrc", "[00:01.00]Theirs".toByteArray()),
            file("Nobody - Nothing.txt", "Who knows".toByteArray()),
            file("empty.txt", ByteArray(0)),
            file("binary.lrc", ByteArray(100)),
        )
        assertEquals(ImportState.Idle(added = 1, uncertain = 3, unreadable = 2), store.import(files) {})
        assertEquals("Counting moons", shown(moons.id)?.lyrics?.text)
        assertEquals("own lyrics are not replaced without asking", "Mine", shown(glass.id)?.lyrics?.text)

        val waiting = store.imports().first()
        assertEquals(listOf("Harbour.lrc", "Lune Atlas - Glass Letters.lrc", "Nobody - Nothing.txt"), waiting.map { it.name })
        assertEquals(listOf(harbour.id, glass.id), waiting.take(2).map { it.songs.first().id })
        assertEquals("Who knows", waiting[2].firstLines)
        store.decide(waiting[0].id, harbour.id)
        store.decide(waiting[1].id, null)
        assertEquals("Lights", shown(harbour.id)?.lyrics?.text)
        assertEquals("Mine", shown(glass.id)?.lyrics?.text)
        // Importing the folder again asks only about what is still open.
        store.import(files) {}
        assertEquals(listOf("Lune Atlas - Glass Letters.lrc", "Nobody - Nothing.txt"), store.imports().first().map { it.name })
    }

    @Test fun searchesEverywhereQuickly() = runBlocking {
        val words = "paper moon river light window street winter summer glass letter harbour silver quiet weather wire hold turn fold round hide learn count tide sky half"
            .split(' ')
        val dao = db.scan()
        fun word(n: Int) = words[Math.floorMod(n * 7919 + n / 25, words.size)]
        fun text(i: Int) = (0 until 40).joinToString("\n") { line ->
            "[${Lrc.stamp(line * 4000L)}]" + if (i == 77 && line == 30) "قمر من ورق the only one" else List(6) { word(i * 31 + line * 6 + it) }.joinToString(" ")
        }
        val texts = List(400, ::text)
        val prepare = System.nanoTime()
        val indexed = texts.map { SearchText.index(Lrc.parse(it).text) }
        val perSong = (System.nanoTime() - prepare) / 1000 / texts.size
        dao.batch {
            repeat(10_000) { i ->
                val file = dao.insert(FileRow(location = "$i", uri = "file:///$i", name = "$i.mp3", folder = "f${i / 12}", size = 1, modified = 1, hash = "$i", cue = null, problem = null))
                val title = "${word(i)} ${word(i / 3)} $i"
                val artist = "Artist ${i % 700}"
                val id = dao.insert(
                    TrackRow(
                        fileId = file, segment = 0, startMs = 0, endMs = null, title = title, titleKey = TextKey.of(title), artist = artist,
                        artistKey = TextKey.of(artist), albumId = null, albumArtistId = null, track = 1, disc = null, year = null, durationMs = 200_000,
                        codec = "mp3", lossless = false, sampleRate = 44100, channels = 2, bits = 0, bitrate = 128, available = true, added = 1,
                    ),
                )
                dao.insert(SongText(id, SearchText.index(title), SearchText.index(artist), ""))
                // The one with the Arabic line is used only once.
                val which = if (i == 7777) 77 else i % 400 + if (i % 400 == 77) 1 else 0
                db.lyrics().insert(LyricsRow(id, LyricsSource.TAGS.ordinal, texts[which], Sync.LINE.ordinal))
                db.lyrics().insert(LyricsText(id, indexed[which]))
            }
        }
        val hit = store.search("القمر").lines.single()
        assertEquals(120_000L to "قمر من ورق the only one", hit.startMs to hit.line)
        // Everything a person passes through while typing, and the worst cases.
        val report = StringBuilder()
        var slowest = 0L
        for (query in listOf("p", "pa", "paper", "paper m", "paper moon river", "the only one", "7777", "s", "nothing like this", "artist 69")) {
            store.search(query)
            val times = List(5) { val start = System.nanoTime(); store.search(query); (System.nanoTime() - start) / 1_000_000 }.sorted()
            report.append("$query ${times[2]} ms; ")
            slowest = maxOf(slowest, times[2])
            if (query == "paper moon river") {
                val text = SearchText.query(query)
                fun <T> ms(name: String, block: suspend () -> T) = runBlocking { block(); val t = System.nanoTime(); block(); report.append("[$name ${(System.nanoTime() - t) / 1_000_000}] ") }
                ms("songs") { db.browse().songList(Query.search(text, query, 50).toRoom()) }
                ms("artists") { db.browse().groupList(Query.groups(GroupKind.ARTIST, listOf(Order(GroupSort.SONGS, true)), Filter(query), 12).toRoom()) }
                ms("albums") { db.browse().groupList(Query.groups(GroupKind.ALBUM, listOf(Order(GroupSort.SONGS, true)), Filter(query), 12).toRoom()) }
                ms("phrase") { db.lyrics().search(text.phrase()!!, 60) }
                ms("words") { db.lyrics().search(text.allWords(), 60) }
            }
        }
        Log.i("nourman-perf", "search in 10000 songs with lyrics: $report preparing one song: $perSong us")
        assertTrue("search took too long: $report", slowest < 400) // the budget of 150 ms is for a release build
    }
}
