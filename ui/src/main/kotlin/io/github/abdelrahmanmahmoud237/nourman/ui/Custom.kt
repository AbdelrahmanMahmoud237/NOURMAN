// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.LookPreset

/** What a row in a list of songs shows besides the title. */
enum class Column { COVER, NUMBER, ARTIST, ALBUM, PLAYS, TIME, FORMAT, TEMPO, ENERGY }
/** The parts of the open player. [LYRICS] is the current line, or what comes next while there are no lyrics. */
enum class Module { COVER, NAMES, TIMELINE, CONTROLS, LYRICS, QUEUE }
/** The buttons that control playback. */
enum class Control { SHUFFLE, PREVIOUS, SEEK_BACK, PLAY, SEEK_FORWARD, NEXT, REPEAT, FAVORITE }
/** The buttons at the top of the player. */
enum class Tool { SOUND, OUTPUTS, LOOK, VIBES, SIMILAR, LYRICS, QUEUE }

enum class GestureAction {
    NONE, SKIP, COLUMNS, PAGES, PLAY_NEXT, ADD_TO_QUEUE, FAVORITE, ADD_TO_PLAYLIST, VIBES, SIMILAR, SEEK_BACK, SEEK_FORWARD, PREVIOUS, NEXT, PLAY_PAUSE, OPEN_LYRICS, OPEN_QUEUE, OPEN_SOUND,
}

private val ForRows = listOf(GestureAction.NONE, GestureAction.PLAY_NEXT, GestureAction.ADD_TO_QUEUE, GestureAction.FAVORITE, GestureAction.ADD_TO_PLAYLIST, GestureAction.VIBES, GestureAction.SIMILAR)
private val ForCover = listOf(
    GestureAction.NONE, GestureAction.SEEK_BACK, GestureAction.SEEK_FORWARD, GestureAction.PREVIOUS, GestureAction.NEXT, GestureAction.PLAY_PAUSE,
    GestureAction.FAVORITE, GestureAction.SIMILAR, GestureAction.OPEN_LYRICS, GestureAction.OPEN_QUEUE, GestureAction.OPEN_SOUND,
)

/** When the app does without grain, fog, pictures behind the lists, and movement. [AUTO] follows the battery saver of the phone. */
enum class LowPower { AUTO, ON, OFF }

/** Movements the user can give another meaning. The first of [choices] is always to do nothing. Rows move towards the end of the line or its start. */
enum class Gesture(val choices: List<GestureAction>, val default: GestureAction) {
    ROW_TO_END(ForRows, GestureAction.PLAY_NEXT), ROW_TO_START(ForRows, GestureAction.ADD_TO_QUEUE),
    COVER_SWIPE(listOf(GestureAction.NONE, GestureAction.SKIP), GestureAction.SKIP),
    COVER_TAP_LEFT(ForCover, GestureAction.SEEK_BACK), COVER_TAP_RIGHT(ForCover, GestureAction.SEEK_FORWARD),
    COVER_HOLD(ForCover, GestureAction.NONE),
    MINI_SWIPE(listOf(GestureAction.NONE, GestureAction.SKIP), GestureAction.SKIP),
    GRID_PINCH(listOf(GestureAction.NONE, GestureAction.COLUMNS), GestureAction.COLUMNS),
    PAGE_SWIPE(listOf(GestureAction.NONE, GestureAction.PAGES), GestureAction.PAGES),
}

/** Things in the user's order, some of them hidden. All of them are always in [order]. */
data class Ordered<T : Enum<T>>(val order: List<T>, val hidden: Set<T> = emptySet()) {
    val shown: List<T> get() = order.filter { it !in hidden }

    /** Moves [item] by [steps] places, as far as there are any. */
    fun move(item: T, steps: Int): Ordered<T> {
        val from = order.indexOf(item)
        return copy(order = order.toMutableList().apply { add((from + steps).coerceIn(order.indices), removeAt(from)) })
    }
    fun toggle(item: T) = copy(hidden = if (item in hidden) hidden - item else hidden + item)

    /** Nothing if it is the [default]. So a default that gets better also reaches those who have changed something else. */
    fun encode(default: Ordered<T>) = if (this == default) "" else order.joinToString(",") { (if (it in hidden) "-" else "") + it.name }

    /** Reads [text] with this one as the default. Unknown names are left out, and what is missing goes behind its neighbor from here. */
    fun decode(text: String?): Ordered<T> {
        if (text.isNullOrEmpty()) return this
        val names = text.split(',').distinctBy { it.removePrefix("-") }
        val found = names.mapNotNull { name -> order.find { it.name == name.removePrefix("-") } }.toMutableList()
        val hidden = order.filterTo(HashSet()) { item -> if (item in found) "-${item.name}" in names else item in hidden }
        order.forEachIndexed { i, item -> if (item !in found) found.add(if (i == 0) 0 else found.indexOf(order[i - 1]) + 1, item) }
        return Ordered(found, hidden)
    }
}

