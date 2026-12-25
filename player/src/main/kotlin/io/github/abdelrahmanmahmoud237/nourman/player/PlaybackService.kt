// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.app.PendingIntent
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Implemented by the application to learn what was listened to. */
interface PlaybackHost {
    /** Called once per playing, on the main thread, when half the song or four minutes were heard. */
    fun onPlayed(mediaId: String)
}

/** Owns the player and publishes it to the system: notification, lock screen, Bluetooth and headsets. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = MpvPlayer(this)
        (application as? PlaybackHost)?.let { player.addListener(PlayCounter(player, it)) }
        val builder = MediaSession.Builder(this, player).setCallback(Callback())
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        session = builder.build()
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
