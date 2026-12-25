// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Align
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Backdrop
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Highlight
import io.github.abdelrahmanmahmoud237.nourman.lyrics.LyricsStyle
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Motion
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineAbove
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import java.util.Locale
import kotlin.math.roundToInt

/** Changes how lyrics look, for all songs or only this one, while the lyrics above show the outcome. */
@Composable
internal fun LookPanel(model: LyricsViewModel, ui: LyricsUi, modifier: Modifier, onClose: () -> Unit) {
    val fonts by model.fonts.collectAsStateWithLifecycle()
    // A song with a look of its own is edited itself, otherwise the changes would not show.
    var thisSong by rememberSaveable(ui.songId) { mutableStateOf(ui.hasOwnLook) }
    val style = (if (thisSong) ui.look?.style else null) ?: ui.general
    fun set(style: LyricsStyle) = model.send(LyricsAction.SetLook(style, thisSong))
    val picker = rememberLauncherForActivityResult(OpenDocument()) { it?.let { uri -> model.send(LyricsAction.ImportFont(uri, thisSong)) } }
    Column(modifier.background(Nour.colors.raised).lineAbove()) {
        Row(Modifier.fillMaxWidth().lineBelow().padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Choice(stringResource(R.string.all_songs), !thisSong) { thisSong = false }
            if (ui.songId != null) Choice(stringResource(R.string.this_song), thisSong) { thisSong = true }
            Box(Modifier.weight(1f))
            IconButton(Icons.Close, stringResource(R.string.close), onClick = onClose)
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            item {
                Choices(R.string.look_font) {
                    for (font in LyricsStyle.FONTS + fonts) Choice(name(font), style.font == font) { set(style.copy(font = font)) }
                    TextButton(stringResource(R.string.import_font), icon = Icons.Add) { picker.launch(arrayOf("*/*")) }
                    if (style.font in fonts) TextButton(stringResource(R.string.remove_font, name(style.font))) {
                        val font = style.font
                        set(style.copy(font = LyricsStyle.FONTS[0]))
                        model.send(LyricsAction.RemoveFont(font))
                    }
                }
            }
            item { Slider(R.string.look_size, style.size, LyricsStyle.SIZES, 1, "sp") { set(style.copy(size = it)) } }
            item { Slider(R.string.look_weight, style.weight, LyricsStyle.WEIGHTS, 100, "") { set(style.copy(weight = it)) } }
            item { Slider(R.string.look_spacing, style.spacing, LyricsStyle.SPACINGS, 5, "%") { set(style.copy(spacing = it)) } }
            item { Slider(R.string.look_gap, style.gap, LyricsStyle.GAPS, 2, "dp") { set(style.copy(gap = it)) } }
            item { Slider(R.string.look_tracking, style.tracking, LyricsStyle.TRACKINGS, 1, "%") { set(style.copy(tracking = it)) } }
            item {
                Choices(R.string.look_align) {
                    for (align in Align.entries) Choice(stringResource(align.label), style.align == align) { set(style.copy(align = align)) }
                }
            }
            item {
                Choices(R.string.look_highlight) {
                    for (highlight in Highlight.entries) Choice(stringResource(highlight.label), style.highlight == highlight) { set(style.copy(highlight = highlight)) }
                }
            }
            item { Colors(R.string.look_current, style.current, Lights) { set(style.copy(current = it)) } }
            item { Colors(R.string.look_sung, style.sung, Accents) { set(style.copy(sung = it)) } }
            item { Colors(R.string.look_others, style.others, Lights) { set(style.copy(others = it)) } }
            item {
                Choices(R.string.look_motion) {
                    for (motion in Motion.entries) Choice(stringResource(motion.label), style.motion == motion) { set(style.copy(motion = motion)) }
                }
            }
            item {
                Choices(R.string.look_backdrop) {
                    for (backdrop in Backdrop.entries) Choice(stringResource(backdrop.label), style.backdrop == backdrop) { set(style.copy(backdrop = backdrop)) }
                }
            }
            if (style.backdrop == Backdrop.COLOR || style.highlight == Highlight.BLOCK)
                item { Colors(R.string.look_background, style.background, Darks) { set(style.copy(background = it)) } }
            item {
                Slider(R.string.look_delay, ui.delayMs, -1000..1000, 50, "ms") { model.send(LyricsAction.SetDelay(it)) }
                Text(stringResource(R.string.look_delay_help), Modifier.padding(horizontal = 20.dp), Nour.type.small, Nour.colors.muted, lines = 4)
            }
            item {
                TextButton(stringResource(if (thisSong) R.string.reset_this_song else R.string.reset_look), Modifier.padding(20.dp)) {
                    model.send(LyricsAction.ResetLook(thisSong))
                }
            }
        }
    }
}

