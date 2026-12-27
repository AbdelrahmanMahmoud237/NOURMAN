// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.theme.Contrast
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.LookPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomTest {
    @Test fun everythingComesBackFromItsText() {
        val custom = Custom(
            mapOf("accent" to "00FF00", "font" to "file:a b.ttf"), listOf(LookPreset("own:My look", "My look", mapOf("fog" to "0", "gradient" to "10 0:000000 100:FFFFFF"))),
            tabs = Custom().tabs.move(Tab.FOLDERS, -9).toggle(Tab.SONGS), columns = Custom().columns.toggle(Column.COVER).move(Column.ALBUM, -1),
            modules = Custom().modules.move(Module.CONTROLS, -2), controls = Custom().controls.toggle(Control.FAVORITE), tools = Custom().tools.toggle(Tool.SOUND),
            gestures = mapOf(Gesture.COVER_HOLD to GestureAction.PLAY_PAUSE, Gesture.ROW_TO_END to GestureAction.NONE), lowPower = LowPower.OFF, widgets = 60,
        )
        assertEquals(custom, Custom.decode(custom.encode()))
        assertEquals(Custom(), Custom.decode(Custom().encode()))
        assertEquals(Custom(), Custom.decode(emptyMap()))
        assertEquals(listOf(Tab.FOLDERS, Tab.HOME, Tab.ALBUMS, Tab.ARTISTS, Tab.PLAYLISTS), custom.bar)
        assertEquals(GestureAction.PLAY_PAUSE, custom.action(Gesture.COVER_HOLD))
        assertEquals(GestureAction.ADD_TO_QUEUE, custom.action(Gesture.ROW_TO_START))
    }

    @Test fun nonsenseDoesNoHarm() {
        val none = Tab.entries.joinToString(",") { "-$it" }
        val custom = Custom.decode(
            mapOf(
                "tabs" to none, "controls" to Control.entries.joinToString(",") { "-$it" }, "gestures" to "ROW_TO_END=SKIP,X=Y,,COVER_HOLD=NEXT",
                "columns" to "TIME,TIME,NOPE,-ARTIST", "look" to "accent=zzz\nimage=../x", "presets" to "\n \tx=y\nA\tfog=9999", "widgets" to "900",
            ),
        )
        assertEquals("at least one list must be left", Custom().tabs, custom.tabs)
        assertEquals("the play button stays", listOf(Control.PLAY), custom.controls.shown)
        assertEquals(mapOf(Gesture.COVER_HOLD to GestureAction.NEXT), custom.gestures)
        assertEquals(Column.entries.toSet(), custom.columns.order.toSet())
        assertEquals(Column.entries.size, custom.columns.order.size)
        assertTrue(Column.ARTIST in custom.columns.hidden)
        assertEquals(emptyMap<String, String>(), custom.look)
        assertEquals(100, custom.widgets)
        assertEquals(listOf(LookPreset("own:A", "A", mapOf("fog" to "100"))), custom.presets)
        assertTrue(Custom.decode(mapOf("controls" to Control.entries.joinToString(","))).controls.shown.let { Control.PLAY in it && it.size == Custom.MAX_CONTROLS })
    }

    @Test fun newThingsAppearBesideTheirNeighbors() {
        // As saved by a version that knew fewer tools.
        assertEquals(listOf(Tool.QUEUE, Tool.SOUND, Tool.OUTPUTS, Tool.LOOK, Tool.VIBES, Tool.SIMILAR, Tool.LYRICS), Custom().tools.decode("QUEUE,SOUND").order)
        assertEquals(listOf(Tool.SOUND, Tool.OUTPUTS, Tool.LOOK, Tool.VIBES, Tool.SIMILAR, Tool.QUEUE, Tool.LYRICS), Custom().tools.decode("QUEUE,-LYRICS").order)
        // This is what version 0.10 saved when somebody had moved a button.
        assertEquals(listOf(Tool.LYRICS, Tool.SOUND, Tool.OUTPUTS, Tool.LOOK, Tool.VIBES, Tool.SIMILAR, Tool.QUEUE), Custom().tools.decode("LYRICS,SOUND,LOOK,VIBES,-SIMILAR,QUEUE").order)
        // The home page comes first, also for those who put their lists in order before there was one.
        assertEquals(listOf(Tab.HOME, Tab.FOLDERS), Custom().tabs.decode("FOLDERS,SONGS,-ALBUMS,ARTISTS").order.take(2))
    }

    @Test fun movingStopsAtTheEnds() {
        val tools = Custom().tools
        assertEquals(tools, tools.move(Tool.SOUND, -3))
        assertEquals(Tool.SOUND, tools.move(Tool.SOUND, 9).order.last())
    }

    @Test fun readyMadeLooksCanBeRead() {
        for (preset in Custom.PRESETS) {
            assertEquals(preset.id, emptyList<Contrast.Problem>(), Contrast.check(Look().with(preset.changes)))
            assertEquals("${preset.id} has values that do nothing", preset.changes, Look().with(preset.changes).changesFrom(Look()))
        }
    }

    /** Otherwise a default that gets better would never reach anybody who once changed something else. */
    @Test fun defaultsAreNotSaved() {
        val saved = Custom(widgets = 40, tools = Ordered(Tool.entries, setOf(Tool.VIBES))).encode()
        assertEquals(listOf("", "", "", ""), listOf("tabs", "columns", "modules", "controls").map(saved::get))
        assertEquals("SOUND,OUTPUTS,LOOK,-VIBES,SIMILAR,LYRICS,QUEUE", saved["tools"])
        val before = "-COVER,-NUMBER,ARTIST,ALBUM,-PLAYS,TIME,FORMAT,-TEMPO,-ENERGY"
        assertEquals(Custom().columns, Custom.decode(mapOf("columns" to before)).columns)
        assertTrue("a choice stays", Column.COVER !in Custom.decode(mapOf("columns" to before.replace("-PLAYS", "PLAYS"))).columns.shown)
    }
}
