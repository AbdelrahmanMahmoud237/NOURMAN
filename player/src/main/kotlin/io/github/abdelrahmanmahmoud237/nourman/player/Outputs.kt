// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Context.outputSettings by preferencesDataStore("outputs", Storage.startOver)

/** What kind of thing music comes out of. The first ones keep the time for the others, because their clocks are the steadiest. */
enum class Place(internal val usualDelayMs: Int, internal val rank: Int) {
    PHONE(90, 0), HEADPHONES(90, 3), SCREEN(150, 1), USB(100, 2), BLUETOOTH(280, 4);

    internal companion object {
        fun of(type: Int): Place? = when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> PHONE
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_AUX_LINE -> HEADPHONES
            AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC, AudioDeviceInfo.TYPE_LINE_DIGITAL -> SCREEN
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_DOCK_ANALOG -> USB
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID -> BLUETOOTH
            else -> null // the earpiece, calls, and what only the system uses
        }
    }
}

/** Something that can play music now. */
data class Output(
    /** The same again whenever it is connected. */
    val key: String,
    val place: Place,
    /** What it calls itself. Null for parts of the phone. */
    val name: String?,
    /** Music comes out here, or would if some was playing. */
    val on: Boolean,
    /** Percent of what the system gives it. Only used while more than one output is on. */
    val volume: Int = 100,
    /** Lets it play later than Android thinks, or earlier. */
    val trimMs: Int = 0,
    /** Is heard together with the others. */
    val inStep: Boolean = false,
    /** This phone does not play here and on the chosen ones at the same time. */
    val refused: Boolean = false,
)

/**
 * Where the music comes out. Normally the system decides that. When the user chooses more than one output, they play together until
 * they are switched off, or until no music played for half an hour: nobody should be surprised by a loudspeaker the next day.
 *
 * One per process. Main thread only.
 */
class Outputs internal constructor(context: Context, private val scope: CoroutineScope) {
    private class Setting(val volume: Int = 100, val trimMs: Int = 0, val startupMs: Int? = null) {
        fun copy(volume: Int = this.volume, trimMs: Int = this.trimMs, startupMs: Int? = this.startupMs) = Setting(volume, trimMs, startupMs)
        override fun toString() = "$volume,$trimMs,${startupMs ?: ""}"
    }

    private val app = context.applicationContext
    private val manager = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy { Handler(HandlerThread("nourman-outputs").apply { start() }.looper) }

    private var found = emptyList<Target>()
    private var chosen = emptySet<String>()
    private var refused = emptySet<String>()
    private var inStep = emptySet<String>()
    /** Where each track plays by the choice of the system. */
    private val routes = HashMap<SplitTrack, Int>()
    private var silentSince: Long? = null
    private var listening = false
    private var saving: Job? = null
    private val settings = ConcurrentHashMap<String, Setting>()
    private val mutableAll = MutableStateFlow(emptyList<Output>())

    /** Everything that can play now. */
    val all: StateFlow<List<Output>> get() { listen(); return mutableAll }

    /** The chosen ones that are connected. Empty while the system decides. Audio tracks read it from their own threads. */
    @Volatile internal var plan = emptyList<Target>()
        private set
    internal val tracks: MutableSet<SplitTrack> = ConcurrentHashMap.newKeySet()

    /** Called when music played on several outputs and all of them are gone. */
    internal var onAllGone: (() -> Unit)? = null

    init {
        current = this
        scope.launch {
            val saved = runCatching { app.outputSettings.data.first().asMap() }.getOrDefault(emptyMap())
            for ((key, value) in saved) {
                val parts = value.toString().split(',')
                settings.putIfAbsent(key.name, Setting(parts[0].toIntOrNull()?.coerceIn(VOLUMES) ?: 100, parts.getOrNull(1)?.toIntOrNull()?.coerceIn(TRIMS) ?: 0, parts.getOrNull(2)?.toIntOrNull()))
            }
            publish()
        }
    }

