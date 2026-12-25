// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.Page
import io.github.abdelrahmanmahmoud237.nourman.library.PageKind
import io.github.abdelrahmanmahmoud237.nourman.lyrics.LyricsStyle
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Backdrop
import io.github.abdelrahmanmahmoud237.nourman.theme.Contrast
import io.github.abdelrahmanmahmoud237.nourman.theme.Density
import io.github.abdelrahmanmahmoud237.nourman.theme.Gradient
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.IconStyle
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.LookPreset
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import io.github.abdelrahmanmahmoud237.nourman.theme.Stop
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.calm
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import io.github.abdelrahmanmahmoud237.nourman.theme.nightSky
import io.github.abdelrahmanmahmoud237.nourman.theme.rememberEntrance
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** What is being designed: the whole app if [pages] is empty, otherwise one of these. Each takes from those before it what it does not change. */
data class Target(val pages: List<Page> = emptyList(), val name: String? = null) {
    companion object {
        /** Without this, a sheet that was open for one album would come back changing the whole app. */
        val Saver = listSaver<Target, String?>({ target -> listOf(target.name) + target.pages.flatMap { listOf(it.kind.name, it.key) } }) { saved ->
            Target(saved.drop(1).chunked(2).map { (kind, key) -> Page(PageKind.valueOf(kind!!), key!!) }, saved[0])
        }
    }
}

private enum class Part { LOOK, LAYOUT, GESTURES, BACKUP }

/** A picture that is being cut, as a cover or as a background. */
private class Cutting(val picture: Bitmap, val cover: Boolean)

