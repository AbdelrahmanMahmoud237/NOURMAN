// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.Mix
import io.github.abdelrahmanmahmoud237.nourman.library.Recent
import io.github.abdelrahmanmahmoud237.nourman.library.Tonight
import io.github.abdelrahmanmahmoud237.nourman.theme.Moon
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch

/** What the home page shows, besides what [Statistics] counts. What was read last is there at once when the page comes back. */
internal class Home(private val library: Library, private val scope: CoroutineScope) {
    /** How far the user has turned the moon, see [Dial.at]. Null leaves it as it is in the sky. */
    val turned = MutableStateFlow<Float?>(null)

    // While a scan finds song after song, the page must not change all the time.
    private val songs: Flow<Int> get() = library.songCount().distinctUntilChanged().conflate().transform { emit(it); delay(PAUSE_MS) }

    private var shared: Pair<LocalDate, Flow<Tonight>>? = null

    /** The mix for the night of [day]. It is read once for all who ask at the same time, and again for those who ask later. */
    @Synchronized fun tonight(day: LocalDate): Flow<Tonight> {
        shared?.let { (known, mix) -> if (known == day) return mix }
        val sky = Dial.of(sky(day))
        val light = turned.map { (Dial.light(it ?: sky) * STEPS).roundToInt() / STEPS }.distinctUntilChanged()
        // Among a few songs there are no quiet and no lively ones, so the moon may only choose once the app knows many of them.
        val known = library.analysisCount.map { (it.heard >= ENOUGH || it.heard > it.left) to (it.left == 0) }.distinctUntilChanged()
        return combine(songs, known, light) { _, (enough, all), light -> light.takeIf { enough } to all }.conflate()
            .map { (light, all) -> library.tonight(light, day.toEpochDay()).copy(allHeard = all) }.onEach { knownTonight = it }
            .flowOn(Dispatchers.Default).shareIn(scope, SharingStarted.WhileSubscribed(PAUSE_MS, 0), 1).also { shared = day to it }
    }

    /** Begins to read the mix before the page asks for it. */
    fun begin() {
        scope.launch { tonight(night(LocalDateTime.now()).first).first() }
    }
    @Volatile var knownTonight: Tonight? = null
        private set

    fun mixes(day: LocalDate): Flow<List<Mix>> = songs.map { library.mixes(day.toEpochDay()) }.onEach { knownMixes = it }
    var knownMixes: List<Mix>? = null
        private set

    val recents: Flow<List<Recent>> get() = library.recents(MOST_RECENTS).onEach { knownRecents = it }
    var knownRecents: List<Recent>? = null
        private set

    val albums: Flow<List<Group>> get() = library.newAlbums(12).onEach { knownAlbums = it }
    var knownAlbums: List<Group>? = null
        private set

    /** The vibes that have songs. */
    val vibes: Flow<List<Group>> get() = library.vibes.map { all -> all.mapNotNull { library.group(GroupKind.VIBE, "${it.id}") }.filter { it.songs > 0 } }.onEach { knownVibes = it }
    var knownVibes: List<Group>? = null
        private set

    /** What the page says about listening. Either part is null if there is nothing to say. */
    class Heard(val week: Overview?, val year: Overview?)

    /** This [week], and the [year] if there is enough of it for a review. */
    fun heard(week: Period, year: Int?): Flow<Heard> = library.listening.run {
        suspend fun of(period: Period) = Overview(totals(period.span), null, days(period.span))
        changes.conflate().map {
            Heard(if (firstDay.first() == null) null else of(week), year?.let { of(Period.of(it)) }?.takeIf { Orbit.enough(it.totals) })
        }
    }.onEach { knownHeard = it }
    var knownHeard: Heard? = null
        private set

    companion object {
        const val MOST_RECENTS = 6
        private const val PAUSE_MS = 2000L
        private const val STEPS = 40f
        private const val ENOUGH = 100

        /** The night of a day lasts until the morning after it. */
        private const val MORNING = 5
        /** From then on people look at the moon. */
        private const val EVENING = 17

        /** The day whose night it is at [time] or will be next, and whether it is evening already. */
        fun night(time: LocalDateTime): Pair<LocalDate, Boolean> = time.minusHours(MORNING.toLong()).toLocalDate() to (time.hour >= EVENING || time.hour < MORNING)

        /** When [night] will be another one. */
        fun change(night: Pair<LocalDate, Boolean>): LocalDateTime = night.let { (day, isEvening) -> if (isEvening) day.plusDays(1).atTime(MORNING, 0) else day.atTime(EVENING, 0) }

        /** Where the moon stands late in the evening of [day], as in [Moon.phase]. */
        fun sky(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Float = Moon.phase(day.atTime(22, 0).atZone(zone).toInstant().toEpochMilli())
    }
}

/**
 * A moon that can be turned with a finger. The edge of its light stays under the finger: it comes in at the right side of the disc
 * and leaves it at the left one.
 */
@Stable
internal class Dial(private val scope: CoroutineScope, val sky: Float, turned: Float?) {
    private var place by mutableFloatStateOf(turned ?: sky)
    private var moving: Job? = null

    /** The user has turned it, so it is not the one in the sky. */
    var isTurned by mutableStateOf(turned != null)
        private set
    /** How far the light has come: 0 is a new moon, 1 a full one, and towards 2 it gets dark again. */
    val at: Float get() = place.mod(2f)

    fun hold() { moving?.cancel() }

    /** [by] is a part of the diameter. */
    fun drag(by: Float) { isTurned = true; place -= by }

    fun release(velocity: Float) = move { AnimationState(place, -velocity).animateDecay(exponentialDecay(2.4f)) { place = value } }

    /** Turns to [to] on the shorter way. */
    fun turn(to: Float) { isTurned = true; go(to) }
    fun turnBack() { isTurned = false; go(sky) }

    private fun go(to: Float) {
        val way = (to - place + 1).mod(2f) - 1
        move { animate(place, place + way, animationSpec = Nour.settle(1100)) { value, _ -> place = value } }
    }

    private fun move(block: suspend CoroutineScope.() -> Unit) {
        moving?.cancel()
        moving = scope.launch(block = block)
    }

    companion object {
        /** How much of the disc is lit at [at]. */
        fun light(at: Float) = if (at <= 1) at else 2 - at
        /** The same as [Moon.phase] counts. */
        fun phase(at: Float): Float = (if (at <= 1) acos(1 - 2 * at) / (2 * PI) else 1 - acos(1 - 2 * (2 - at)) / (2 * PI)).toFloat()
        fun of(phase: Float) = Moon.lit(phase).let { if (phase <= 0.5f) it else 2 - it }
    }
}
