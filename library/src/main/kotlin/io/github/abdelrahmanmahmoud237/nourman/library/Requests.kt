// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import kotlin.time.Duration
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Work that many ask for at once: one run is the answer to all who asked before it began. Copying an album sends hundreds of messages,
 * so after a run there is a [pause], unless somebody waits for the next one.
 */
internal class Requests(private val pause: Duration) {
    private val all = Channel<Unit>(Channel.CONFLATED)
    private val urgent = Channel<Unit>(Channel.CONFLATED)

    fun ask(isUrgent: Boolean) {
        if (isUrgent) urgent.trySend(Unit)
        all.trySend(Unit)
    }

    suspend fun answer(work: suspend () -> Unit): Nothing {
        while (true) {
            all.receive()
            urgent.tryReceive()
            work()
            withTimeoutOrNull(pause) { urgent.receive() }
        }
    }
}