internal val Lights = listOf(0xFFF2F3F4, 0xFFD5D7DA, 0xFFA0A5AC, 0xFFFFE9C9, 0xFFFFD6CF, 0xFFCFE6FF, 0xFFD3F5DF, 0xFFE4DAFF).map { it.toInt() }
internal val Accents = listOf(0xFFFF6B57, 0xFFFFB454, 0xFFF4E04D, 0xFF63D68B, 0xFF4CC9E0, 0xFF7FA6FF, 0xFFC08BFF, 0xFFFF7EB6).map { it.toInt() }
internal val Darks = listOf(0xFF08090A, 0xFF000000, 0xFF1A0F12, 0xFF1B1409, 0xFF0B1712, 0xFF0A1420, 0xFF150F22, 0xFF22262B).map { it.toInt() }

@Composable
internal fun name(font: String) = when (font) {
    "grotesk" -> "Hanken Grotesk"
    "mono" -> "DM Mono"
    "sans" -> stringResource(R.string.font_sans)
    "serif" -> stringResource(R.string.font_serif)
    else -> font.removePrefix(LyricsStyle.FILE).substringBeforeLast('.')
}

/** One of several. */
@Composable
internal fun Choice(label: String, active: Boolean, onClick: () -> Unit) {
    val colors = Nour.colors
    Box(
        Modifier.border(1.dp, if (active) colors.text else colors.line, Nour.shape).clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = active }.height(48.dp).widthIn(min = 48.dp).padding(horizontal = 14.dp), Alignment.Center,
    ) { Text(label, style = Nour.type.small, color = if (active) colors.text else colors.muted) }
}

@Composable
internal fun Choices(title: Int, content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), Arrangement.spacedBy(8.dp),
) {
    Text(stringResource(title), Modifier.semantics { heading() }, Nour.type.small, Nour.colors.muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** A value between two ends. The mark stays under the finger, and the buttons move it by single steps. */
@Composable
internal fun Slider(title: Int, value: Int, range: IntRange, step: Int, unit: String, onChange: (Int) -> Unit) =
    Slider(stringResource(title), value, range, step, { "$it $unit".trim() }, onChange)

/** [text] writes a value out. */
@Composable
internal fun Slider(label: String, value: Int, range: IntRange, step: Int, text: @Composable (Int) -> String, onChange: (Int) -> Unit) {
    val change by rememberUpdatedState(onChange)
    var held by remember { mutableFloatStateOf(-1f) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun at(fraction: Float) = (range.first + ((range.last - range.first) * fraction / step).roundToInt() * step).coerceIn(range)
    val shown = if (held >= 0) at(held) else value
    val written = text(shown)
    val colors = Nour.colors
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp)) {
        Row(Modifier.padding(end = 12.dp)) {
            Text(label, Modifier.weight(1f), Nour.type.small, colors.muted)
            Text(written, style = Nour.type.mono)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).height(48.dp).semantics {
                    contentDescription = label
                    stateDescription = written
                    progressBarRangeInfo = ProgressBarRangeInfo(shown.toFloat(), range.first.toFloat()..range.last.toFloat(), (range.last - range.first) / step - 1)
                    setProgress { change((it.roundToInt()).coerceIn(range)); true }
                }.pointerInput(range) {
                    fun fraction(x: Float) = (x / size.width).coerceIn(0f, 1f).let { if (rtl) 1 - it else it }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { pointer, _ -> pointer.consume() }
                        if (drag != null) {
                            held = fraction(drag.position.x)
                            var last = at(held)
                            change(last)
                            horizontalDrag(drag.id) {
                                held = fraction(it.position.x)
                                it.consume()
                                if (at(held) != last) { last = at(held); change(last) }
                            }
                            held = -1f
                        } else if (currentEvent.changes.firstOrNull { it.id == down.id }?.changedToUp() == true) change(at(fraction(down.position.x)))
                    }
                }.drawBehind {
                    val h = 2.dp.toPx()
                    val part = if (held >= 0) held else (value - range.first).toFloat() / (range.last - range.first)
                    val x = size.width * if (rtl) 1 - part else part
                    drawRect(colors.line, Offset(0f, (size.height - h) / 2), Size(size.width, h))
                    drawRect(if (held >= 0) colors.accent else colors.text, Offset((x - h).coerceIn(0f, size.width - 2 * h), size.height / 2 - 9.dp.toPx()), Size(2 * h, 18.dp.toPx()))
                },
            )
            IconButton(Icons.Remove, stringResource(R.string.less_of, label), enabled = value > range.first) { onChange((value - step).coerceIn(range)) }
            IconButton(Icons.Add, stringResource(R.string.more_of, label), enabled = value < range.last) { onChange((value + step).coerceIn(range)) }
        }
    }
}

