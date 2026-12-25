// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import java.io.IOException
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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

private val Context.listSettings by preferencesDataStore("lists")

/** The music on this device: finds it, keeps it up to date and lists it. One per process. */
class Library(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db by lazy { LibraryDatabase.open(app) }
    private val scanner by lazy { Scanner(db, AllSources(app)) }
    private val scanning = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private var last: ScanResult? = null
    private val mutableScanState = MutableStateFlow<ScanState>(ScanState.Idle())
    val scanState: StateFlow<ScanState> = mutableScanState

    /** Scans now, whenever files change, and in the background from time to time. Call once. */
    fun start() {
        scope.launch {
            for (request in requests) {
                scan()
                // Copying an album sends hundreds of change messages. One more scan at the end covers them.
                delay(3.seconds)
            }
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { requestScan() }
        }
        app.contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, observer)
        requestScan()
        scope.launch(Dispatchers.IO) { ScanWorker.schedule(app) }
    }

    fun requestScan() {
        // Shown at once: the scan itself can start a few seconds later.
        mutableScanState.update { if (it is ScanState.Idle) ScanState.Running(0, 0) else it }
        requests.trySend(Unit)
    }

    /** Runs one scan, after any scan already running. Returns false if it failed. */
    internal suspend fun scan(): Boolean = scanning.withLock {
        try {
            val result = scanner.scan { done, total -> if (total > 0) mutableScanState.value = ScanState.Running(done, total) }
            last = result
            mutableScanState.value = ScanState.Idle(result)
            true
        } catch (e: CancellationException) {
            mutableScanState.value = ScanState.Idle(last)
            throw e
        } catch (e: Exception) {
            Log.e("nourman", "Scan failed", e)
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

    fun songs(scope: Scope, orders: List<Order<SongSort>>, filter: Filter = Filter()): Flow<PagingData<Song>> =
        Pager(PAGES) { db.browse().songs(Query.songs(scope, orders, filter).toRoom()) }.flow

    fun groups(kind: GroupKind, orders: List<Order<GroupSort>>, filter: Filter = Filter()): Flow<PagingData<Group>> =
        Pager(PAGES) { db.browse().groups(Query.groups(kind, orders, filter).toRoom()) }.flow

    /** The same songs in the same order as [songs], for playing them. */
    suspend fun songList(scope: Scope, orders: List<Order<SongSort>>, filter: Filter = Filter()): List<Song> =
        withContext(Dispatchers.IO) { db.browse().songList(Query.songs(scope, orders, filter).toRoom()) }

    fun songCount(): Flow<Int> = db.browse().songCount()
    fun brokenFiles(): Flow<List<BrokenFile>> = db.browse().broken()

    /** Notes that a song was listened to. */
    fun countPlay(songId: Long) { scope.launch { db.browse().countPlay(songId, System.currentTimeMillis()) } }

    fun details(songId: Long): Flow<SongDetails?> = db.browse().details(songId).distinctUntilChanged()

    suspend fun setFavorite(songIds: Collection<Long>, favorite: Boolean) =
        songIds.chunked(500).forEach { db.browse().setFavorite(it, favorite) }

    /** The file content of a picture, for the [Song.art] or [Group.art] of a list entry. Null if there is none after all. */
    suspend fun artwork(art: String): ByteArray? = withContext(Dispatchers.IO) {
        val source = art.substringBefore('-').toLongOrNull()?.let { db.browse().artSource(it) } ?: return@withContext null
        try {
            Artwork.load(app, source)
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) { // storage providers of other apps can throw anything
            null
        }
    }

    /** How many covers stand side by side in the album grid. */
    val gridColumns: Flow<Int> = app.listSettings.data.map { it[GRID_COLUMNS] ?: 3 }.distinctUntilChanged()
    suspend fun setGridColumns(columns: Int) { app.listSettings.edit { it[GRID_COLUMNS] = columns } }

    /** The order the user chose for this kind of list. All albums share one order, all artists another. */
    fun songOrders(scope: Scope): Flow<List<Order<SongSort>>> = orders(name(scope), default(scope), SongSort::valueOf)
    suspend fun setSongOrders(scope: Scope, orders: List<Order<SongSort>>) = save(name(scope), orders)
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
        Scope.MostPlayed -> "songs.most_played"
        Scope.Favorites -> "songs.favorites"
        is Scope.In -> "songs.${scope.kind}"
    }

    private fun default(scope: Scope): List<Order<SongSort>> = when (scope) {
        Scope.All, Scope.Favorites -> listOf(Order(SongSort.TITLE))
        Scope.RecentlyAdded -> listOf(Order(SongSort.ADDED, true), Order(SongSort.ALBUM), Order(SongSort.TRACK_NUMBER))
        Scope.MostPlayed -> listOf(Order(SongSort.PLAYS, true), Order(SongSort.TITLE))
        is Scope.In -> when (scope.kind) {
            GroupKind.ALBUM -> listOf(Order(SongSort.TRACK_NUMBER), Order(SongSort.FILE_NAME))
            GroupKind.ARTIST, GroupKind.ALBUM_ARTIST -> listOf(Order(SongSort.YEAR), Order(SongSort.ALBUM), Order(SongSort.TRACK_NUMBER))
            GroupKind.FOLDER -> listOf(Order(SongSort.FILE_NAME), Order(SongSort.TRACK_NUMBER))
            GroupKind.GENRE, GroupKind.YEAR -> listOf(Order(SongSort.ARTIST), Order(SongSort.ALBUM), Order(SongSort.TRACK_NUMBER))
        }
    }

    private companion object {
        val GRID_COLUMNS = intPreferencesKey("grid.columns")
        val PAGES = PagingConfig(pageSize = 60, prefetchDistance = 60, initialLoadSize = 60, maxSize = 420)
    }
}
