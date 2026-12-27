// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.player.Band
import io.github.abdelrahmanmahmoud237.nourman.player.Equalizer
import io.github.abdelrahmanmahmoud237.nourman.player.Leveling
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import io.github.abdelrahmanmahmoud237.nourman.player.Preset
import io.github.abdelrahmanmahmoud237.nourman.player.Shape
import io.github.abdelrahmanmahmoud237.nourman.player.ShuffleStyle
import io.github.abdelrahmanmahmoud237.nourman.player.Sleep
import io.github.abdelrahmanmahmoud237.nourman.player.Sound
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The equalizer, and how songs follow each other. A sheet over everything else. */
@Composable
internal fun SoundScreen(settings: PlayerSettings, sheet: SheetState, follows: Boolean = false) {
    val sound by settings.sound.collectAsStateWithLifecycle()
    var equalizer by rememberSaveable { mutableStateOf(true) }
    Column(Modifier.fillMaxSize().nightSky(fogTop = (-120).dp, fog = 0.16f).statusBarsPadding().navigationBarsPadding().sidesPadding()) {
        Row(Modifier.fillMaxWidth().dragsSheet(sheet).padding(4.dp)) { IconButton(Icons.Down, stringResource(R.string.close), onClick = sheet::close) }
        Row(
            Modifier.fillMaxWidth().dragsSheet(sheet).lineBelow().padding(start = 20.dp, end = 20.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp),
        ) {
            Choice(stringResource(R.string.equalizer), equalizer) { equalizer = true }
            Choice(stringResource(R.string.playback), !equalizer) { equalizer = false }
        }
        val now = sound ?: return@Column
        key(equalizer) {
            val entrance = rememberEntrance(sheet.hasCome())
            LazyColumn(Modifier.weight(1f).followsLists(sheet.listConnection), rememberLazyListState(), WindowInsets.ime.asPaddingValues()) {
                arriving(entrance) { if (equalizer) equalizer(settings, now.equalizer) else playback(settings, now, follows) }
            }
        }
    }
}

private fun LazyListScope.equalizer(settings: PlayerSettings, equalizer: Equalizer) {
    // Whoever changes the equalizer wants to hear it.
    fun set(new: Equalizer) = settings.update { it.copy(equalizer = new.copy(on = true)) }
    item {
        var band by rememberSaveable { mutableIntStateOf(5) }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(if (equalizer.on) R.string.equalizer_on else R.string.equalizer_off), Modifier.weight(1f), lines = 2, color = if (equalizer.on) Nour.colors.text else Nour.colors.muted)
                TextButton(stringResource(if (equalizer.on) R.string.on else R.string.off), active = equalizer.on) {
                    settings.update { it.copy(equalizer = equalizer.copy(on = !equalizer.on)) }
                }
            }
            EqualizerGraph(equalizer, band, { band = it }) { i, gain -> set(equalizer.copy(gains = equalizer.gains.toMutableList().also { it[i] = gain })) }
            // The same as dragging, one step at a time.
            Row(verticalAlignment = Alignment.CenterVertically) {
                val name = hertz(Equalizer.CENTERS[band])
                Box(Modifier.weight(1f)) { Text(name, style = Nour.type.mono) }
                Text(decibels(equalizer.gains[band]), style = Nour.type.mono, color = Nour.colors.muted)
                fun step(by: Float) = set(equalizer.copy(gains = equalizer.gains.toMutableList().also { it[band] = (it[band] + by).coerceIn(Band.GAINS) }))
                IconButton(Icons.Remove, stringResource(R.string.less_of, name), enabled = equalizer.gains[band] > Band.GAINS.start) { step(-0.5f) }
                IconButton(Icons.Add, stringResource(R.string.more_of, name), enabled = equalizer.gains[band] < Band.GAINS.endInclusive) { step(0.5f) }
            }
        }
    }
    item { Presets(settings, equalizer, ::set) }
    item {
        Slider(stringResource(R.string.preamp), (equalizer.preamp * 2).roundToInt(), -24..24, 1, { decibels(it / 2f) }) { set(equalizer.copy(preamp = it / 2f)) }
    }
    item {
        Switch(R.string.headroom, R.string.headroom_help, equalizer.headroom, if (equalizer.headroom && equalizer.level < equalizer.preamp) decibels((equalizer.level - equalizer.preamp).toFloat()) else null) {
            set(equalizer.copy(headroom = it))
        }
    }
    item {
        Text(stringResource(R.string.free_bands), Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp).semantics { heading() }, Nour.type.large)
        Help(stringResource(R.string.free_bands_help), Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp))
    }
    itemsIndexed(equalizer.bands) { index, band ->
        FreeBand(band, { new -> set(equalizer.copy(bands = equalizer.bands.mapIndexed { i, old -> if (i == index) new else old })) }) {
            set(equalizer.copy(bands = equalizer.bands.filterIndexed { i, _ -> i != index }))
        }
    }
    if (equalizer.bands.size < Equalizer.MAX_BANDS) item {
        TextButton(stringResource(R.string.add_band), Modifier.padding(20.dp), Icons.Add) { set(equalizer.copy(bands = equalizer.bands + Band(Shape.PEAK, 1000f, 0f, 1f))) }
    } else item { Text("", Modifier.padding(20.dp)) }
}