/** Changes how the app looks and is arranged. Everything applies at once; the preview shows it even where text can no longer be read. */
@Composable
internal fun CustomizeScreen(appearance: Appearance, backup: Backup, connection: PlayerConnection, target: Target, sheet: SheetState) {
    var part by remember(target) { mutableStateOf(Part.LOOK) }
    var level by remember(target) { mutableIntStateOf(target.pages.lastIndex) }
    val pages = remember(target, level) { target.pages.take(level + 1) }
    val page = pages.lastOrNull()
    val custom = LocalCustom.current
    val theme by rememberTheme(appearance, pages, designing = true)
    val basis by remember(pages) { appearance.look(pages.dropLast(1)) }.collectAsState(null)
    val styles by remember { appearance.pages }.collectAsState(emptyMap())
    val shown = theme ?: return
    val look = shown.look
    val scope = rememberCoroutineScope()

    // Steps back, for as long as the same thing is being edited. A finger that keeps moving makes one step.
    val steps = remember(page) { mutableStateListOf<Map<String, String>>() }
    var lastChange by remember(page) { mutableLongStateOf(0) }
    fun put(changes: Map<String, String>) = if (page == null) appearance.update { it.copy(look = changes) } else appearance.setPageLook(page, changes)
    fun change(changes: Map<String, String>) {
        val now = SystemClock.uptimeMillis()
        if (now - lastChange > 700) steps += if (page == null) custom.look else styles[page]?.look.orEmpty()
        lastChange = now
        put(changes)
    }
    fun set(new: Look) { change(new.changesFrom(if (page == null) Look() else basis ?: return)) }

    var cutting by remember { mutableStateOf<Cutting?>(null) }
    var unreadable by remember(target, part) { mutableStateOf(false) }
    var forCover by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch { appearance.open(uri).let { if (it == null) unreadable = true else { unreadable = false; cutting = Cutting(it, forCover) } } }
    }
    fun pick(cover: Boolean) { forCover = cover; picker.launch(arrayOf("image/*")) }

    val behind by produceState(emptyList<Int>(), look.image, look.backdrop) {
        value = look.image?.takeIf { look.backdrop == Backdrop.IMAGE }?.let { appearance.colors(it) }.orEmpty()
    }
    val problems = remember(look, behind) { Contrast.check(look, behind) }
    // The controls themselves must stay readable whatever the colors are, and lie on a calm background.
    val calm by appearance.isCalm.collectAsStateWithLifecycle()
    val safe = remember(look, calm) { Contrast.fix(look.copy(backdrop = Backdrop.PLAIN)).let { if (calm) it.calm() else it } }

    NourTheme(safe, shown.type) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().nightSky(fogTop = (-120).dp, fog = 0.16f).statusBarsPadding().navigationBarsPadding().sidesPadding()) {
                Row(Modifier.fillMaxWidth().dragsSheet(sheet).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(Icons.Down, stringResource(R.string.close), onClick = sheet::close)
                    Text(
                        target.name ?: stringResource(if (page == null) R.string.customize else R.string.look_of_page),
                        Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() }, Nour.type.large,
                    )
                    if (part == Part.LOOK) IconButton(Icons.Undo, stringResource(R.string.undo), enabled = steps.isNotEmpty()) { put(steps.removeAt(steps.lastIndex)); lastChange = 0 }
                }
                // A page that takes from no other has nothing to choose here.
                if (target.pages.size != 1) FlowRow(
                    Modifier.fillMaxWidth().dragsSheet(sheet).lineBelow().padding(start = 20.dp, end = 20.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp),
                ) {
                    if (target.pages.isEmpty()) for (each in Part.entries) Choice(stringResource(each.label), part == each) { part = each }
                    else target.pages.forEachIndexed { i, each ->
                        // A playlist can lie in several folders, which all have the same kind.
                        val name = if (each.kind == PageKind.PLAYLIST && i < target.pages.lastIndex) stringResource(R.string.folder_above, target.pages.lastIndex - i) else stringResource(each.kind.label)
                        Choice(name, level == i) { level = i }
                    }
                }
                // The preview stays in place, unless that leaves too little room: on a turned phone, or above a keyboard.
                val density = LocalDensity.current
                val height = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
                val ime = WindowInsets.ime
                val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
                val top: @Composable () -> Unit = {
                    Column {
                        Preview(shown, connection)
                        Warning(problems) { set(Contrast.fix(look, behind, ofPage = page != null)) }
                    }
                }
                if (part == Part.LOOK && height >= 480.dp && !(typing && height < 720.dp)) top()
                key(part, page) {
                    val list = rememberLazyListState()
                    val entrance = rememberEntrance(sheet.hasCome())
                    LazyColumn(Modifier.weight(1f).nestedScroll(sheet.listConnection), list, WindowInsets.ime.asPaddingValues()) {
                        if (part == Part.LOOK && height < 480.dp) item { top() }
                        when (part) {
                            Part.LOOK -> arriving(entrance) {
                                look(
                                    appearance, page, look, ::set, custom, styles[page]?.image, unreadable, ::pick,
                                    onRemoveCover = { scope.launch { appearance.setCover(page!!, null, connection) } }, onPreset = ::change,
                                    onReset = { change(emptyMap()) },
                                )
                            }
                            // Its rows can be dragged and place themselves.
                            Part.LAYOUT -> layout(appearance, custom, list)
                            Part.GESTURES -> arriving(entrance) { gestures(appearance, custom) }
                            Part.BACKUP -> arriving(entrance, Arrivals.Rise) { item { BackupPanel(appearance, backup) } }
                        }
                    }
                }
            }
            cutting?.let { cut ->
                BackHandler { cutting = null }
                val window = LocalWindowInfo.current.containerSize
                CropScreen(cut.picture, if (cut.cover) 1f else minOf(window.width, window.height).toFloat() / maxOf(window.width, window.height), onCancel = { cutting = null }) { area ->
                    cutting = null
                    scope.launch {
                        val name = appearance.keep(cut.picture, area, if (cut.cover) Appearance.COVER_PIXELS else Appearance.BACKGROUND_PIXELS)
                        if (name == null) unreadable = true
                        else if (cut.cover) appearance.setCover(page!!, name, connection)
                        else set(look.copy(backdrop = Backdrop.IMAGE, image = name))
                    }
                }
            }
        }
    }
}

private val Part.label get() = when (this) {
    Part.LOOK -> R.string.part_look; Part.LAYOUT -> R.string.part_layout; Part.GESTURES -> R.string.part_gestures; Part.BACKUP -> R.string.part_backup
}