    private fun listen() {
        if (listening) return
        listening = true
        manager.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) = find()
            override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) = find()
        }, main)
        find()
    }

    private fun find() {
        val names = HashMap<String, Int>()
        found = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { device ->
            val place = Place.of(device.type) ?: return@mapNotNull null
            val name = "$place:${device.productName}"
            // Two of the same make are told apart by their order.
            val same = names.merge(name, 1, Int::plus)!!
            Target(if (same == 1) name else "$name#$same", place, device)
        }.distinctBy { it.device.id }.sortedBy { it.place }
        publish()
    }

    /** What the system uses for music if nobody says anything. */
    private fun usual(): String? {
        if (Build.VERSION.SDK_INT >= 33) {
            val ids = manager.getAudioDevicesForAttributes(MUSIC).map { it.id }
            found.find { it.device.id in ids }?.let { return it.key }
        }
        return found.maxByOrNull { it.place.rank }?.key
    }

    private fun publish() {
        val before = plan
        val wanted = found.filter { it.key in chosen }
        // The same list means that nothing changed. Audio tracks compare it.
        if (wanted.map { it.key to it.device.id } != before.map { it.key to it.device.id }) {
            plan = wanted
            inStep = inStep intersect wanted.mapTo(HashSet()) { it.key }
            if (tracks.isNotEmpty()) later { tracks.forEach(SplitTrack::follow) }
            if (wanted.isEmpty() && before.isNotEmpty() && chosen.isNotEmpty()) onAllGone?.invoke()
        }
        val on = if (wanted.isNotEmpty()) wanted.map { it.key } else listOfNotNull(found.find { it.device.id in routes.values }?.key ?: usual())
        mutableAll.value = found.map {
            val setting = settings[it.key] ?: NEW
            val name = it.device.productName?.toString()?.takeIf { name -> name.isNotBlank() && name != Build.MODEL && it.place != Place.PHONE && it.place != Place.HEADPHONES }
            Output(it.key, it.place, name, it.key in on, setting.volume, setting.trimMs, it.key in on && (on.size == 1 || it.key in inStep), it.key in refused)
        }
    }

    // What the user does.

    /** Switches an output on or off. The last one cannot be switched off: then the system decides again. */
    fun set(key: String, on: Boolean) {
        listen()
        val now = mutableAll.value.filter { it.on }.map { it.key }.toSet()
        val next = if (on) now + key else now - key
        refused = refused - key
        silentSince = silentSince?.let { SystemClock.elapsedRealtime() }
        chosen = if (next.isEmpty() || next.size == 1 && next.first() == usual()) emptySet() else next
        publish()
    }

    fun setVolume(key: String, percent: Int) = change(key) { it.copy(volume = percent.coerceIn(VOLUMES)) }
    fun setTrim(key: String, ms: Int) = change(key) { it.copy(trimMs = ms.coerceIn(TRIMS)) }

    private fun change(key: String, change: (Setting) -> Setting) {
        settings[key] = change(settings[key] ?: NEW)
        tracks.forEach(SplitTrack::look)
        publish()
        save()
    }

    private fun save() {
        saving?.cancel()
        saving = scope.launch {
            delay(SAVE_MS)
            Storage.attempt { app.outputSettings.edit { saved -> settings.forEach { (key, value) -> saved[stringPreferencesKey(key)] = value.toString() } } }
        }
    }

    // What the player does.

    /** Called before music starts and after it stopped. */
    internal fun onPlaying(playing: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!playing) { silentSince = now; return }
        if (chosen.isNotEmpty() && silentSince?.let { now - it > FORGET_MS } == true) { chosen = emptySet(); publish() }
        silentSince = null
    }

    /** True if music goes on when one output is taken away. */
    internal val survivesLoss get() = plan.size > 1

    /** How much later than Android thinks the first output shall be heard. The others are moved instead of it, also those of other phones. */
    internal val trimMs: Int get() = mutableAll.value.firstOrNull { it.on }?.let { settings[it.key]?.trimMs } ?: 0

    /** Called on any thread. [device] is null when the track has ended. */
    internal fun onRouted(track: SplitTrack, device: Int?) {
        main.post {
            if (device == null) routes -= track else routes[track] = device
            if (listening) publish()
        }
    }

    internal fun later(block: () -> Unit) { worker.post(block) }

    /** What music comes out of. With several outputs it is the one that keeps the time. */
    internal val first: Output? get() { listen(); return mutableAll.value.firstOrNull { it.on } }

    /** For tests on devices that have only one output: it counts as [times] different ones. */
    internal fun pretend(times: Int) {
        listen()
        val real = found.first()
        plan = if (times < 2) emptyList() else List(times) { Target("test $it", real.place, real.device) }
        inStep = emptySet()
        later { tracks.forEach(SplitTrack::follow) }
    }
    internal fun isInStep(key: String) = key in inStep

    /** What audio tracks ask and tell, from their own threads. */
    internal val tuning = object : Tuning {
        override fun volume(key: String): Float = if (plan.size < 2) 1f else (settings[key]?.volume ?: 100).let { it * it / 10_000f }
        override fun trimMs(key: String): Int = settings[key]?.trimMs ?: 0
        override fun startupMs(key: String): Int = settings[key]?.startupMs ?: plan.find { it.key == key }?.place?.usualDelayMs ?: Place.PHONE.usualDelayMs
        override fun isKnown(key: String) = settings[key]?.startupMs != null
        override fun onMeasured(key: String, startupMs: Int) {
            if (startupMs !in 0..MAX_STARTUP_MS || settings[key]?.startupMs?.let { abs(it - startupMs) < 20 } == true) return
            main.post { settings[key] = (settings[key] ?: NEW).copy(startupMs = startupMs); save() }
        }
        override fun onPlaying(key: String, lateMs: Int?) {
            val step = lateMs != null
            if (key in inStep != step) main.post { inStep = if (step) inStep + key else inStep - key; publish() }
        }
        override fun onLost(key: String, refused: Boolean) {
            main.post {
                if (!refused) return@post // it comes back by itself, or the system tells that it is gone
                this@Outputs.refused += key
                chosen = (chosen - key).takeIf { it.size > 1 || it.firstOrNull() != usual() } ?: emptySet()
                publish()
            }
        }
    }

    companion object {
        val VOLUMES = 0..100
        val TRIMS = -500..500
        private val NEW = Setting()
        private const val SAVE_MS = 1000L
        private const val FORGET_MS = 30 * 60_000L
        private const val MAX_STARTUP_MS = 1500
        private val MUSIC: AudioAttributes by lazy {
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        }

        /** mpv makes the audio tracks, so nobody can hand it to them. */
        @Volatile internal var current: Outputs? = null
            private set
    }
}