@Composable
private fun Presets(settings: PlayerSettings, equalizer: Equalizer, set: (Equalizer) -> Unit) {
    val own by settings.presets.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    val active = (Preset.BUILT_IN + own).find { it.gains == equalizer.gains && it.bands == equalizer.bands }
    Choices(R.string.presets) {
        for (preset in Preset.BUILT_IN + own) Choice(preset.name ?: stringResource(preset.label), preset == active) {
            set(equalizer.copy(gains = preset.gains, bands = preset.bands))
        }
        if (active == null && !naming) TextButton(stringResource(R.string.save_preset), icon = Icons.Add) { naming = true }
        if (active != null && active in own) TextButton(stringResource(R.string.remove_font, active.name.orEmpty())) { settings.deletePreset(active) }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            SearchField("", stringResource(R.string.name), Modifier.weight(1f)) { name = it }
            TextButton(stringResource(if (name.isBlank()) R.string.cancel else R.string.save)) { settings.savePreset(name); naming = false }
        }
    }
}

private val Preset.label get() = when (id) {
    "bass" -> R.string.preset_bass; "less_bass" -> R.string.preset_less_bass; "treble" -> R.string.preset_treble; "voice" -> R.string.preset_voice
    "quiet" -> R.string.preset_quiet; "small_speaker" -> R.string.preset_small_speaker; "warm" -> R.string.preset_warm
    "clear" -> R.string.preset_clear; else -> R.string.preset_flat
}

