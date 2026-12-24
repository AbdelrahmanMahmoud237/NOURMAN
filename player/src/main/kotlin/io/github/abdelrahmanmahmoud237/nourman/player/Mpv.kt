// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

/** Raw libmpv calls. A handle must not be used after [destroy]. */
internal object Mpv {
    /** Returns an owned file descriptor for a source id, or -1. Called on an mpv thread. */
    fun interface Opener { fun open(id: Long): Int }

    interface Sink {
        fun onEvent(event: Int, entryId: Long, reason: Int, error: Int)
        fun onProperty(name: String, value: String?)
    }

    const val EVENT_SHUTDOWN = 1
    const val EVENT_START_FILE = 6
    const val EVENT_END_FILE = 7
    const val EVENT_FILE_LOADED = 8
    const val EVENT_IDLE = 11
    const val EVENT_PLAYBACK_RESTART = 21
    const val END_EOF = 0
    const val END_ERROR = 4

    init { System.loadLibrary("nourman_player") }

    @JvmStatic external fun create(opener: Opener): Long
    @JvmStatic external fun setOption(handle: Long, name: String, value: String): Int
    @JvmStatic external fun initialize(handle: Long): Int
    @JvmStatic external fun destroy(handle: Long)
    @JvmStatic external fun command(handle: Long, args: Array<String>): Long
    @JvmStatic external fun setProperty(handle: Long, name: String, value: String): Int
    @JvmStatic external fun getProperty(handle: Long, name: String): String?
    @JvmStatic external fun observe(handle: Long, name: String): Int
    @JvmStatic external fun poll(handle: Long, timeoutSeconds: Double, sink: Sink)
    @JvmStatic external fun errorString(error: Int): String
}