/** A few colors that fit, a field for any other, and sliders to mix one. */
@Composable
internal fun Colors(title: Int, value: Int, choices: List<Int>, onChange: (Int) -> Unit) {
    fun hex(color: Int) = String.format(Locale.ROOT, "%06X", color and 0xFFFFFF)
    var mixing by remember { mutableStateOf(false) }
    Column {
        Choices(title) {
            val outline = Nour.colors
            for (color in choices) {
                val code = "#" + hex(color)
                Box(
                    Modifier.size(48.dp).clickable(role = Role.RadioButton) { onChange(color) }.semantics { contentDescription = code; selected = color == value }
                        .border(if (color == value) 2.dp else 1.dp, if (color == value) outline.text else outline.line, Nour.shape).padding(5.dp).background(Color(color)),
                )
            }
            var text by remember(value) { mutableStateOf(hex(value)) }
            val label = stringResource(R.string.color_code, stringResource(title))
            Row(Modifier.border(1.dp, outline.line, Nour.shape).height(48.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Box(Modifier.size(16.dp).background(Color(value)))
                // A color code reads from left to right in every language.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("#", style = Nour.type.mono, color = outline.muted)
                    BasicTextField(
                        text, {
                            text = it.trim().removePrefix("#").filter { c -> c.isDigit() || c.uppercaseChar() in 'A'..'F' }.take(6).uppercase(Locale.ROOT)
                            if (text.length == 6) text.toInt(16).or(0xFF shl 24).let { color -> if (color != value) onChange(color) }
                        },
                        Modifier.width(64.dp * LocalDensity.current.fontScale).height(48.dp).semantics { contentDescription = label }, textStyle = Nour.type.mono.copy(color = outline.text), singleLine = true,
                        cursorBrush = SolidColor(outline.accent), decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) { field() } },
                    )
                } }
            }
            TextButton(stringResource(R.string.mix_color), active = mixing) { mixing = !mixing }
        }
        if (mixing) {
            // Hue and saturation are kept here, because gray and black have none.
            var hsv by remember { mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(value, it) }) }
            if (android.graphics.Color.HSVToColor(hsv) != value) hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(value, it) }
            fun put(i: Int, part: Float) { hsv = hsv.clone().also { it[i] = part }; onChange(android.graphics.Color.HSVToColor(hsv)) }
            Slider(R.string.hue, hsv[0].roundToInt(), 0..360, 1, "°") { put(0, it.toFloat()) }
            Slider(R.string.saturation, (hsv[1] * 100).roundToInt(), 0..100, 1, "%") { put(1, it / 100f) }
            Slider(R.string.brightness, (hsv[2] * 100).roundToInt(), 0..100, 1, "%") { put(2, it / 100f) }
        }
    }
}

private val Align.label get() = when (this) { Align.START -> R.string.align_start; Align.CENTER -> R.string.align_center; Align.END -> R.string.align_end }
private val Highlight.label get() = when (this) {
    Highlight.WORDS -> R.string.highlight_words; Highlight.MARKER -> R.string.highlight_marker; Highlight.BLOCK -> R.string.highlight_block
}
private val Motion.label get() = when (this) { Motion.GLIDE -> R.string.motion_glide; Motion.FADE -> R.string.motion_fade; Motion.NONE -> R.string.motion_none }
private val Backdrop.label get() = when (this) {
    Backdrop.NIGHT -> R.string.backdrop_night; Backdrop.COVER -> R.string.backdrop_cover; Backdrop.COLOR -> R.string.backdrop_color
}
