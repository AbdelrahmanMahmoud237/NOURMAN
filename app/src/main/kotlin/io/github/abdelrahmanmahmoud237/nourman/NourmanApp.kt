// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.work.Configuration
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackHost
import io.github.abdelrahmanmahmoud237.nourman.ui.Covers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Creates what lives as long as the process. Everything here must be cheap: it runs before the first frame. */
class NourmanApp : Application(), LibraryHost, PlaybackHost, Configuration.Provider {
    override val library by lazy { Library(this) }
    val covers by lazy { Covers(this, library::artwork) }
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    /** Starts looking for music, once per process. */
    fun startLibrary() {
        if (started) return
        started = true
        library.start()
        background.launch { covers.trim() }
    }

    /** Songs from the library have their id as media id. Files opened directly have an address. */
    override fun onPlayed(mediaId: String) { mediaId.toLongOrNull()?.let(library::countPlay) }

    override fun loadArtwork(uri: Uri, done: (Bitmap?) -> Unit) {
        val art = Covers.art(uri) ?: return done(null)
        background.launch { done(covers.bitmap(art)) }
    }
}
