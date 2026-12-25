// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What was queued when the last player ended, for those who show it while none runs. */
class LastQueue private constructor(val mediaIds: List<String>, val index: Int, val positionMs: Long) {
    companion object {
        suspend fun read(context: Context): LastQueue? =
            QueueStore.last(context)?.let { LastQueue(it.mediaIds, it.index.coerceIn(it.mediaIds.indices), it.positionMs) }
    }
}

/**
 * Writes down the queue and where it was, and brings both back when the player starts again. The queue goes into [file]
 * when it changes. The place goes into a small file next to it, because it changes all the time.
 */
@OptIn(UnstableApi::class)
internal class QueueStore(
    private val file: File, private val player: MpvPlayer, private val scope: CoroutineScope, private val find: suspend (List<String>) -> List<MediaItem?>,
) : Player.Listener {
    class Saved(val items: List<MediaItem>, val order: IntArray?, val index: Int, val positionMs: Long, val repeat: RepeatMode)

    private val placeFile = File(file.path + ".place")
    private var changes: Job? = null
    private var ticks: Job? = null
    /** Tells which place belongs to which queue. */
    private var stamp = System.currentTimeMillis()

    /** The queue from the last time, or null. Songs that are gone are left out. */
    val saved: Deferred<Saved?> = scope.async {
        try {
            withContext(files) { read(file, placeFile) }?.let { raw ->
                // A controller sends only the request. The player itself needs the address in the item.
                complete(raw, find(raw.mediaIds).map { it?.buildUpon()?.setUri(it.requestMetadata.mediaUri)?.build() })
            }
        } catch (e: Exception) { // a damaged file must not keep the player from starting
            Log.w("nourman", "The last queue cannot be read: ${e.javaClass.simpleName}")
            null
        }
    }

    init {
        scope.launch {
            saved.await()?.let { player.restore(it.items, it.order, it.index, it.positionMs, it.repeat) }
            player.addListener(this@QueueStore)
            // Something may have been queued while the old queue was read.
            if (player.mediaItemCount > 0) saveQueueSoon()
        }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) saveQueueSoon()
    }
    override fun onRepeatModeChanged(repeatMode: Int) = saveQueueSoon()
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = savePlace()
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) savePlace()
    }
    override fun onIsPlayingChanged(isPlaying: Boolean) {
        ticks?.cancel()
        if (!isPlaying) return savePlace()
        ticks = scope.launch { while (true) { delay(TICK_MS); savePlace() } }
    }

    private fun saveQueueSoon() {
        changes?.cancel()
        changes = scope.launch { delay(500); saveQueue() }
    }

    private fun saveQueue() {
        changes = null
        val now = player.snapshot()
        val id = ++stamp
        writer.execute { write(file) { out -> encode(out, id, now) } }
        savePlace()
    }

    private fun savePlace() {
        if (changes != null) return // it is written with the queue
        val id = stamp
        val (index, position) = player.place()
        writer.execute { write(placeFile) { it.writeLong(id); it.writeInt(index); it.writeLong(position) } }
    }

    fun close() {
        player.removeListener(this)
        if (changes != null) { changes?.cancel(); saveQueue() } else if (saved.isCompleted) savePlace()
    }

    /** What the files say, before anybody looked for the songs. */
    class Raw(val mediaIds: List<String>, val order: IntArray?, val index: Int, val positionMs: Long, val repeat: RepeatMode)

    companion object {
        private const val VERSION = 1
        /** One for the whole process, so that a new player only reads after the last one has written. */
        private val writer = Executors.newSingleThreadExecutor()
        private val files = writer.asCoroutineDispatcher()
        private const val TICK_MS = 10_000L

        fun file(context: Context) = File(context.noBackupFilesDir, "queue")
        suspend fun last(context: Context): Raw? = file(context).let { file ->
            try { withContext(files) { read(file, File(file.path + ".place")) } } catch (e: Exception) { null } // damaged
        }

        private fun write(file: File, content: (DataOutputStream) -> Unit) {
            val target = AtomicFile(file)
            val bytes = ByteArrayOutputStream().also { DataOutputStream(it).use(content) }.toByteArray()
            val out = try { target.startWrite() } catch (e: IOException) { return Unit.also { Log.w("nourman", "The queue cannot be saved") } }
            try { out.write(bytes); target.finishWrite(out) } catch (e: IOException) { target.failWrite(out) }
        }

        internal fun encode(out: DataOutputStream, stamp: Long, queue: MpvPlayer.Snapshot) = with(out) {
            writeInt(VERSION)
            writeLong(stamp)
            writeInt(queue.repeat.ordinal)
            writeInt(queue.index)
            writeLong(queue.positionMs)
            writeInt(queue.mediaIds.size)
            queue.mediaIds.forEach(::writeUTF)
            writeBoolean(queue.order != null)
            queue.order?.forEach(::writeInt)
        }

        internal fun read(file: File, placeFile: File): Raw? {
            if (!file.exists()) return null
            return DataInputStream(ByteArrayInputStream(AtomicFile(file).readFully())).use { input ->
                if (input.readInt() != VERSION) return null
                val stamp = input.readLong()
                val repeat = RepeatMode.entries[input.readInt()]
                var index = input.readInt()
                var position = input.readLong()
                val ids = List(input.readInt()) { input.readUTF() }
                val order = if (input.readBoolean()) IntArray(ids.size) { input.readInt() } else null
                try {
                    DataInputStream(ByteArrayInputStream(AtomicFile(placeFile).readFully())).use {
                        if (it.readLong() == stamp) { index = it.readInt(); position = it.readLong() }
                    }
                } catch (_: IOException) { } // the place saved with the queue will do
                if (ids.isEmpty()) null else Raw(ids, order, index, position, repeat)
            }
        }

        /** Leaves out what was not found. If that is the current song, the next one there waits at its beginning. */
        internal fun complete(raw: Raw, found: List<MediaItem?>): Saved? {
            val items = found.filterNotNull().ifEmpty { return null }
            val places = IntArray(found.size)
            var next = 0
            found.forEachIndexed { i, item -> places[i] = if (item == null) -1 else next++ }
            val there = found.getOrNull(raw.index) != null
            val index = found.take(raw.index.coerceAtLeast(0)).count { it != null }.coerceAtMost(items.lastIndex)
            return Saved(
                items, raw.order?.map { places[it] }?.filter { it >= 0 }?.toIntArray(), index, if (there) raw.positionMs else 0, raw.repeat,
            )
        }
    }
}