@Composable
private fun FreeBand(band: Band, onChange: (Band) -> Unit, onRemove: () -> Unit) = Column(Modifier.fillMaxWidth().lineBelow().padding(bottom = 12.dp)) {
    Row(Modifier.padding(start = 20.dp, end = 4.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        FlowRow(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            for (shape in Shape.entries) Choice(stringResource(shape.label), band.shape == shape) { onChange(band.copy(shape = shape)) }
        }
        IconButton(Icons.Close, stringResource(R.string.remove_band), onClick = onRemove)
    }
    // A twelfth of an octave each, which are half tones.
    Slider(stringResource(R.string.frequency), (12 * log2(band.frequency / 20)).roundToInt(), 0..119, 1, { hertz(halfTones(it)) }) { onChange(band.copy(frequency = halfTones(it))) }
    Slider(stringResource(R.string.gain), (band.gain * 2).roundToInt(), -24..24, 1, { decibels(it / 2f) }) { onChange(band.copy(gain = it / 2f)) }
    Slider(stringResource(R.string.narrowness), (20 * log10(band.q / 0.2f)).roundToInt(), 0..34, 1, { String.format(Locale.ROOT, "%.2f", narrowness(it)) }) {
        onChange(band.copy(q = narrowness(it)))
    }
}

private fun log2(value: Float) = kotlin.math.log2(value)
private fun halfTones(steps: Int) = (20 * 2f.pow(steps / 12f)).coerceIn(Band.FREQUENCIES)
private fun narrowness(steps: Int) = (0.2f * 10f.pow(steps / 20f)).coerceIn(Band.WIDTHS)

private val Shape.label get() = when (this) { Shape.PEAK -> R.string.shape_peak; Shape.LOW_SHELF -> R.string.shape_low; Shape.HIGH_SHELF -> R.string.shape_high }

private fun LazyListScope.playback(settings: PlayerSettings, sound: Sound, follows: Boolean) {
    item { SleepTimer(settings) }
    item {
        Slider(stringResource(R.string.crossfade), sound.crossfade, Sound.CROSSFADES, 1, { if (it == 0) stringResource(R.string.off) else "$it s" }) { value -> settings.update { it.copy(crossfade = value) } }
        Help(stringResource(R.string.crossfade_help), Modifier.padding(horizontal = 20.dp))
    }
    if (sound.crossfade > 0) item { Switch(R.string.keep_albums, null, sound.keepAlbums) { on -> settings.update { it.copy(keepAlbums = on) } } }
    item {
        Choices(R.string.leveling) {
            for (leveling in Leveling.entries) Choice(stringResource(leveling.label), sound.leveling == leveling) { settings.update { it.copy(leveling = leveling) } }
        }
        Help(stringResource(R.string.leveling_help), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
    }
    if (sound.leveling != Leveling.OFF) {
        item { Slider(stringResource(R.string.leveling_gain), sound.levelingGain, Sound.LEVELS, 1, { decibels(it.toFloat()) }) { value -> settings.update { it.copy(levelingGain = value) } } }
        item { Slider(stringResource(R.string.untagged_gain), sound.untaggedGain, Sound.LEVELS, 1, { decibels(it.toFloat()) }) { value -> settings.update { it.copy(untaggedGain = value) } } }
    }
    // Two phones only sound like one with the same speed and pitch.
    if (follows) item { Help(stringResource(R.string.near_sets_speed), Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp)) } else {
        item { Slider(stringResource(R.string.speed), sound.speed, Sound.SPEEDS, 5, { "$it %" }) { value -> settings.update { it.copy(speed = value) } } }
        item { Slider(stringResource(R.string.pitch), sound.pitch, Sound.PITCHES, 1, { signed(it.toFloat(), 0) }) { value -> settings.update { it.copy(pitch = value) } } }
    }
    item {
        Choices(R.string.shuffle_style) {
            for (style in ShuffleStyle.entries) Choice(stringResource(style.label), sound.shuffle == style) { settings.update { it.copy(shuffle = style) } }
        }
        Help(stringResource(if (sound.shuffle == ShuffleStyle.SMOOTH) R.string.shuffle_smooth_help else R.string.shuffle_help), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
    }
    item { Switch(R.string.continue_long, R.string.continue_long_help, sound.continueLong) { on -> settings.update { it.copy(continueLong = on) } } }
    item { KeepGoing(settings) }
    item { Text("", Modifier.padding(12.dp)) }
}

/** Also at the end of the queue, because that is where one asks what comes next. */
@Composable
internal fun KeepGoing(settings: PlayerSettings) {
    val sound by settings.sound.collectAsStateWithLifecycle()
    Switch(R.string.keep_going, R.string.keep_going_help, sound?.keepGoing == true) { on -> settings.update { it.copy(keepGoing = on) } }
}

@Composable
private fun SleepTimer(settings: PlayerSettings) {
    val sleep by settings.sleep.collectAsStateWithLifecycle()
    val left by produceState(0L, sleep) {
        while (true) { value = ((sleep as? Sleep.At)?.atMs ?: return@produceState) - SystemClock.elapsedRealtime(); delay(value.mod(1000L) + 20) }
    }
    // Only for showing which button was pressed. The player knows the time itself.
    var minutes by rememberSaveable { mutableIntStateOf(0) }
    Choices(R.string.sleep_timer) {
        Choice(stringResource(R.string.off), sleep == null) { settings.setSleep(null) }
        for (choice in listOf(15, 30, 45, 60, 90)) Choice(stringResource(R.string.minutes, choice), sleep is Sleep.At && minutes == choice) { minutes = choice; settings.sleepIn(choice) }
        Choice(stringResource(R.string.after_this_song), sleep == Sleep.AfterThisSong) { settings.setSleep(Sleep.AfterThisSong) }
    }
    if (sleep is Sleep.At) Text(stringResource(R.string.sleeps_in, time(left.coerceAtLeast(0))), Modifier.padding(start = 20.dp, top = 8.dp), Nour.type.mono, Nour.colors.accent)
}

@Composable
internal fun Switch(
    title: Int, help: Int?, on: Boolean, detail: String? = null, modifier: Modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), onChange: (Boolean) -> Unit,
) = Row(
    modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(title), lines = 2)
        if (help != null) Help(stringResource(help))
    }
    if (detail != null) Text(detail, style = Nour.type.mono, color = Nour.colors.muted)
    TextButton(stringResource(if (on) R.string.on else R.string.off), active = on) { onChange(!on) }
}

private val Leveling.label get() = when (this) { Leveling.OFF -> R.string.off; Leveling.SONG -> R.string.leveling_song; Leveling.ALBUM -> R.string.leveling_album }
private val ShuffleStyle.label get() = when (this) {
    ShuffleStyle.EVEN -> R.string.shuffle_even; ShuffleStyle.FAVORITES -> R.string.shuffle_favorites; ShuffleStyle.FORGOTTEN -> R.string.shuffle_forgotten
    ShuffleStyle.SMOOTH -> R.string.shuffle_smooth
}

/** With its sign, which stays in front in right-to-left texts too. */
internal fun signed(value: Float, digits: Int): String {
    val number = String.format(Locale.ROOT, "%.${digits}f", abs(value))
    return "\u200E" + (if (number.toFloat() == 0f) "" else if (value < 0) "−" else "+") + number
}
internal fun decibels(gain: Float) = signed(gain, 1) + " dB"
internal fun hertz(frequency: Float): String =
    if (frequency >= 1000) String.format(Locale.ROOT, if (frequency % 1000 < 50) "%.0f kHz" else "%.1f kHz", frequency / 1000) else "${frequency.roundToInt()} Hz"
