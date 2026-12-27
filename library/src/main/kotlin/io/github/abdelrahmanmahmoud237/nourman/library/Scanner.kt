// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import io.github.abdelrahmanmahmoud237.nourman.library.LyricsStore.Companion.isBinary
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.TextFile
import io.github.abdelrahmanmahmoud237.nourman.player.MediaProbe
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.chunked
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

data class ScanResult(val added: Int = 0, val changed: Int = 0, val moved: Int = 0, val removed: Int = 0)

/** Brings the database in line with the files on the device. Only new and changed files are opened. */
internal class Scanner(private val db: LibraryDatabase, private val source: FileSource) {
    private val dao = db.scan()
    private val lyrics = db.lyrics()

    private class Cue(val stamp: String, val sheet: CueSheet, val file: CueSheet.File)
    private class Job(val file: FoundFile, val known: FileRow?, val cue: Cue?, val cover: FoundFile?, val lyrics: FoundFile?)
    private class Reading(val job: Job, val hash: String, val tags: FileTags?, val problem: Problem?, val lyrics: String? = null)

    /** Safe to cancel: finished batches stay, and the next scan continues from there. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun scan(progress: (done: Int, total: Int) -> Unit = { _, _ -> }): ScanResult = withContext(modest) {
        val listed = source.list()
        val covers = findCovers(listed)
        val texts = findLyrics(listed)
        val cues = readCues(listed)
        val known = dao.files().associateBy { it.location }
        val firstScan = known.isEmpty()
        val jobs = ArrayList<Job>()
        val back = ArrayList<FileRow>()
        val reworded = ArrayList<Pair<FileRow, FoundFile?>>()
        for (file in listed) {
            if (!AudioFormats.isAudio(file.name)) continue
            val cover = covers[file.folder]
            val lyrics = texts[key(file)]
            val row = known[file.location]
            val cue = cues[file.location]
            if (row == null || row.size != file.size || row.modified != file.modified || row.cue != cue?.stamp) jobs += Job(file, row, cue, cover, lyrics)
            else {
                val now = row.copy(
                    missing = false, uri = file.uri.toString(), cover = cover?.uri?.toString(), coverModified = cover?.modified ?: 0,
                )
                if (now != row) back += now
                if (row.lyrics != lyrics?.stamp()) reworded += now to lyrics
            }
        }
        val present = listed.mapTo(HashSet()) { it.location }
        val gone = known.values.filter { !it.missing && it.location !in present }.map { it.copy(missing = true) }
        // Before reading new files, so that a moved file finds the row it left behind.
        setFiles(gone + back)
        changeLyrics(reworded)

        val writer = Writer(firstScan)
        progress(0, jobs.size)
        var done = 0
        jobs.asFlow()
            .flatMapMerge(READERS) { job -> flow { emit(read(job)) } }
            .chunked(BATCH)
            .flowOn(modest)
            .collect { batch ->
                dao.batch { batch.forEach { if (it != null) writer.write(it) } }
                done += batch.size
                progress(done, jobs.size)
            }
        val pages = PageStore(db)
        pages.follow(writer.moves)
        if (writer.added + writer.changed + writer.moved > 0) { pages.arrive(); Listening.arrive(db) }
        ScanResult(writer.added, writer.changed, writer.moved, gone.count { it.id !in writer.found })
    }

    private suspend fun setFiles(rows: List<FileRow>) = rows.chunked(500).forEach { part ->
        dao.batch {
            dao.update(part)
            dao.updateAvailable(part.map { it.id })
        }
    }

    /** The best picture of each folder. */
    private fun findCovers(listed: List<FoundFile>): Map<String, FoundFile> =
        listed.filter { AudioFormats.coverRank(it.name) != null }.groupBy { it.folder }
            .mapValues { (_, files) -> files.minBy { AudioFormats.coverRank(it.name)!! } }

    private fun key(file: FoundFile) = file.folder + "/" + file.name.substringBeforeLast('.').lowercase(Locale.ROOT)
    private fun FoundFile.stamp() = "$modified $size $location"

    /** The lyrics file for each music file: `song.lrc`, or else `song.txt`, next to `song.mp3`. */
    private fun findLyrics(listed: List<FoundFile>): Map<String, FoundFile> =
        listed.filter { AudioFormats.isLyrics(it.name) && it.size in 1..LyricsStore.MAX_TEXT }
            .sortedBy { AudioFormats.extension(it.name) }.reversed().associateBy(::key)

