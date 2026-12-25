// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import io.github.abdelrahmanmahmoud237.nourman.player.SoundAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Hears songs that were not heard yet and saves what it finds. Safe to stop at any time: it goes on where it was, because the
 * database knows which songs are left.
 */
internal class Analyzer(
    db: LibraryDatabase, private val store: VibeStore, notes: File, private val open: (uri: String) -> ParcelFileDescriptor?,
    private val measure: (fd: Int, song: SongToHear, stop: () -> Boolean) -> SoundAnalysis.Measures? = { fd, song, stop ->
        SoundAnalysis.measure(fd, song.name, song.startMs, song.endMs ?: 0, stop)
    },
) {
    private val dao = db.vibes()
    private val attempts = Attempts(notes)

    /** Hears everything that is left, [readers] songs at a time, beginning with the song [first], which is saved at once. The threads do not take time from anything that runs with a better [priority]. */
    suspend fun run(readers: Int, priority: Int, first: Long? = null) = coroutineScope {
        val writer = Writer()
        // Files that cannot be opened now come again next time.
        val done = HashSet<Long>()
        try {
            while (true) {
                // Scans may find more in the meantime.
                val songs = dao.toHear(Estimates.VERSION).filter { done.add(it.id) }.sortedBy { it.id != first }.ifEmpty { break }
                val next = AtomicInteger()
                coroutineScope {
                    repeat(readers) {
                        launch(Dispatchers.IO) { while (true) hear(songs.getOrNull(next.getAndIncrement()) ?: break, priority)?.let { writer.add(it, it.trackId == first) } }
                    }
                }
                writer.save()
            }
        } finally {
            withContext(NonCancellable) { writer.save() }
        }
    }

    /** Null if the file cannot be opened now. */
    private suspend fun hear(song: SongToHear, priority: Int): AnalysisRow? {
        val job = currentCoroutineContext().job
        // If the app was ended twice in the middle of a file, the file is probably what ended it.
        if (!attempts.begin(song.id)) return Estimates.of(song, null)
        val before = Process.getThreadPriority(Process.myTid())
        try {
            Process.setThreadPriority(priority)
            val measured = (open(song.uri) ?: return null).use { measure(it.fd, song) { !job.isActive } }
            job.ensureActive()
            return Estimates.of(song, measured)
        } catch (e: IOException) {
            Log.w("nourman", "Cannot hear a file: ${e.javaClass.simpleName}")
        } catch (e: SecurityException) {
            Log.w("nourman", "Cannot hear a file: ${e.javaClass.simpleName}")
        } catch (e: IllegalStateException) { // also CancellationException, which has to go on
            job.ensureActive()
            Log.w("nourman", "Cannot hear a file: ${e.javaClass.simpleName}")
        } finally {
            Process.setThreadPriority(before)
            attempts.end(song.id)
        }
        return null
    }

    /** Saves several songs at once, because each change makes the lists on screen look again. */
    private inner class Writer {
        private val lock = Mutex()
        private val rows = ArrayList<AnalysisRow>()
        private var last = TimeSource.Monotonic.markNow()

        suspend fun add(row: AnalysisRow, now: Boolean) = lock.withLock {
            rows += row
            if (now || rows.size >= BATCH || last.elapsedNow() > SAVE_AFTER) write()
        }
        suspend fun save() = lock.withLock { write() }

        private suspend fun write() {
            if (rows.isNotEmpty()) store.save(rows)
            rows.clear()
            last = TimeSource.Monotonic.markNow()
        }
    }

    companion object {
        private const val BATCH = 20
        private val SAVE_AFTER = 10.seconds
    }
}

/** Remembers in a file which songs are being heard, so that a file that crashes the app does so only twice. */
internal class Attempts(private val file: File) {
    private val tries: MutableMap<Long, Int> = try {
        file.readText().split(' ').mapNotNull { part ->
            val (id, count) = part.split(':').map { it.toLongOrNull() ?: return@mapNotNull null }.takeIf { it.size == 2 } ?: return@mapNotNull null
            id to count.toInt()
        }.toMap(HashMap())
    } catch (e: IOException) {
        HashMap()
    }

    /** False if this song should better be left alone. */
    @Synchronized fun begin(song: Long): Boolean {
        val count = tries[song] ?: 0
        if (count >= 2) { end(song); return false }
        tries[song] = count + 1
        write()
        return true
    }

    @Synchronized fun end(song: Long) { tries.remove(song); write() }

    private fun write() {
        try { file.writeText(tries.entries.joinToString(" ") { "${it.key}:${it.value}" }) } catch (e: IOException) { Log.w("nourman", "Cannot note a file: ${e.javaClass.simpleName}") }
    }
}