/** The look as it is, with the song that plays, if there is one. */
@Composable
private fun Preview(theme: Theme, connection: PlayerConnection) = NourTheme(theme.look, theme.type, theme.picture) {
    val player by connection.state.collectAsStateWithLifecycle()
    val label = stringResource(R.string.preview)
    val colors = Nour.colors
    Column(Modifier.fillMaxWidth().clipToBounds().nightSky(fogTop = (-90).dp, fog = 0.2f).lineBelow().semantics(mergeDescendants = true) { contentDescription = label }) {
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(player.current?.title ?: stringResource(R.string.sample_text), style = Nour.type.display.copy(fontSize = Nour.type.display.fontSize * 0.6f, lineHeight = Nour.type.display.lineHeight * 0.65f))
                Text(player.current?.artist ?: stringResource(R.string.sample_muted), color = colors.muted)
            }
            Box(Modifier.size(48.dp).border(1.dp, colors.accent, Nour.shape), Alignment.Center) { Icon(Icons.Play, colors.accent) }
        }
        Row(
            Modifier.fillMaxWidth().height(Nour.row - 12.dp).drawBehind {
                drawRect(colors.raised)
                drawRect(colors.line, size = Size(size.width, 1.dp.toPx()))
                drawRect(colors.accent, size = Size(size.width * 0.4f, 2.dp.toPx()))
            }.padding(horizontal = 20.dp),
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.sample_raised), Modifier.weight(1f), Nour.type.small, colors.muted)
            Icon(Icons.Heart, colors.text)
            Icon(Icons.Queue, colors.text)
            Text("12:34", style = Nour.type.mono)
        }
    }
}

@Composable
private fun Warning(problems: List<Contrast.Problem>, onFix: () -> Unit) {
    if (problems.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().background(Nour.colors.raised).lineBelow().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            for (problem in problems) {
                val name = when (problem.part) { Contrast.Part.TEXT -> R.string.color_text; Contrast.Part.MUTED -> R.string.color_muted; Contrast.Part.ACCENT -> R.string.color_accent }
                Text(stringResource(R.string.hard_to_read, stringResource(name), String.format(Locale.ROOT, "%.1f", problem.ratio)), style = Nour.type.small, lines = 2)
            }
            Help(stringResource(R.string.hard_to_read_help))
        }
        TextButton(stringResource(R.string.repair), onClick = onFix)
    }
}