    /** The text of a lyrics file, or null if it cannot be read now. */
    private fun readLyrics(file: FoundFile): String? =
        attempt(file) { FileInputStream(it.fileDescriptor).readBytes() }?.let { if (it.isBinary()) "" else TextFile.decode(it) }

    /** Lyrics files came, changed or went, while the music stayed the same. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun changeLyrics(changes: List<Pair<FileRow, FoundFile?>>) = changes.asFlow()
        .flatMapMerge(READERS) { (row, file) -> flow { emit(Triple(row, file, file?.let(::readLyrics))) } }
        .chunked(BATCH)
        .flowOn(modest)
        .collect { batch ->
            // Every transaction makes the lists on screen look again, so there must be few.
            dao.batch {
                for ((row, file, text) in batch) {
                    if (file != null && text == null) continue // the next scan tries again
                    dao.update(row.copy(lyrics = file?.stamp()))
                    dao.tracks(row.id).singleOrNull()?.let { setLyrics(it.id, LyricsSource.FILE to text) }
                }
            }
        }

    private suspend fun setLyrics(song: Long, vararg texts: Pair<LyricsSource, String?>) {
        for ((source, text) in texts) {
            val parsed = text?.let(Lrc::parse)?.takeUnless { it.isEmpty }
            if (parsed == null) lyrics.delete(song, source.ordinal) else lyrics.insert(LyricsRow(song, source.ordinal, text, parsed.sync.ordinal))
        }
        lyrics.index(song)
    }

    /** Finds the audio file each sheet describes. Sheets often name a WAV that was compressed later. */
    // ponytail: every sheet is read on every scan. Cache by size and date if libraries with thousands of sheets get slow.
    private fun readCues(listed: List<FoundFile>): Map<String, Cue> {
        val sheets = listed.filter { AudioFormats.isCue(it.name) && it.size in 1..MAX_CUE }
        if (sheets.isEmpty()) return emptyMap()
        fun base(name: String) = name.substringAfterLast('/').substringAfterLast('\\').lowercase(Locale.ROOT)
        val audio = listed.filter { AudioFormats.isAudio(it.name) }
        val byName = audio.associateBy { it.folder to base(it.name) }
        val byStem = audio.associateBy { it.folder to base(it.name).substringBeforeLast('.') }
        val result = HashMap<String, Cue>()
        for (file in sheets) {
            val bytes = attempt(file) { FileInputStream(it.fileDescriptor).readBytes() } ?: continue
            val sheet = CueSheet.parse(TextFile.decode(bytes)) ?: continue
            for (part in sheet.files) {
                if (!splits(part)) continue
                val name = base(part.name)
                val target = byName[file.folder to name] ?: byStem[file.folder to name.substringBeforeLast('.')] ?: continue
                result.putIfAbsent(target.location, Cue(hex(sha().digest(bytes)), sheet, part))
            }
        }
        return result
    }

    private fun splits(part: CueSheet.File) = part.tracks.size > 1

    /** Returns null if the file cannot be opened right now, so that the next scan tries again. */
    private fun read(job: Job): Reading? = attempt(job.file) { descriptor ->
        val name = job.file.name
        val hash = contentHash(descriptor)
        val first = TagLib.read(descriptor.fd, name)
        var tags = FileTags.of(first)
        if (tags.encrypted) return@attempt Reading(job, hash, tags, Problem.DRM)
        // FFmpeg is slower, so it only helps out where TagLib falls short.
        val understood = tags.durationMs > 0 && tags.codec.isNotEmpty()
        if (!understood || !tags.hasText) {
            val second = MediaProbe.read(descriptor.fd, name)
            if (second == null && !understood) return@attempt Reading(job, hash, null, Problem.UNREADABLE)
            // TagLib trusts the extension. If that led nowhere, its technical data is wrong too.
            tags = FileTags.of(if (understood) first else first?.let(FileTags::textOnly), second)
        }
        if (AudioFormats.isModule(name)) tags = tags.copy(codec = AudioFormats.extension(name))
        Reading(job, hash, tags, null)
    }?.let { if (job.lyrics == null) it else Reading(job, it.hash, it.tags, it.problem, readLyrics(job.lyrics)) }

