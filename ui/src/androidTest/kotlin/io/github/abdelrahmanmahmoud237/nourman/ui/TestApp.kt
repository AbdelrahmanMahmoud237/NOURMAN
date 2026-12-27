// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.near.Near
import io.github.abdelrahmanmahmoud237.nourman.player.Ensemble
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackHost
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings

/** The app that these tests run in. It serves the player as NOURMAN does. Without a [library] there is no queue to come back from an earlier test. */
class TestApp : Application(), PlaybackHost {
    @Volatile var library: Library? = null
    var near: Near? = null
        set(value) { field = value; value?.ensemble = ensemble }
    private var ensemble: Ensemble? = null

    override val playerSettings by lazy { PlayerSettings(this) }
    override fun onEnsemble(ensemble: Ensemble?) { this.ensemble = ensemble; near?.ensemble = ensemble }
    override suspend fun findItems(mediaIds: List<String>): List<MediaItem?> =
        library?.songsById(mediaIds.map { it.toLongOrNull() ?: 0 })?.map { it?.toMediaItem() } ?: mediaIds.map { null }
    override suspend fun findMore(mediaIds: List<String>): List<MediaItem> = emptyList()
    override fun loadArtwork(uri: Uri, done: (Bitmap?) -> Unit) = done(null)
    override fun onPlayed(mediaId: String) = Unit
    override fun onHeard(mediaId: String, startedAt: Long, heardMs: Long, counted: Boolean) = Unit
    override fun onLeftAt(mediaId: String, positionMs: Long) = Unit
    override fun onPlayer(player: Player?) = Unit
}
