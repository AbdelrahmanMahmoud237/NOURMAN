// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import io.github.abdelrahmanmahmoud237.nourman.player.Upcoming
import kotlin.random.Random
import org.junit.After

/** Two whole phones next to each other. Only the radio, the files and the players are made up. */
internal abstract class TwoPhones {
    protected val street = Street()
    protected val a = street.phone("A")
    protected val b = street.phone("B", clockAheadNs = 3_600_000_000_000)
    @After fun close() = street.close()

    protected fun tune(id: Long, name: String, size: Int = 50_000) = Tune(id, name, Random(name.hashCode()).nextBytes(size))
    protected fun Tune.upcoming(key: Long) = Upcoming(key, id.toString(), title, "Artist", "Album", 200_000)

    protected fun link() {
        b.on { b.near.open() }
        a.on { a.near.open(); a.near.call(Phone("B", "B")) }
        a.await("the connection") { peer == "B" }
        b.await("the connection") { peer == "A" }
    }

    protected fun together() {
        a.on { a.near.invite() }
        b.await("the question") { question is Question.Join }
        b.on { b.near.answer(true) }
        a.await("yes") { together?.leads == true }
        b.await("following") { together?.leads == false }
    }

    protected fun breakOff() = street.airs.last().cut()
}