    private fun <T> attempt(file: FoundFile, block: (ParcelFileDescriptor) -> T): T? = try {
        source.open(file)?.use(block)
    } catch (e: IOException) {
        Log.w("nourman", "Cannot read a file: ${e.javaClass.simpleName}")
        null
    } catch (e: RuntimeException) { // providers throw SecurityException, IllegalStateException and others
        Log.w("nourman", "Cannot open a file: ${e.javaClass.simpleName}")
        null
    }

    /** Saves readings. Remembers ids of artists, albums and genres instead of looking them up per song. */
    private inner class Writer(private val firstScan: Boolean) {
        var added = 0
        var changed = 0
        var moved = 0
        val found = HashSet<Long>()
        /** Where the songs of folders and albums went. */
        val moves = HashMap<Page, MutableSet<Page>>()
        private var artists: MutableMap<String, Long>? = null
        private var albums: MutableMap<String, Long>? = null
        private var genres: MutableMap<String, Long>? = null

        suspend fun write(reading: Reading) {
            val file = reading.job.file
            val old = reading.job.known ?: movedFrom(file, reading.hash)?.also { moved++; found += it.id }
            if (old != null && old.folder != file.folder)
                moves.getOrPut(Page(PageKind.FOLDER, old.folder), ::HashSet) += Page(PageKind.FOLDER, file.folder)
            if (old == null) added++ else if (reading.job.known != null) changed++
            val row = FileRow(
                old?.id ?: 0, file.location, file.uri.toString(), file.name, file.folder, file.size, file.modified, reading.hash,
                reading.job.cue?.stamp, reading.problem,
                // From Android 13 on, apps cannot see pictures next to music, but can ask Android for a song's cover.
                art = when {
                    reading.tags?.picture == true -> HAS_ART
                    reading.job.cover == null && Build.VERSION.SDK_INT >= 33 -> PERHAPS_ART
                    else -> NO_ART
                },
                cover = reading.job.cover?.uri?.toString(), coverModified = reading.job.cover?.modified ?: 0,
                // Without the text the next scan tries again.
                lyrics = reading.job.lyrics?.takeIf { reading.lyrics != null }?.stamp(),
            )
            val id = if (old == null) dao.insert(row) else old.id.also { dao.update(row) }
            if (reading.problem != null || reading.tags == null) return dao.updateAvailable(listOf(id))
            writeTracks(id, reading)
        }

        /** A missing file with the same content. If several fit, the name decides; without a clear answer it is a new file. */
        private suspend fun movedFrom(file: FoundFile, hash: String): FileRow? {
            val lost = dao.lost(hash, file.size)
            return lost.singleOrNull() ?: lost.singleOrNull { it.name == file.name }
        }

        private suspend fun writeTracks(file: Long, reading: Reading) {
            val job = reading.job
            val tags = reading.tags!!
            val sheet = job.cue?.sheet ?: tags.cueSheet?.let(CueSheet::parse)?.takeIf { it.files.size == 1 && splits(it.files[0]) }
            val parts = job.cue?.file?.tracks ?: sheet?.files?.single()?.tracks
            val existing = dao.tracks(file).associateBy { it.segment }.toMutableMap()
            val fallback = job.file.name.substringBeforeLast('.')
            val albumName = tags.album ?: sheet?.album
            val albumArtist = tags.albumArtist ?: sheet?.performer
            val albumId = albumName?.let { album(it, albumArtist?.let(TextKey::of) ?: job.file.folder) }
            val year = tags.year ?: sheet?.date?.take(4)?.toIntOrNull()
            val genreNames = tags.genres.ifEmpty { listOfNotNull(sheet?.genre) }

            suspend fun save(segment: Int, title: String, names: List<String>, number: Int?, startMs: Long, endMs: Long?) {
                val artist = names.joinToString().ifEmpty { null }
                val before = existing.remove(segment)
                if (before?.albumId != null && albumId != null && before.albumId != albumId)
                    moves.getOrPut(Page(PageKind.ALBUM, before.albumId), ::HashSet) += Page(PageKind.ALBUM, albumId)
                val track = TrackRow(
                    id = before?.id ?: 0, fileId = file, segment = segment, startMs = startMs, endMs = endMs,
                    title = title, titleKey = TextKey.of(title), artist = artist, artistKey = artist?.let(TextKey::of).orEmpty(),
                    albumId = albumId, albumArtistId = (albumArtist ?: names.firstOrNull())?.let { artist(it) },
                    track = number, disc = tags.disc, year = year,
                    durationMs = (endMs ?: tags.durationMs) - startMs,
                    codec = tags.codec, lossless = tags.lossless, sampleRate = tags.sampleRate, channels = tags.channels,
                    bits = tags.bits, bitrate = tags.bitrate, available = true,
                    // On the first scan everything is new, so the file dates say more.
                    added = before?.added ?: if (firstScan && job.file.modified > 0) job.file.modified * 1000 else System.currentTimeMillis(),
                    plays = before?.plays ?: 0, lastPlayed = before?.lastPlayed, favorite = before?.favorite ?: false,
                )
                val id = if (before == null) dao.insert(track) else before.id.also {
                    dao.update(track)
                    dao.clearArtists(it)
                    dao.clearGenres(it)
                }
                dao.insertArtists(names.map { TrackArtist(id, artist(it)) })
                dao.insertGenres(genreNames.map { TrackGenre(id, genre(it)) })
                val performers = (names + listOfNotNull(albumArtist)).distinct().joinToString(" ")
                dao.insert(SongText(id, SearchText.index(title), SearchText.index(performers), SearchText.index(albumName.orEmpty())))
                // Lyrics of a file with a whole album in it cannot be told apart.
                val single = parts == null
                if (before != null || single && (reading.lyrics != null || tags.lyrics != null))
                    setLyrics(id, LyricsSource.FILE to reading.lyrics.takeIf { single }, LyricsSource.TAGS to tags.lyrics.takeIf { single })
            }

            if (parts == null) save(0, tags.title ?: fallback, tags.artists, tags.track, 0, null)
            else for (part in parts) save(
                part.number, part.title ?: "$fallback ${part.number}",
                listOfNotNull(part.performer ?: sheet?.performer).ifEmpty { tags.artists }, part.number, part.startMs, part.endMs,
            )
            if (existing.isNotEmpty()) existing.values.map { it.id }.let { ids ->
                dao.deleteTracks(ids)
                dao.deleteTexts(ids)
                lyrics.deleteTexts(ids)
            }
        }

        private suspend fun artist(name: String): Long {
            val ids = artists ?: dao.artistKeys().associateTo(HashMap()) { it.key to it.id }.also { artists = it }
            val key = TextKey.of(name)
            return ids[key] ?: dao.insert(ArtistRow(name = name, key = key)).also { ids[key] = it }
        }

        private suspend fun genre(name: String): Long {
            val ids = genres ?: dao.genreKeys().associateTo(HashMap()) { it.key to it.id }.also { genres = it }
            val key = TextKey.of(name)
            return ids[key] ?: dao.insert(GenreRow(name = name, key = key)).also { ids[key] = it }
        }

        private suspend fun album(name: String, owner: String): Long {
            val ids = albums ?: dao.albumKeys().associateTo(HashMap()) { it.key to it.id }.also { albums = it }
            val nameKey = TextKey.of(name)
            val key = "$nameKey\n$owner"
            return ids[key] ?: dao.insert(AlbumRow(name = name, nameKey = nameKey, key = key)).also { ids[key] = it }
        }
    }