/** Everything the user can change about the app as a whole, apart from sound. */
data class Custom(
    /** What differs from the design's [Look]. */
    val look: Map<String, String> = emptyMap(),
    val presets: List<LookPreset> = emptyList(),
    /** The first [BAR] shown ones are at the bottom of the screen, the others under More. */
    val tabs: Ordered<Tab> = Ordered(MainTabs + (Tab.entries - MainTabs.toSet())),
    val columns: Ordered<Column> = Ordered(Column.entries, setOf(Column.NUMBER, Column.PLAYS, Column.TEMPO, Column.ENERGY)),
    val modules: Ordered<Module> = Ordered(Module.entries, setOf(Module.QUEUE)),
    val controls: Ordered<Control> = Ordered(Control.entries, setOf(Control.SEEK_BACK, Control.SEEK_FORWARD, Control.FAVORITE)),
    val tools: Ordered<Tool> = Ordered(Tool.entries),
    val gestures: Map<Gesture, GestureAction> = emptyMap(),
    val lowPower: LowPower = LowPower.AUTO,
    /** How dense the background of widgets is, in percent. */
    val widgets: Int = 100,
) {
    val general: Look get() = Look().with(look)
    val bar: List<Tab> get() = tabs.shown.take(BAR)

    fun action(gesture: Gesture): GestureAction = gestures[gesture] ?: gesture.default

    fun encode(): Map<String, String> = mapOf(
        "look" to Look.encode(look),
        "presets" to presets.joinToString("\n") { preset -> (listOf(preset.name) + preset.changes.map { "${it.key}=${it.value}" }).joinToString("\t") },
        "tabs" to tabs.encode(DEFAULT.tabs), "columns" to columns.encode(DEFAULT.columns), "modules" to modules.encode(DEFAULT.modules),
        "controls" to controls.encode(DEFAULT.controls), "tools" to tools.encode(DEFAULT.tools),
        "gestures" to gestures.entries.joinToString(",") { "${it.key}=${it.value}" }, "power" to lowPower.name, "widgets" to "$widgets",
    )

    companion object {
        const val BAR = 5
        /** More do not fit beside each other. */
        const val MAX_CONTROLS = 6
        const val OWN = "own:"
        private val DEFAULT by lazy { Custom() }
        /** Rows had no covers at first. Version 0.9.0 saved this with any other change, so it does not mean that somebody wanted it. */
        private const val FIRST_COLUMNS = "-COVER,-NUMBER,ARTIST,ALBUM,-PLAYS,TIME,FORMAT,-TEMPO,-ENERGY"

        fun cleanName(name: String) = name.replace(Regex("\\s+"), " ").trim().take(40)

        /** Reads what [encode] wrote. It may come from a file, so nonsense must do no harm. */
        fun decode(saved: Map<String, String>): Custom {
            val d = Custom()
            // Passing through a look drops what makes no sense.
            fun changes(raw: Map<String, String>) = Look().with(raw).changesFrom(Look())
            val tabs = d.tabs.decode(saved["tabs"])
            val controls = d.controls.decode(saved["controls"]).let { it.copy(hidden = it.hidden - Control.PLAY) }
            return Custom(
                changes(Look.decode(saved["look"])),
                saved["presets"].orEmpty().lines().mapNotNull { line ->
                    val parts = line.split('\t')
                    val name = cleanName(parts[0]).ifEmpty { return@mapNotNull null }
                    LookPreset(OWN + name, name, changes(Look.decode(parts.drop(1).joinToString("\n"))))
                }.distinctBy { it.id },
                if (tabs.shown.isEmpty()) d.tabs else tabs,
                d.columns.decode(saved["columns"].takeUnless { it == FIRST_COLUMNS }), d.modules.decode(saved["modules"]),
                controls.copy(hidden = controls.hidden + (controls.shown - Control.PLAY).drop(MAX_CONTROLS - 1)), d.tools.decode(saved["tools"]),
                saved["gestures"].orEmpty().split(',').mapNotNull { text ->
                    val gesture = Gesture.entries.find { it.name == text.substringBefore('=') } ?: return@mapNotNull null
                    gesture.choices.find { it.name == text.substringAfter('=') }?.let { gesture to it }
                }.toMap(),
                LowPower.entries.find { it.name == saved["power"] } ?: d.lowPower, saved["widgets"]?.toIntOrNull()?.coerceIn(0, 100) ?: d.widgets,
            )
        }

        /** Ready-made looks. The app names them in the user's language. */
        val PRESETS: List<LookPreset> = listOf(
            LookPreset("eclipse", null, emptyMap()),
            LookPreset("tide", null, Look.decode("surface=071013\nraised=0D191D\nline=24383F\nmuted=94A9B0\naccent=4CC9E0\nfogColor=7FC4D6\nbackdrop=GRADIENT\ngradient=160 0:123240 45:0A1A20 100:060D10")),
            LookPreset("ember", null, Look.decode("surface=0D0907\nraised=17110D\nline=3A2D24\ntext=F6EFE8\nmuted=B4A598\naccent=FFB454\nfogColor=E8A46A\nnoise=80")),
            LookPreset("ink", null, Look.decode("surface=000000\nraised=000000\nline=4A4A4A\ntext=FFFFFF\nmuted=C4C4C4\naccent=F4E04D\nnoise=0\nfog=0\nicons=BOLD\ncorner=0")),
            LookPreset("daylight", null, Look.decode("surface=E6E8EA\nraised=F4F5F6\nline=B7BCC2\ntext=14171A\nmuted=4A5159\naccent=B3261E\nfogColor=FFFFFF\nnoise=30")),
        )
    }
}

internal val MainTabs = listOf(Tab.HOME, Tab.SONGS, Tab.ALBUMS, Tab.ARTISTS, Tab.PLAYLISTS, Tab.VIBES, Tab.LISTENING)