private fun LazyListScope.look(
    appearance: Appearance, page: Page?, look: Look, set: (Look) -> Unit, custom: Custom, cover: String?, unreadable: Boolean, onPick: (cover: Boolean) -> Unit,
    onRemoveCover: () -> Unit, onPreset: (Map<String, String>) -> Unit, onReset: () -> Unit,
) {
    if (unreadable) item { Text(stringResource(R.string.picture_unreadable), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Nour.colors.accent, lines = 2) }
    if (page == null) item {
        Choices(R.string.low_power) {
            for (each in LowPower.entries) Choice(stringResource(each.label), custom.lowPower == each) { appearance.update { it.copy(lowPower = each) } }
        }
        Help(stringResource(R.string.low_power_help), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
    }
    if (page == null) item { Presets(appearance, custom, onPreset) }
    else {
        item { Help(stringResource(R.string.look_of_page_help), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) }
        if (page.kind != PageKind.PLAYLIST) item {
            Choices(R.string.own_picture) {
                if (cover != null) Box(Modifier.size(104.dp)) { Cover(cover, Covers.Size.SMALL) }
                TextButton(stringResource(R.string.choose_picture), icon = Icons.Picture) { onPick(true) }
                if (cover != null) TextButton(stringResource(R.string.remove), onClick = onRemoveCover)
            }
            Help(stringResource(R.string.own_picture_help), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
        }
    }
    item { Colors(R.string.color_accent, look.accent, Accents) { set(look.copy(accent = it)) } }
    item {
        Choices(R.string.look_backdrop) {
            for (each in Backdrop.entries) Choice(stringResource(each.label), look.backdrop == each) {
                if (each == Backdrop.IMAGE && look.image == null) onPick(false) else set(look.copy(backdrop = each))
            }
        }
    }
    if (look.backdrop == Backdrop.GRADIENT) {
        item { GradientEditor(look.gradient) { set(look.copy(gradient = it)) } }
        item { Slider(R.string.gradient_angle, look.gradient.angle, 0..360, 5, "°") { set(look.copy(gradient = look.gradient.copy(angle = it))) } }
    }
    if (look.backdrop == Backdrop.IMAGE) {
        item { TextButton(stringResource(R.string.choose_picture), Modifier.padding(start = 20.dp, top = 12.dp), Icons.Picture) { onPick(false) } }
        item { Slider(R.string.picture_dim, look.dim, 0..100, 5, "%") { set(look.copy(dim = it)) } }
    }
    item { Colors(R.string.color_surface, look.surface, Darks) { set(look.copy(surface = it)) } }
    item { Slider(R.string.noise, look.noise, 0..100, 5, "%") { set(look.copy(noise = it)) } }
    item { Slider(R.string.fog, look.fog, 0..100, 5, "%") { set(look.copy(fog = it)) } }
    item {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.light), Modifier.semantics { heading() })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(stringResource(R.string.light_of_covers), look.lit) { set(look.copy(lit = true)) }
                Choice(stringResource(R.string.light_own), !look.lit) { set(look.copy(lit = false)) }
            }
            Help(stringResource(R.string.light_help))
        }
    }
    if (!look.lit) item { Colors(R.string.color_fog, look.fogColor, Lights) { set(look.copy(fogColor = it)) } }
    if (page == null) {
        item { Colors(R.string.color_text, look.text, Lights) { set(look.copy(text = it)) } }
        item { Colors(R.string.color_muted, look.muted, Lights) { set(look.copy(muted = it)) } }
        item { Colors(R.string.color_raised, look.raised, Darks) { set(look.copy(raised = it)) } }
        item { Colors(R.string.color_line, look.line, Darks) { set(look.copy(line = it)) } }
        item { FontChoice(appearance, look.font) { set(look.copy(font = it)) } }
        item {
            Choices(R.string.density) { for (each in Density.entries) Choice(stringResource(each.label), look.density == each) { set(look.copy(density = each)) } }
        }
        item { Slider(R.string.corners, look.corner, Look.CORNERS, 1, "dp") { set(look.copy(corner = it)) } }
        item {
            Choices(R.string.icon_style) { for (each in IconStyle.entries) Choice(stringResource(each.label), look.icons == each) { set(look.copy(icons = each)) } }
        }
    }
    item { TextButton(stringResource(if (page == null) R.string.reset_look else R.string.reset_page), Modifier.padding(20.dp), onClick = onReset) }
}

@Composable
private fun Presets(appearance: Appearance, custom: Custom, onPreset: (Map<String, String>) -> Unit) {
    var naming by remember { mutableStateOf(false) }
    val active = (Custom.PRESETS + custom.presets).find { it.changes == custom.look }
    Choices(R.string.presets) {
        for (preset in Custom.PRESETS + custom.presets) Choice(preset.name ?: stringResource(preset.label), preset == active) { onPreset(preset.changes) }
        if (active == null && !naming) TextButton(stringResource(R.string.save_preset), icon = Icons.Add) { naming = true }
        if (active?.name != null) TextButton(stringResource(R.string.remove_font, active.name.orEmpty())) { appearance.update { it.copy(presets = it.presets - active) } }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            SearchField("", stringResource(R.string.name), Modifier.weight(1f)) { name = it }
            TextButton(stringResource(if (name.isBlank()) R.string.cancel else R.string.save)) {
                val clean = Custom.cleanName(name)
                if (clean.isNotEmpty()) appearance.update { now -> now.copy(presets = now.presets.filter { it.name != clean } + LookPreset(Custom.OWN + clean, clean, now.look)) }
                naming = false
            }
        }
    }
}

private val LookPreset.label get() = when (id) {
    "tide" -> R.string.look_tide; "ember" -> R.string.look_ember; "ink" -> R.string.look_ink; "daylight" -> R.string.look_daylight; else -> R.string.look_eclipse
}

@Composable
private fun FontChoice(appearance: Appearance, font: String, onChange: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val imported by produceState(emptyList<String>(), version) { value = appearance.fonts.imported() }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val name = appearance.fonts.import(uri)
            failed = name == null
            version++
            if (name != null) onChange(name)
        }
    }
    Choices(R.string.look_font) {
        for (each in Look.FONTS + imported) Choice(name(each), font == each) { onChange(each) }
        TextButton(stringResource(R.string.import_font), icon = Icons.Add) { picker.launch(arrayOf("*/*")) }
        if (font.startsWith(LyricsStyle.FILE)) TextButton(stringResource(R.string.remove_font, name(font))) {
            onChange(Look.FONTS[0])
            scope.launch { appearance.fonts.remove(font); version++ }
        }
    }
    if (failed) NoticeText(Notice.FONT_UNREADABLE, Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
}