    companion object {
        private const val BATCH = 100
        private const val MAX_CUE = 512 * 1024L
        private const val CHUNK = 16 * 1024
        private val READERS = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        /**
         * Threads that step back while the screen or a search needs the processor. One step below what Android calls
         * "background", because that would keep the first scan on the slow cores even when nothing else runs.
         */
        private val modest = ThreadPoolExecutor(READERS + 1, READERS + 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { work ->
            Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND - 1); work.run() }, "nourman-scan").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()

        private fun sha() = MessageDigest.getInstance("SHA-256")
        private fun hex(bytes: ByteArray) = bytes.take(16).joinToString("") { "%02x".format(Locale.ROOT, it) }

        /** Hashes three samples from inside the file: enough to recognize a moved file without reading all of it. */
        internal fun contentHash(descriptor: ParcelFileDescriptor): String {
            val channel = FileInputStream(descriptor.fileDescriptor).channel // closed with the descriptor
            val size = channel.size()
            val digest = sha()
            val buffer = ByteBuffer.allocate(CHUNK)
            for (quarter in 1..3) {
                buffer.clear()
                channel.read(buffer, (size * quarter / 4 - CHUNK / 2).coerceAtLeast(0))
                buffer.flip()
                digest.update(buffer)
            }
            return hex(digest.digest())
        }
    }
}
