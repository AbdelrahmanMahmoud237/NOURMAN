// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import android.app.Application
import androidx.work.Configuration
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackHost

/** Creates what lives as long as the process. Everything here must be cheap: it runs before the first frame. */
class NourmanApp : Application(), LibraryHost, PlaybackHost, Configuration.Provider {
    override val library by lazy { Library(this) }
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    private var started = false

    /** Starts looking for music, once per process. */
    fun startLibrary() {
        if (!started) library.start()
        started = true
    }

    /** Songs from the library have their id as media id. Files opened directly have an address. */
    override fun onPlayed(mediaId: String) { mediaId.toLongOrNull()?.let(library::countPlay) }
}
