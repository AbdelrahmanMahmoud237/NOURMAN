// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

/** Reads a file's technical data and tags with the bundled FFmpeg. Slow: never call on the main thread. */
object MediaProbe {
    init { System.loadLibrary("nourman_player") }

    /** Returns key, value, key, value... with technical keys starting with `~`, or null if there is no audio. */
    @JvmStatic external fun read(fd: Int, name: String): Array<String>?
}
