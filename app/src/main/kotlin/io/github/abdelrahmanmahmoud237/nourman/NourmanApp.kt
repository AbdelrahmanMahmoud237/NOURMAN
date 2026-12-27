// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.work.Configuration
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import io.github.abdelrahmanmahmoud237.nourman.library.ScanState
import io.github.abdelrahmanmahmoud237.nourman.near.BluetoothRadio
import io.github.abdelrahmanmahmoud237.nourman.near.LastPhone
import io.github.abdelrahmanmahmoud237.nourman.near.MusicShelf
import io.github.abdelrahmanmahmoud237.nourman.near.Near
import io.github.abdelrahmanmahmoud237.nourman.near.NearHost
import io.github.abdelrahmanmahmoud237.nourman.near.NearService
import io.github.abdelrahmanmahmoud237.nourman.player.Ensemble
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackHost
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import io.github.abdelrahmanmahmoud237.nourman.ui.Appearance
import io.github.abdelrahmanmahmoud237.nourman.ui.AppearanceHost
import io.github.abdelrahmanmahmoud237.nourman.ui.Backup
import io.github.abdelrahmanmahmoud237.nourman.ui.Covers
import io.github.abdelrahmanmahmoud237.nourman.ui.NearMusic
import io.github.abdelrahmanmahmoud237.nourman.ui.WidgetHost
import io.github.abdelrahmanmahmoud237.nourman.ui.Widgets
import io.github.abdelrahmanmahmoud237.nourman.ui.toMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Creates what lives as long as the process. Everything here must be cheap: it runs before the first frame. */
class NourmanApp : Application(), LibraryHost, AppearanceHost, PlaybackHost, WidgetHost, NearHost, Configuration.Provider {
    override val library by lazy { Library(this) }
    val covers by lazy { Covers(this, library::artwork) }
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default + Storage.handler)
    private var started = false

    override fun onCreate() {
        super.onCreate()
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e -> library.noteCrash(e); system?.uncaughtException(thread, e) }
        // The first screen needs both. Reading the settings and opening the database at the same time makes it appear sooner.
        appearance
        background.launch { library.pages.first() }
    }

    /** Starts looking for music, once per process. */
    fun startLibrary() {
        if (started) return
        started = true
        library.start()
        background.launch { covers.trim(); appearance.clean() }
        background.launch { library.scanState.collect { if (it is ScanState.Idle) covers.retry() } }
        widgets.start()
    }

    /** Songs from the library have their id as media id. Files opened directly have an address. */
    override fun onPlayed(mediaId: String) { mediaId.toLongOrNull()?.let(library::countPlay) }

    override fun onHeard(mediaId: String, startedAt: Long, heardMs: Long, counted: Boolean) {
        mediaId.toLongOrNull()?.let { library.noteHeard(it, startedAt, heardMs, counted) }
    }

    override val playerSettings by lazy { PlayerSettings(this) }
    override val appearance by lazy { Appearance(this, library) }
    override val widgets by lazy { Widgets(this, library, covers, appearance) }
    override fun onPlayer(player: Player?) = widgets.setPlayer(player)
    override val near by lazy {
        val main = CoroutineScope(SupervisorJob() + Dispatchers.Main + Storage.handler)
        Near(BluetoothRadio(this), NearMusic(this, library), MusicShelf(this), LastPhone(this, background), main, Dispatchers.IO, SystemClock::elapsedRealtimeNanos, { NearService.start(this) })
    }
    override fun onEnsemble(ensemble: Ensemble?) { near.ensemble = ensemble }
    val backup by lazy { Backup(this, library, playerSettings, appearance) }

    override fun onLeftAt(mediaId: String, positionMs: Long) { mediaId.toLongOrNull()?.let { library.setLeftAt(it, positionMs) } }

    /** Files that were opened directly cannot be found again: the permission to read them ends with the app. */
    override suspend fun findItems(mediaIds: List<String>): List<MediaItem?> {
        val ids = mediaIds.map { it.toLongOrNull() ?: 0 }
        return withContext(Dispatchers.Default) { library.songsById(ids).map { it?.toMediaItem() } }
    }

    override suspend fun findMore(mediaIds: List<String>): List<MediaItem> =
        withContext(Dispatchers.Default) { library.following(mediaIds.mapNotNull(String::toLongOrNull)).map { it.toMediaItem() } }

    override fun loadArtwork(uri: Uri, done: (Bitmap?) -> Unit) {
        val art = Covers.art(uri) ?: return done(null)
        background.launch { done(covers.bitmap(art)) }
    }
}