/** The gradient lies flat here, with a mark for each color. Marks follow the finger; tapping one selects it. */
@Composable
private fun GradientEditor(gradient: Gradient, onChange: (Gradient) -> Unit) {
    var picked by remember { mutableIntStateOf(0) }
    val index = picked.coerceIn(gradient.stops.indices)
    val now by rememberUpdatedState(gradient)
    val send by rememberUpdatedState(onChange)
    // Runs the way the slider below it does.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    /** Marks stay in order: one that is moved stops at its neighbors. */
    fun place(i: Int, at: Int) {
        val stops = now.stops
        val range = (stops.getOrNull(i - 1)?.at ?: 0)..(stops.getOrNull(i + 1)?.at ?: 100)
        send(now.copy(stops = stops.mapIndexed { n, stop -> if (n == i) stop.copy(at = at.coerceIn(range)) else stop }))
    }
    val colors = Nour.colors
    val label = stringResource(R.string.backdrop_gradient)
    Column(Modifier.padding(top = 12.dp)) {
        Box(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(56.dp).semantics { contentDescription = label }.pointerInput(rtl) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun at(x: Float) = (x / size.width * 100).roundToInt().coerceIn(0, 100).let { if (rtl) 100 - it else it }
                    val start = at(down.position.x)
                    val i = now.stops.indices.minBy { abs(now.stops[it].at - start) }
                    picked = i
                    horizontalDrag(down.id) { it.consume(); place(i, at(it.position.x)) }
                }
            }.drawBehind {
                val bar = Size(size.width, 32.dp.toPx())
                val marks = gradient.stops.map { (if (rtl) 100 - it.at else it.at) / 100f to Color(it.color) }
                drawRect(Brush.horizontalGradient(*(if (rtl) marks.reversed() else marks).toTypedArray()), size = bar)
                drawRect(colors.line, size = bar, style = Stroke(1.dp.toPx()))
                marks.forEachIndexed { i, (at, color) ->
                    val w = (if (i == index) 14 else 8).dp.toPx()
                    val x = (size.width * at - w / 2).coerceIn(0f, size.width - w)
                    drawRect(color, Offset(x, bar.height - 4.dp.toPx()), Size(w, 24.dp.toPx()))
                    drawRect(if (i == index) colors.text else colors.muted, Offset(x, bar.height - 4.dp.toPx()), Size(w, 24.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                }
            },
        )
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.gradient_color, index + 1, gradient.stops.size), Modifier.weight(1f), Nour.type.small)
            // The same as tapping the marks.
            IconButton(Icons.Back, stringResource(R.string.previous_color), enabled = index > 0) { picked = index - 1 }
            IconButton(Icons.Forward, stringResource(R.string.next_color), enabled = index < gradient.stops.lastIndex) { picked = index + 1 }
            IconButton(Icons.Remove, stringResource(R.string.remove_color), enabled = gradient.stops.size > Gradient.STOPS.first) {
                onChange(gradient.copy(stops = gradient.stops.filterIndexed { i, _ -> i != index }))
            }
            IconButton(Icons.Add, stringResource(R.string.add_color), enabled = gradient.stops.size < Gradient.STOPS.last) {
                // Between this one and the next, or before the last, in the color that is there already.
                val left = index.coerceAtMost(gradient.stops.lastIndex - 1)
                val at = (gradient.stops[left].at + gradient.stops[left + 1].at) / 2
                onChange(gradient.copy(stops = gradient.stops.toMutableList().apply { add(left + 1, Stop(at, gradient.colorAt(at.toFloat()))) }))
                picked = left + 1
            }
        }
        val stop = gradient.stops[index]
        Slider(R.string.position, stop.at, 0..100, 1, "%") { place(index, it) }
        Colors(R.string.color, stop.color, Darks) { color -> onChange(gradient.copy(stops = gradient.stops.mapIndexed { i, old -> if (i == index) old.copy(color = color) else old })) }
    }
}
