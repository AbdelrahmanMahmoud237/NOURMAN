// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.LrcInfo
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics
import io.github.abdelrahmanmahmoud237.nourman.lyrics.LyricsStyle
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface ScanState {
    /** [last] is null until a scan has finished. */
    data class Idle(val last: ScanResult? = null, val failed: Boolean = false) : ScanState
    /** [total] is 0 until the changed files are known. */
    data class Running(val done: Int, val total: Int) : ScanState
}

/** Implemented by the application, so that background work reaches the one library of the process. */
interface LibraryHost { val library: Library }

sealed interface AnalysisState {
    data object Idle : AnalysisState
    /** [byUser] is false while it only uses the time on the charger. */
    data class Running(val byUser: Boolean) : AnalysisState
}

private val Context.listSettings by preferencesDataStore("lists", Storage.startOver)

/** The music on this device: finds it, keeps it up to date and lists it. One per process. */
class Library(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + Storage.handler)
    private val damage = Damage(app)
    private val db by lazy { if (damage.repair()) mutableStartedOver.value = true; LibraryDatabase.open(app) }
    private val scanner by lazy { Scanner(db, AllSources(app)) }
    private val lyrics by lazy { LyricsStore(db) }
    private val lists by lazy { PlaylistStore(db) }
    private val vibeStore by lazy { VibeStore(db) }
    private val styles by lazy { PageStore(db, vibeStore) }
    /** What was heard, and when. */
    val listening by lazy { Listening(db, app.listSettings) }
    private val mutableStartedOver = MutableStateFlow(false)
    /** True if the database was broken and everything in it is gone. */
    val startedOver: StateFlow<Boolean> = mutableStartedOver
    /** Looks at an error that ends the app, to do better at the next start. */
    fun noteCrash(e: Throwable) = damage.note(e)

    /** Pictures the user chose for songs, albums, artists, folders and backgrounds. */
    val pictures = Pictures(File(app.filesDir, "pictures"))
    private val scanning = Mutex()
    private val scans = Requests(3.seconds)
    private var last: ScanResult? = null
    private val mutableScanState = MutableStateFlow<ScanState>(ScanState.Idle())
    val scanState: StateFlow<ScanState> = mutableScanState

    /** Scans now, whenever files change, and in the background from time to time. Call once. */
    fun start() {
        scope.launch {
            makeVibes()
            scans.answer { scan(); planAnalysis() }
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = ask(false)
        }
        app.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, observer)
        ask(false)
        scope.launch(Dispatchers.IO) { ScanWorker.schedule(app) }
    }

    /** For the user, who waits for it. */
    fun requestScan() = ask(true)

    private fun ask(byUser: Boolean) {
        // Shown at once: the scan itself can start a few seconds later.
        mutableScanState.update { if (it is ScanState.Idle) ScanState.Running(0, 0) else it }
        scans.ask(byUser)
    }

    /** Runs one scan, after any scan already running. Returns false if it failed. */
    internal suspend fun scan(): Boolean = scanning.withLock {
        try {
            val result = scanner.scan { done, total -> if (total > 0) mutableScanState.value = ScanState.Running(done, total) }
            last = result
            // Genres and other names are part of the rules of vibes as well.
            if (result.added + result.changed + result.moved > 0) vibeStore.sortAll()
            mutableScanState.value = ScanState.Idle(result)
            true
        } catch (e: CancellationException) {
            mutableScanState.value = ScanState.Idle(last)
            throw e
        } catch (e: Exception) {
            Log.e("nourman", "Scan failed", e)
            damage.note(e)
            mutableScanState.value = ScanState.Idle(last, failed = true)
            false
        }
    }

    // Folders the user picked. Android keeps the list, together with the permission for each.
    fun folders(): List<Uri> = app.contentResolver.persistedUriPermissions
        .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }.map { it.uri }

    fun addFolder(tree: Uri) {
        app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        requestScan()
    }

    /** Stops looking in a folder. Its songs come back with all their data if it is added again. */
    fun removeFolder(tree: Uri) {
        app.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        requestScan()
    }

    val permission get() = MediaStoreSource.permission
    fun hasPermission() = MediaStoreSource.hasPermission(app)

    /** Page by page. [start] is where the list begins to load, if it is not at its top. */
    fun songs(scope: Scope, orders: List<Order<SongSort>>, filter: Filter = Filter(), start: Int = 0): Flow<PagingData<Song>> =
        Pager(PAGES, start.takeIf { it > 0 }) { db.browse().songs(Query.songs(scope, orders, filter).toRoom()) }.flow

    fun groups(kind: GroupKind, orders: List<Order<GroupSort>>, filter: Filter = Filter(), start: Int = 0): Flow<PagingData<Group>> =
        Pager(PAGES, start.takeIf { it > 0 }) { db.browse().groups(Query.groups(kind, orders, filter).toRoom()) }.flow

    /** Pictures of up to [limit] different albums in [scope]. */
    fun covers(scope: Scope, limit: Int = 4): Flow<List<String>> = db.browse().covers(Query.covers(scope, limit).toRoom()).distinctUntilChanged()

    /** The albums with songs in [within], the newest first. */
    fun albums(within: Scope.In): Flow<List<Group>> =
        db.browse().groupsNow(Query.groups(GroupKind.ALBUM, listOf(Order(GroupSort.YEAR, true), Order(GroupSort.NAME)), Filter(), 60, within).toRoom()).distinctUntilChanged()

    /** How many songs of [scope] were heard at least once. */
    fun heard(scope: Scope): Flow<Int> = db.browse().number(Query.heard(scope).toRoom()).distinctUntilChanged()

    fun albumFacts(album: Long): Flow<AlbumFacts> = db.browse().albumFacts(album).distinctUntilChanged()

    /** One group, or null if it has no songs any more. */
    suspend fun group(kind: GroupKind, key: String): Group? = withContext(Dispatchers.IO) {
        db.browse().groupList(Query.groups(kind, emptyList(), Filter(), 1, key = key).toRoom()).firstOrNull()
    }

    /** The first artist of a song, as a group to open. */
    suspend fun artistOf(song: Long): Group? = db.browse().artistsOf(song).firstOrNull()?.let { group(GroupKind.ARTIST, "$it") }

    /** The same songs in the same order as [songs], for playing them. */
    suspend fun songList(scope: Scope, orders: List<Order<SongSort>>, filter: Filter = Filter()): List<Song> =
        withContext(Dispatchers.IO) { db.browse().songList(Query.songs(scope, orders, filter).toRoom()) }

    /** How many songs [rules] find now. */
    suspend fun count(rules: Rules): Int = withContext(Dispatchers.IO) {
        db.browse().ids(Query.songIds(Scope.Smart(0, rules), emptyList(), Filter()).toRoom()).size
    }

    /** Everything that has the words of [text] in its names or lyrics. */
    suspend fun search(text: String): SearchResults = lyrics.search(text)

    /** The lyrics to show, or null if there are none. */
    fun lyrics(songId: Long): Flow<SongLyrics?> = lyrics.of(songId)

    /** Saves the user's version. Empty lyrics hide those of the file, and null goes back to them. Files stay as they are. */
    suspend fun saveLyrics(songId: Long, changed: Lyrics?) = lyrics.save(songId, changed)

    /** The lyrics of a song as the content of an LRC file. */
    suspend fun lyricsFile(songId: Long, content: Lyrics): String =
        Lrc.write(content, db.browse().songList(Query.songs(listOf(songId)).toRoom()).firstOrNull()?.lrcInfo() ?: LrcInfo())

    /** Changes to the general look, and those that song makes on top. */
    fun lyricsLook(): Flow<Map<String, String>> = app.listSettings.data.map { LyricsStyle.decode(it[LYRICS_LOOK]) }.distinctUntilChanged()
    fun lyricsLook(songId: Long): Flow<Map<String, String>> = db.lyrics().look(songId).distinctUntilChanged().map(LyricsStyle::decode)
    suspend fun setLyricsLook(changes: Map<String, String>) { app.listSettings.edit { it[LYRICS_LOOK] = LyricsStyle.encode(changes) } }
    suspend fun setLyricsLook(songId: Long, changes: Map<String, String>) =
        if (changes.isEmpty()) db.lyrics().deleteLook(songId) else db.lyrics().insert(LookRow(songId, LyricsStyle.encode(changes)))

    /** How much later all lyrics are shown, to make up for headphones that play late. */
    val lyricsDelayMs: Flow<Int> = app.listSettings.data.map { it[LYRICS_DELAY] ?: 0 }.distinctUntilChanged()
    suspend fun setLyricsDelay(ms: Int) { app.listSettings.edit { it[LYRICS_DELAY] = ms } }

    private val mutableImportState = MutableStateFlow<ImportState>(ImportState.Idle())
    val importState: StateFlow<ImportState> = mutableImportState
    private var importing: Job? = null

    /** Imported files that need a decision. */
    fun lyricsImports(): Flow<List<ImportedLyrics>> = lyrics.imports()
    fun lyricsImportCount(): Flow<Int> = db.lyrics().importCount()
    suspend fun decideImport(import: Long, songId: Long?) = lyrics.decide(import, songId)
    suspend fun discardImports() = lyrics.discardImports()

    /** Imports single files, or all lyrics files in the folder [tree] and the folders in it. */
    fun importLyrics(files: List<Uri>) = import { files.map { file(it, LyricsStore.name(app.contentResolver, it), "") } }
    fun importLyrics(tree: Uri) = import {
        FolderSource(app.contentResolver, tree).list().filter { AudioFormats.isLyrics(it.name) }.map { file(it.uri, it.name, it.folder) }
    }
    /** What was imported so far stays. */
    fun cancelImport() { importing?.cancel() }

    private fun file(uri: Uri, name: String, folder: String) = LyricsStore.FileText(name, folder) { app.contentResolver.openInputStream(uri) }

    private fun import(list: () -> List<LyricsStore.FileText>) {
        if (importing?.isActive == true) return
        mutableImportState.value = ImportState.Running(0, 0)
        importing = scope.launch(Dispatchers.IO) {
            var end = ImportState.Idle()
            try {
                val files = list()
                end = lyrics.import(files) { mutableImportState.value = ImportState.Running(it, files.size) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // storage providers of other apps can throw anything
                Log.w("nourman", "Import failed: ${e.javaClass.simpleName}")
                end = ImportState.Idle(added = 0)
            } finally {
                mutableImportState.value = end
            }
        }
    }

    /** All playlists and folders, folders first, by name. They form a tree through [Playlist.parentId]. */
    val playlists: Flow<List<Playlist>> get() = lists.all
    /** Makes a list with [songs] in it. [rules] are for smart playlists. Returns the id. */
    suspend fun createPlaylist(name: String, kind: PlaylistKind, parent: Long?, rules: Rules? = null, songs: List<Long> = emptyList()): Long =
        lists.create(name, kind, parent, rules, songs)
    suspend fun renamePlaylist(id: Long, name: String) = lists.rename(id, name)
    suspend fun setRules(id: Long, rules: Rules) = lists.setRules(id, rules)
    suspend fun movePlaylist(id: Long, parent: Long?) = lists.move(id, parent)
    /** Deletes a playlist, or a folder with everything in it. Songs stay. */
    suspend fun deletePlaylist(id: Long) {
        lists.delete(id)
        styles.playlistsDeleted()
        app.listSettings.edit { it.remove(stringPreferencesKey(name(Scope.Playlist(id)))) }
    }
    suspend fun addToPlaylist(id: Long, songs: List<Long>) = lists.add(id, songs)
    /** Takes out entries, named by [Song.entry]. */
    suspend fun removeFromPlaylist(entries: Collection<Long>): RemovedEntries = lists.remove(entries)
    suspend fun putBack(removed: RemovedEntries) = lists.putBack(removed)
    /** Moves an entry to follow the entry [after], or to the beginning. */
    suspend fun moveInPlaylist(entry: Long, after: Long?) = lists.moveEntry(entry, after)
    /** Everything in a playlist or in a folder and the folders in it, in the order it plays. */
    suspend fun playlistSongs(id: Long): List<Song> = withContext(Dispatchers.IO) { lists.songs(id) }

    /** Makes a playlist from an M3U file. Null if the file cannot be read. No playlist is made if none of its songs is here. */
    suspend fun importPlaylist(file: Uri, parent: Long?): ImportedPlaylist? = withContext(Dispatchers.IO) {
        val name = LyricsFiles.name(app, file).substringBeforeLast('.').ifBlank { "M3U" }
        LyricsFiles.readPlaylist(app, file)?.let { lists.read(it, name, parent) }
    }
    /** Writes an M3U file. Returns false if that failed. */
    suspend fun exportPlaylist(id: Long, file: Uri): Boolean = withContext(Dispatchers.IO) { LyricsFiles.write(app, file, lists.write(id)) }

    /** These songs, with gaps where one is gone, in the given order. */
    suspend fun songsById(ids: List<Long>): List<Song?> = withContext(Dispatchers.IO) {
        val found = ids.distinct().chunked(1000).flatMap { db.browse().songList(Query.songs(it).toRoom()) }.associateBy { it.id }
        ids.map(found::get)
    }

    private val twins by lazy { Twins(db) }
    /** These songs with their files, and what another phone recognizes them by. With gaps where one is gone. */
    suspend fun songFiles(ids: List<Long>): List<FiledSong?> = withContext(Dispatchers.IO) { twins.files(ids) }
    /** The songs of another phone in this library, even if their files came from elsewhere. Null for those that are not here. */
    suspend fun findTwins(songs: List<Traits>): List<Long?> = withContext(Dispatchers.IO) { twins.find(songs) }
    /** Whether files with this hash and size are here, under whatever name. */
    suspend fun hasFiles(files: List<Pair<String, Long>>): List<Boolean> = withContext(Dispatchers.IO) { twins.has(files) }

    /** Notes where a long recording was left. 0 forgets it. */
    fun setLeftAt(songId: Long, positionMs: Long) {
        scope.launch { if (positionMs > 0) db.browse().setLeftAt(songId, positionMs) else db.browse().forgetLeftAt(songId) }
    }

    private val analyzer by lazy {
        Analyzer(db, vibeStore, File(app.filesDir, "hearing"), { app.contentResolver.openFileDescriptor(Uri.parse(it), "r") })
    }
    private val analyzing = Mutex()
    private val mutableAnalysisState = MutableStateFlow<AnalysisState>(AnalysisState.Idle)
    val analysisState: StateFlow<AnalysisState> = mutableAnalysisState
    val analysisCount: Flow<AnalysisCount> get() = vibeStore.count()
    internal suspend fun analysisCountNow() = vibeStore.count().first()

    /** Whether songs are heard while the phone charges. */
    val analyzesOnCharger: Flow<Boolean> = app.listSettings.data.map { it[ON_CHARGER] ?: true }.distinctUntilChanged()
    suspend fun setAnalyzesOnCharger(on: Boolean) {
        app.listSettings.edit { it[ON_CHARGER] = on }
        if (on) planAnalysis() else if (analysisState.value != AnalysisState.Running(true)) stopAnalysis()
    }

    /** Hears all songs that are left, beginning with [first], whether the phone charges or not. */
    fun startAnalysis(first: Long? = null) {
        mutableAnalysisState.value = AnalysisState.Running(true) // shown at once: the work begins a moment later
        scope.launch(Dispatchers.IO) { AnalysisWorker.startNow(app, first) }
    }
    /** What was found so far stays. */
    fun stopAnalysis() {
        mutableAnalysisState.value = AnalysisState.Idle
        scope.launch(Dispatchers.IO) { AnalysisWorker.stop(app) }
    }

    private suspend fun planAnalysis() {
        if (analysisState.value == AnalysisState.Idle && analyzesOnCharger.first() && analysisCountNow().left > 0) withContext(Dispatchers.IO) { AnalysisWorker.schedule(app) }
    }

    internal suspend fun analyze(byUser: Boolean, first: Long? = null) = analyzing.withLock {
        mutableAnalysisState.value = AnalysisState.Running(byUser)
        try {
            // On the charger it takes what nobody else needs. Whoever waits for it gets more, but the screen and the music still come first.
            val two = byUser && Runtime.getRuntime().availableProcessors() >= 4
            analyzer.run(if (two) 2 else 1, if (byUser) Process.THREAD_PRIORITY_LESS_FAVORABLE * 5 else Process.THREAD_PRIORITY_BACKGROUND, first)
        } finally {
            mutableAnalysisState.value = AnalysisState.Idle
        }
    }

    val vibes: Flow<List<Vibe>> get() = vibeStore.all
    fun vibesOf(songId: Long): Flow<SongVibes> = vibeStore.of(songId)
    /** Makes a vibe, or changes the one with [id]. */
    suspend fun saveVibe(id: Long?, name: String, rules: Rules): Long = withContext(Dispatchers.IO) { vibeStore.save(id, name, rules) }
    suspend fun deleteVibe(id: Long) = vibeStore.delete(id)
    /** The names of the vibes everybody begins with. */
    val defaultVibes: List<String> get() = app.resources.getStringArray(R.array.default_vibes).toList()
    /** Brings back those that are gone. */
    suspend fun addDefaultVibes() = vibeStore.addDefaults(defaultVibes)
    /** Says that songs belong to a vibe or not. Null leaves it to the rules again. */
    suspend fun chooseVibe(vibe: Long, songIds: Collection<Long>, choice: VibeChoice?) = withContext(Dispatchers.IO) { vibeStore.choose(vibe, songIds, choice) }

    private suspend fun makeVibes() {
        if (app.listSettings.data.first()[VIBES_MADE] == true) return
        addDefaultVibes()
        app.listSettings.edit { it[VIBES_MADE] = true }
    }

    suspend fun exportVibes(): List<PortableVibe> = withContext(Dispatchers.IO) { vibeStore.export() }
    /** Replaces all vibes. What the user said about single songs comes with [importPages]. */
    suspend fun importVibes(vibes: List<PortableVibe>) = withContext(Dispatchers.IO) {
        vibeStore.import(vibes)
        app.listSettings.edit { it[VIBES_MADE] = true }
    }

    fun songCount(): Flow<Int> = db.browse().songCount()
    fun brokenFiles(): Flow<List<BrokenFile>> = db.browse().broken()

    /** Notes how long a song was heard so far. [startedAt] tells the times apart. */
    fun noteHeard(songId: Long, startedAt: Long, heardMs: Long, counted: Boolean) { scope.launch { listening.note(songId, startedAt, heardMs, counted) } }
    /** Notes that the user played from a list. */
    fun notePlayed(from: Scope) { scope.launch { listening.played(from) } }

    /** The lists the user played from, the latest first. Those that are gone or empty are left out. */
    fun recents(limit: Int): Flow<List<Recent>> = combine(listening.recents, lists.all) { scopes, playlists ->
        scopes.asFlow().mapNotNull { recent(it, playlists) }.take(limit).toList()
    }.distinctUntilChanged()

    /** The list with this [Recent.id]. Null if it is gone. */
    suspend fun recent(id: String): Recent? = scopeOf(id)?.let { recent(it, lists.all.first()) }

    private suspend fun recent(scope: Scope, playlists: List<Playlist>): Recent? = when (scope) {
        is Scope.In -> group(scope.kind, scope.key)?.let { Recent(scope, it, null) }
        is Scope.Playlist -> playlists.find { it.id == scope.id }?.let { Recent(it.scope, null, it) }
        else -> Recent(scope, null, null)
    }

    private val mixes by lazy { Mixes(db, listening) }
    /** Songs for the night of [day], as lively as [light] (0 to 1) says, or by chance if that is null. */
    suspend fun tonight(light: Float?, day: Long): Tonight = withContext(Dispatchers.IO) { mixes.tonight(light, day) }
    /** The other lists that were put together for [day]. */
    suspend fun mixes(day: Long): List<Mix> = withContext(Dispatchers.IO) { mixes.of(day) }
    /** Songs that sound like this one, which comes first. Another choice each time. Null if too little is known about it. */
    suspend fun similar(song: Song): Mix? = withContext(Dispatchers.Default) { mixes.similar(song, System.nanoTime() and 0xFFFF) }
    /** Songs to go on with after [heard], which are the last ones in the order in which they were played. */
    suspend fun following(heard: List<Long>): List<Song> = withContext(Dispatchers.Default) { mixes.following(heard, System.nanoTime() and 0xFFFF) }
    /** The albums that were added last. */
    fun newAlbums(limit: Int): Flow<List<Group>> = db.browse().newAlbums(limit).distinctUntilChanged().map { ids -> ids.mapNotNull { group(GroupKind.ALBUM, "$it") } }

    /** The whole history, for a backup. */
    suspend fun exportListens(): List<PortableListens> = withContext(Dispatchers.IO) { listening.export() }
    /** Adds the history of a backup. Songs that are not in the library yet get theirs when a scan finds them. */
    suspend fun importListens(all: List<PortableListens>) = withContext(Dispatchers.IO) { listening.import(all) }

    /** Notes that a song was listened to. */
    fun countPlay(songId: Long) { scope.launch { db.browse().countPlay(songId, System.currentTimeMillis()) } }

    fun details(songId: Long): Flow<SongDetails?> = db.browse().details(songId).distinctUntilChanged()

    suspend fun setFavorite(songIds: Collection<Long>, favorite: Boolean) =
        songIds.chunked(500).forEach { db.browse().setFavorite(it, favorite) }

    /**
     * The file content of a picture, for the [Song.art] or [Group.art] of a list entry. Null if there is none after all.
     * Fails with an [IOException] if it cannot be read now.
     */
    suspend fun artwork(art: String): ByteArray? = withContext(Dispatchers.IO) {
        if (Pictures.isName(art)) return@withContext pictures.file(art)?.readBytes()
        val source = art.substringBefore('-').toLongOrNull()?.let { db.browse().artSource(it) } ?: return@withContext null
        try {
            Artwork.load(app, source)
        } catch (e: RuntimeException) { // storage providers of other apps can throw anything
            throw IOException(e)
        }
    }

    /** What the user changed about single pages. */
    val pages: Flow<Map<Page, PageStyle>> get() = styles.all
    suspend fun setPageLook(page: Page, look: Map<String, String>) = styles.setLook(page, look)
    /** Gives a page a picture from [pictures], or takes it away. A picture of an album is also shown for its songs. */
    suspend fun setPageImage(page: Page, image: String?) = styles.setImage(page, image)
    suspend fun exportPages(): List<PortablePage> = withContext(Dispatchers.IO) { styles.export() }
    /** Pages that are not in the library yet get their style when a scan finds them. */
    suspend fun importPages(pages: List<PortablePage>) = withContext(Dispatchers.IO) { styles.import(pages) }

    /** Orders of lists, columns of the grid, and the general look of lyrics, for a backup. */
    suspend fun exportSettings(): Map<String, String> =
        app.listSettings.data.first().asMap().entries.filterNot { it.key.name.startsWith(OF_PLAYLISTS) || it.key == VIBES_MADE }.associate { it.key.name to it.value.toString() }

    /** Replaces the settings. What does not belong here is left out. */
    suspend fun importSettings(saved: Map<String, String>) {
        app.listSettings.edit { settings ->
            settings.asMap().keys.filterNot { it.name.startsWith(OF_PLAYLISTS) || it == VIBES_MADE }.forEach { settings.remove(it) }
            saved[GRID_COLUMNS.name]?.toIntOrNull()?.let { settings[GRID_COLUMNS] = it.coerceIn(2, 5) }
            saved[LYRICS_DELAY.name]?.toIntOrNull()?.let { settings[LYRICS_DELAY] = it.coerceIn(-5000, 5000) }
            saved[ON_CHARGER.name]?.toBooleanStrictOrNull()?.let { settings[ON_CHARGER] = it }
            saved[Listening.ON.name]?.toBooleanStrictOrNull()?.let { settings[Listening.ON] = it }
            for ((name, value) in saved) {
                val order = (name.startsWith("songs.") || name.startsWith("groups.")) && !name.startsWith(OF_PLAYLISTS)
                if (order || name == LYRICS_LOOK.name) settings[stringPreferencesKey(name)] = value
            }
        }
    }

    /** How many covers stand side by side in the album grid. */
    val gridColumns: Flow<Int> = app.listSettings.data.map { it[GRID_COLUMNS] ?: 3 }.distinctUntilChanged()
    suspend fun setGridColumns(columns: Int) { app.listSettings.edit { it[GRID_COLUMNS] = columns } }

    /** The order the user chose for this kind of list. All albums share one order, all artists another. */
    fun songOrders(scope: Scope): Flow<List<Order<SongSort>>> = if (scope is Scope.Smart || scope is Scope.Mix) flowOf(default(scope)) else orders(name(scope), default(scope), SongSort::valueOf)
    /** A smart playlist keeps its order with its rules instead, and a mix has only one. */
    suspend fun setSongOrders(scope: Scope, orders: List<Order<SongSort>>) { if (scope !is Scope.Smart && scope !is Scope.Mix) save(name(scope), orders) }
    fun groupOrders(kind: GroupKind): Flow<List<Order<GroupSort>>> = orders("groups.$kind", listOf(Order(GroupSort.NAME)), GroupSort::valueOf)
    suspend fun setGroupOrders(kind: GroupKind, orders: List<Order<GroupSort>>) = save("groups.$kind", orders)

    private fun <T> orders(name: String, default: List<Order<T>>, parse: (String) -> T): Flow<List<Order<T>>> =
        app.listSettings.data.map { settings ->
            settings[stringPreferencesKey(name.lowercase(Locale.ROOT))]?.split(',')?.mapNotNull {
                runCatching { Order(parse(it.trimStart('-')), it.startsWith('-')) }.getOrNull()
            }?.ifEmpty { null } ?: default
        }.distinctUntilChanged()

    private suspend fun <T : Enum<T>> save(name: String, orders: List<Order<T>>) {
        app.listSettings.edit { settings ->
            settings[stringPreferencesKey(name.lowercase(Locale.ROOT))] = orders.joinToString(",") { (if (it.descending) "-" else "") + it.by.name }
        }
    }

    private fun name(scope: Scope) = when (scope) {
        Scope.All -> "songs.all"
        Scope.RecentlyAdded -> "songs.recent"
        Scope.RecentlyPlayed -> "songs.recently_played"
        Scope.MostPlayed -> "songs.most_played"
        Scope.Favorites -> "songs.favorites"
        is Scope.In -> "songs.${scope.kind}"
        is Scope.Playlist -> "songs.playlist.${scope.id}"
        is Scope.Smart -> "songs.smart"
        is Scope.Mix -> "songs.mix"
    }

    private fun default(scope: Scope): List<Order<SongSort>> = when (scope) {
        Scope.All, Scope.Favorites -> listOf(Order(SongSort.TITLE))
        Scope.RecentlyAdded -> listOf(Order(SongSort.ADDED, true), Order(SongSort.ALBUM), Order(SongSort.TRACK_NUMBER))
        Scope.RecentlyPlayed -> listOf(Order(SongSort.LAST_PLAYED, true))
        Scope.MostPlayed -> listOf(Order(SongSort.PLAYS, true), Order(SongSort.TITLE))
        is Scope.Playlist, is Scope.Smart -> PlaylistStore.order(scope)
        is Scope.Mix -> listOf(Order(SongSort.POSITION))
        is Scope.In -> when (scope.kind) {
            GroupKind.ALBUM -> listOf(Order(SongSort.TRACK_NUMBER), Order(SongSort.FILE_NAME))
            GroupKind.ARTIST, GroupKind.ALBUM_ARTIST -> listOf(Order(SongSort.YEAR), Order(SongSort.ALBUM), Order(SongSort.TRACK_NUMBER))
            GroupKind.FOLDER -> listOf(Order(SongSort.FILE_NAME), Order(SongSort.TRACK_NUMBER))
            GroupKind.VIBE -> listOf(Order(SongSort.TITLE))
            GroupKind.GENRE, GroupKind.YEAR -> listOf(Order(SongSort.ARTIST), Order(SongSort.ALBUM), Order(SongSort.TRACK_NUMBER))
        }
    }

    private companion object {
        /** Named after ids, which are different on every phone. */
        const val OF_PLAYLISTS = "songs.playlist."
        val GRID_COLUMNS = intPreferencesKey("grid.columns")
        val LYRICS_LOOK = stringPreferencesKey("lyrics.look")
        val ON_CHARGER = booleanPreferencesKey("analysis.charger")
        val VIBES_MADE = booleanPreferencesKey("vibes.made")
        val LYRICS_DELAY = intPreferencesKey("lyrics.delay")
        // A jump over more songs than that loads the new place at once, and not everything on the way.
        val PAGES = PagingConfig(pageSize = 60, prefetchDistance = 60, initialLoadSize = 60, maxSize = 420, jumpThreshold = 300)
    }
}
