// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import io.github.abdelrahmanmahmoud237.nourman.player.Beat
import io.github.abdelrahmanmahmoud237.nourman.player.Ensemble
import io.github.abdelrahmanmahmoud237.nourman.player.Upcoming
import io.github.abdelrahmanmahmoud237.nourman.player.Wish
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

/** All phones that are in reach of each other. */
internal class Street {
    private val listening = ConcurrentHashMap<String, (Pipe) -> Unit>()
    val phones = CopyOnWriteArrayList<Handset>()
    val airs = CopyOnWriteArrayList<Air>()
    var bytesPerSecond = 20_000_000

    /** With a [haste] of 1 it is as patient as a real one. */
    fun phone(name: String, clockAheadNs: Long = 0, main: CoroutineDispatcher? = null, haste: Int = 10) = Handset(this, name, clockAheadNs, main, haste).also { phones += it }
    fun waits(phone: Handset) = listening.containsKey(phone.name)
    fun close() = phones.forEach(Handset::close)

    inner class FakeRadio(override val name: String) : Radio {
        override val state = MutableStateFlow(RadioState(RadioState.Power.ON))
        override val canSearch = true
        override val permissions = emptyList<String>()
        @Volatile var isFar = false
        override fun open() = Unit
        override fun close() = Unit
        /** Everybody whose page is open can be found, and the later ones are further away. */
        override fun search() {
            val found = phones.filter { it.name != name && waits(it) && !it.radio.isFar }.mapIndexed { i, phone -> Phone(phone.name, phone.name, signal = -50 - 12 * i) }
            state.value = state.value.copy(searching = true, phones = found)
        }
        override fun stopSearching() { state.value = state.value.copy(searching = false) }
        override fun listen(onCall: (Pipe) -> Unit) { listening[name] = onCall }
        override fun stopListening() { listening -= name }
        override suspend fun call(address: String): Pipe? {
            delay(5)
            val other = listening[address] ?: return null
            if (isFar || phones.any { it.name == address && it.radio.isFar }) return null
            val air = Air(bytesPerSecond, delayMs = 3).also { airs += it }
            other(Pipe(air.far.input, air.far.output, name, air::cut))
            return Pipe(air.here.input, air.here.output, address, air::cut)
        }
    }
}

/** A song on a phone of the tests. The media id is its number on that phone. */
internal class Tune(val id: Long, val name: String, val bytes: ByteArray, val title: String = name.substringBeforeLast('.')) {
    val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(32)
    val card = Card(hash, bytes.size.toLong(), 0, title, "Artist", "Album", 200_000)
    val parcel = Parcel(name, bytes.size.toLong(), hash, title, "Artist", "Album")
}

internal class FakeMemory : Memory {
    @Volatile var phone: Phone? = null
    override suspend fun last() = phone
    override fun remember(phone: Phone) { this.phone = phone }
}

/** Keeps songs only as long as the test runs. */
internal class FakeShelf : Shelf {
    override val permission: String? = null
    val kept: MutableMap<String, ByteArray> = Collections.synchronizedMap(LinkedHashMap<String, ByteArray>())
    @Volatile var open = 0
    override fun room() = 1_000_000_000L
    override fun place(parcel: Parcel): Shelf.Place? {
        if (parcel.title == "No place") return null
        open++
        val bytes = ByteArrayOutputStream()
        return object : Shelf.Place {
            override val output: OutputStream = bytes
            override fun keep(): Boolean { open--; kept[parcel.name] = bytes.toByteArray(); return true }
            override fun drop() { open-- }
        }
    }
}

/** One phone with everything that belongs to it, except the parts that need Android. */
internal class Handset(street: Street, val name: String, private val clockAheadNs: Long, given: CoroutineDispatcher?, haste: Int) {
    private val own = if (given != null) null else Executors.newSingleThreadExecutor { Thread(it, "main of $name").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val main = given ?: own!!
    private val scope = CoroutineScope(main + SupervisorJob())
    val radio = street.FakeRadio(name)
    val music = CopyOnWriteArrayList<Tune>()
    val changes = MutableStateFlow(0)
    val shelf = FakeShelf()
    val memory = FakeMemory()
    val player = FakeEnsemble()
    @Volatile var linked = 0
    @Volatile var onLinked: () -> Unit = {}
    @Volatile var later = 0L
    fun now() = System.nanoTime() + clockAheadNs + later

    private val host = object : Music {
        override suspend fun cards(mediaIds: List<String>) = mediaIds.map { id -> music.find { it.id.toString() == id }?.card }
        override suspend fun find(cards: List<Card>) = cards.map { card -> music.find { it.hash == card.hash }?.id?.toString() }
        override suspend fun files(songs: List<Long>) = songs.mapNotNull { id -> music.find { it.id == id } }.map { tune ->
            Local(tune.parcel, art = "art ${tune.id}") { if (tune.title == "Gone") throw IOException("gone") else ByteArrayInputStream(tune.bytes) as InputStream }
        }
        override suspend fun has(parcels: List<Parcel>) = parcels.map { parcel -> music.any { it.hash == parcel.hash } }
        override fun isMusic(fileName: String) = fileName.endsWith(".mp3")
        override val changes = this@Handset.changes
    }

    val near = on { Near(radio, host, shelf, memory, scope, Dispatchers.IO, ::now, { linked++; onLinked() }, haste).also { it.ensemble = player } }
    val state get() = near.state.value
    private val thread = on { Thread.currentThread() }

    fun <T> on(block: suspend () -> T): T = runBlocking(main) { block() }
    fun close() { on { near.hangUp(); near.hangUp(); near.close() }; scope.cancel(); own?.close() }
    fun await(what: String, ms: Long = 8000, ready: NearState.() -> Boolean) {
        val until = System.nanoTime() + ms * 1_000_000
        while (!state.ready()) { check(System.nanoTime() < until) { "$name waits for: $what. $state" }; Thread.sleep(2) }
        on { } // whatever else was about to happen on that thread
    }

    inner class FakeEnsemble : Ensemble {
        override var current: Upcoming? = null
        override var isPlaying = false
        @Volatile var audience: Ensemble.Audience? = null
        @Volatile var guide: Ensemble.Guide? = null
        val wishes = CopyOnWriteArrayList<Wish>()
        val programs = CopyOnWriteArrayList<List<Upcoming>>()
        val beats = CopyOnWriteArrayList<Beat>()
        override fun lead(audience: Ensemble.Audience?) { onMain(); this.audience = audience }
        override fun obey(wish: Wish) { onMain(); wishes += wish }
        override fun follow(guide: Ensemble.Guide) { onMain(); this.guide = guide }
        override fun program(songs: List<Upcoming>) { onMain(); programs += songs }
        override fun beat(beat: Beat) { onMain(); beats += beat }
        override fun leave() { onMain(); guide = null }
        private fun onMain() = check(Thread.currentThread() === thread) { "Not on the main thread" }
    }
}
