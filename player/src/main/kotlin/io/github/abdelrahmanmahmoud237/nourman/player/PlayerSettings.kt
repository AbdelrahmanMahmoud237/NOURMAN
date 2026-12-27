// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.content.Context
import android.os.SystemClock
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val Context.soundSettings by preferencesDataStore("sound", Storage.startOver)

/** When music stops by itself. */
sealed interface Sleep {
    /** [atMs] counts like [SystemClock.elapsedRealtime]. */
    data class At(val atMs: Long) : Sleep
    data object AfterThisSong : Sleep
}

/** How music sounds and follows on, shared by the screens and the player. One per process. Main thread only. */
class PlayerSettings(context: Context) {
    private val store = context.applicationContext.soundSettings
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableSound = MutableStateFlow<Sound?>(null)
    private val mutablePresets = MutableStateFlow<List<Preset>>(emptyList())
    private val mutableSleep = MutableStateFlow<Sleep?>(null)

    /** Null until it was read, which takes a moment after the app starts. */
    val sound: StateFlow<Sound?> = mutableSound
    /** The user's own equalizer settings. */
    val presets: StateFlow<List<Preset>> = mutablePresets
    val sleep: StateFlow<Sleep?> = mutableSleep
    /** Where the music comes out. */
    val outputs = Outputs(context, scope)

    init {
        scope.launch {
            val saved = runCatching { store.data.first().asMap() }.getOrDefault(emptyMap()).map { (key, value) -> key.name to value.toString() }.toMap()
            import(saved)
            save(mutableSound.value!!, mutablePresets.value)
        }
    }

    /** A finger on a slider changes the sound many times a second. Only where it stops is worth writing down. */
    @OptIn(FlowPreview::class)
    private suspend fun save(sound: Sound, presets: List<Preset>) {
        var last = sound to presets
        combine(mutableSound, mutablePresets) { s, p -> (s ?: return@combine last) to p }.debounce(400).collect { now ->
            if (now == last) return@collect
            last = now
            Storage.attempt {
                store.edit { settings ->
                    now.first.encode().forEach { (name, value) -> settings[stringPreferencesKey(name)] = value }
                    settings[stringPreferencesKey(PRESETS)] = Sound.encode(now.second)
                }
            }
        }
    }

    fun update(change: (Sound) -> Sound) = mutableSound.update { it?.let(change) }

    /** Keeps the current equalizer setting. One of the same name is replaced. */
    fun savePreset(name: String) {
        val clean = Sound.cleanName(name).ifEmpty { return }
        val equalizer = mutableSound.value?.equalizer ?: return
        mutablePresets.update { all -> all.filter { it.name != clean } + Preset(Sound.OWN + clean, clean, equalizer.gains, equalizer.bands) }
    }

    fun deletePreset(preset: Preset) = mutablePresets.update { it - preset }

    fun setSleep(sleep: Sleep?) { mutableSleep.value = sleep }
    fun sleepIn(minutes: Int) = setSleep(Sleep.At(SystemClock.elapsedRealtime() + minutes * 60_000L))

    /** Everything that is saved, for a backup. */
    fun export(): Map<String, String> = (mutableSound.value ?: Sound()).encode() + (PRESETS to Sound.encode(mutablePresets.value))
    fun import(saved: Map<String, String>) {
        mutablePresets.value = Sound.decodePresets(saved[PRESETS])
        mutableSound.value = Sound.decode(saved)
    }

    private companion object { const val PRESETS = "eq.presets" }
}
