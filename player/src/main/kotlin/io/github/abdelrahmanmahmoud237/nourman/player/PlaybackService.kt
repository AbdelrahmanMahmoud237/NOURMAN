// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.io.FileNotFoundException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Implemented by the application to learn what was listened to. */
interface PlaybackHost {
    /** Called once per playing, on the main thread, when half the song or four minutes were heard. */
    fun onPlayed(mediaId: String)

    /**
     * Called on the main thread with how long a song was heard so far, about once a minute and when it stops. [startedAt] is when that began
     * and stays the same meanwhile. [counted] is true once it was enough for [onPlayed].
     */
    fun onHeard(mediaId: String, startedAt: Long, heardMs: Long, counted: Boolean)

    /** Loads the picture behind an artwork address for the notification and lock screen. May answer on any thread. */
    fun loadArtwork(uri: Uri, done: (Bitmap?) -> Unit)

    val playerSettings: PlayerSettings

    /** Called on the main thread when a long recording was left at a position, or with 0 when it was heard to the end. */
    fun onLeftAt(mediaId: String, positionMs: Long)

    /** Looks up the songs of a saved queue, null for those that are gone. */
    suspend fun findItems(mediaIds: List<String>): List<MediaItem?>

    /** Songs to go on with after those of the queue, of which these are the last. */
    suspend fun findMore(mediaIds: List<String>): List<MediaItem>

    /**
     * Called on the main thread with the player when one starts, and with null before it ends. Its queue is still empty then. While this phone
     * follows another one, that is a different player.
     */
    fun onPlayer(player: Player?)

    /** Called on the main thread when other phones can play together with this one, and with null when that ends. */
    fun onEnsemble(ensemble: Ensemble?) = Unit
}

/** Where a song lies now. On the control thread of an engine: a busy database must not hold up the music. */
internal fun PlaybackHost.relocate(mediaId: String): Uri? = runBlocking { withTimeoutOrNull(1000) { findItems(listOf(mediaId)) } }?.firstOrNull()
    ?.let { it.requestMetadata.mediaUri ?: it.localConfiguration?.uri }

/** Items from outside of the player name their file only in the request. The player needs it as the address. */
internal fun MediaItem.addressed(): MediaItem? = requestMetadata.mediaUri?.let { buildUpon().setUri(it).build() }

/** Lets the application supply artwork, because only it can read pictures inside music files. */
@OptIn(UnstableApi::class)
private class HostBitmapLoader(private val host: PlaybackHost) : BitmapLoader {
    override fun supportsMimeType(mimeType: String) = mimeType.startsWith("image/")
    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        BitmapFactory.decodeByteArray(data, 0, data.size)?.let { Futures.immediateFuture(it) }
            ?: Futures.immediateFailedFuture(IllegalArgumentException("Not a picture"))
    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        host.loadArtwork(uri) { if (it != null) future.set(it) else future.setException(FileNotFoundException("No artwork")) }
        return future
    }
}

/** Owns the player and publishes it to the system: notification, lock screen, Bluetooth and headsets. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = MainScope()
    private var store: QueueStore? = null
    private var counter: PlayCounter? = null
    private var ensemble: PlayerEnsemble? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = MpvPlayer(this)
        // Added before the session listens, so that the session already knows whether to publish the new queue.
        player.addListener(object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                val session = session ?: return
                val system = session.mediaNotificationControllerInfo ?: return
                session.setAvailableCommands(system, ConnectionResult.DEFAULT_SESSION_COMMANDS, systemCommands(timeline.windowCount))
            }
        })
        val builder = MediaSession.Builder(this, player).setCallback(Callback())
        (application as? PlaybackHost)?.let {
            counter = PlayCounter(player, it).also(player::addListener)
            builder.setBitmapLoader(CacheBitmapLoader(HostBitmapLoader(it)))
            connect(player, it)
        }
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.putExtra(EXTRA_OPEN_PLAYER, true)
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        session = builder.build()
    }

    @OptIn(UnstableApi::class)
    private fun connect(player: MpvPlayer, host: PlaybackHost) {
        val settings = host.playerSettings
        player.onRemember = host::onLeftAt
        val ensemble = PlayerEnsemble(this, player, host, scope) { shown -> session?.player = shown; host.onPlayer(shown) }.also { ensemble = it }
        player.onSlept = { settings.setSleep(null); ensemble.sleep() }
        player.onParameters = { speed, pitch ->
            settings.update { it.copy(speed = speed.coerceIn(Sound.SPEEDS), pitch = pitch.coerceIn(Sound.PITCHES)) }
        }
        scope.launch { settings.sound.filterNotNull().collect { player.apply(it); ensemble.apply(it) } }
        scope.launch { settings.sleep.collect { player.sleep = it } }
        val going = KeepGoing(player, scope, host::findMore).also(player::addListener)
        // Who wants silence after this song does not need more of them.
        scope.launch { combine(settings.sound.filterNotNull(), settings.sleep) { sound, sleep -> sound.keepGoing && sleep != Sleep.AfterThisSong }.collect { going.on = it } }
        store = QueueStore(QueueStore.file(this), player, scope, host::findItems)
        host.onPlayer(player)
        host.onEnsemble(ensemble)
    }

    companion object {
        /** Set on the launch intent when the user tapped the notification. */
        const val EXTRA_OPEN_PLAYER = "io.github.abdelrahmanmahmoud237.nourman.OPEN_PLAYER"

        /** Longer queues are not shown on cars and watches. */
        const val MAX_SHARED_QUEUE = 200

        /**
         * What the notification, and through it the system, may use. Media3 copies the whole queue to the system on the main thread at
         * every change, which froze the screen for a second with 10,000 songs. Without the timeline it leaves that out.
         */
        @OptIn(UnstableApi::class)
        private fun systemCommands(queued: Int): Player.Commands = ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
            .removeIf(Player.COMMAND_GET_TIMELINE, queued > MAX_SHARED_QUEUE).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        (application as? PlaybackHost)?.onEnsemble(null)
        ensemble?.close()
        (application as? PlaybackHost)?.onPlayer(null)
        store?.close()
        counter?.close()
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    private inner class Callback : MediaSession.Callback {
        @OptIn(UnstableApi::class)
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): ConnectionResult =
            if (!session.isMediaNotificationController(controller)) super.onConnect(session, controller)
            else ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailablePlayerCommands(systemCommands(session.player.mediaItemCount)).build()

        /** A headset button or the system wants to go on with what played last, perhaps days ago. */
        @OptIn(UnstableApi::class)
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            scope.launch {
                val saved = store?.saved?.await()
                if (saved == null) future.setException(FileNotFoundException("Nothing was played"))
                else future.set(MediaSession.MediaItemsWithStartPosition(saved.items, saved.index, saved.positionMs))
            }
            return future
        }

        /** Controllers send only an item's request URI. Other apps may control playback but not open files. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            if (controller.packageName != packageName)
                return Futures.immediateFailedFuture(SecurityException("Only NOURMAN can open files"))
            return Futures.immediateFuture(mediaItems.mapNotNull(MediaItem::addressed))
        }
    }
}
