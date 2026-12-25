// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.io.FileNotFoundException

/** Implemented by the application to learn what was listened to. */
interface PlaybackHost {
    /** Called once per playing, on the main thread, when half the song or four minutes were heard. */
    fun onPlayed(mediaId: String)

    /** Loads the picture behind an artwork address for the notification and lock screen. May answer on any thread. */
    fun loadArtwork(uri: Uri, done: (Bitmap?) -> Unit)
}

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

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = MpvPlayer(this)
        val builder = MediaSession.Builder(this, player).setCallback(Callback())
        (application as? PlaybackHost)?.let {
            player.addListener(PlayCounter(player, it))
            builder.setBitmapLoader(CacheBitmapLoader(HostBitmapLoader(it)))
        }
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.putExtra(EXTRA_OPEN_PLAYER, true)
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        session = builder.build()
    }

    companion object {
        /** Set on the launch intent when the user tapped the notification. */
        const val EXTRA_OPEN_PLAYER = "io.github.abdelrahmanmahmoud237.nourman.OPEN_PLAYER"
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    private inner class Callback : MediaSession.Callback {
        /** Controllers send only an item's request URI. Other apps may control playback but not open files. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            if (controller.packageName != packageName)
                return Futures.immediateFailedFuture(SecurityException("Only NOURMAN can open files"))
            return Futures.immediateFuture(
                mediaItems.mapNotNull { item ->
                    item.requestMetadata.mediaUri?.let { item.buildUpon().setUri(it).build() }
                },
            )
        }
    }
}
