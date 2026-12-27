// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Field
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.Page
import io.github.abdelrahmanmahmoud237.nourman.library.PageKind
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.PortableListens
import io.github.abdelrahmanmahmoud237.nourman.library.Rule
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.Test as Check
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import io.github.abdelrahmanmahmoud237.nourman.theme.Backdrop
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.LookPreset
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.calm
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Changing the look and layout, from the finger to the saved setting, and the backup file. */
@RunWith(AndroidJUnit4::class)
class CustomizeTest {
    @get:org.junit.Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library(context)
    private val player = PlayerSettings(context)
    private val appearance by lazy { Appearance(context, library) }
    private val backup by lazy { Backup(context, library, player, appearance) }
    private val scope = CoroutineScope(Dispatchers.Main)
    private var connection: PlayerConnection? = null

    private fun <T> on(block: suspend () -> T): T = runBlocking(Dispatchers.Main) { block() }
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)
    private val now get() = appearance.custom.value!!
    private fun until(what: String, check: () -> Boolean) = try { rule.waitUntil(10_000, check) } catch (e: Throwable) { throw AssertionError("Never happened: $what", e) }

    @Before fun start() = on {
        withTimeout(5000) { appearance.custom.first { it != null } }
        appearance.update { Custom() }
        library.playlists.first().forEach { library.deletePlaylist(it.id) }
    }

    @After fun end() = on {
        appearance.update { Custom() }
        library.playlists.first().forEach { library.deletePlaylist(it.id) }
        connection?.release()
        scope.cancel()
    }

    private fun show(target: Target = Target()) {
        on { connection = PlayerConnection(context, scope) }
        rule.setContent {
            val custom by appearance.custom.collectAsState()
            CompositionLocalProvider(LocalCovers provides Covers(context) { null }, LocalCustom provides custom!!) {
                CustomizeScreen(appearance, backup, connection!!, target, remember { SheetState(scope, true, 400f) })
            }
        }
        until("the editor is there") { rule.onAllNodesWithText(text(R.string.presets)).fetchSemanticsNodes().isNotEmpty() || target.pages.isNotEmpty() }
    }

    private fun scrollTo(id: Int) { rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text(id))); rule.waitForIdle() }
    private fun tap(id: Int) { rule.onAllNodesWithText(text(id)).onFirst().performClick(); rule.waitForIdle() }
    private fun press(label: String) { rule.onNodeWithContentDescription(label).performClick(); rule.waitForIdle() }

    @Test fun aPresetAppliesAndCanBeUndone() {
        show()
        tap(R.string.look_tide)
        assertEquals(Custom.PRESETS.first { it.id == "tide" }.changes, now.look)
        press(text(R.string.undo))
        assertEquals(emptyMap<String, String>(), now.look)
    }

    @Test fun everyPartIsAccessible() {
        show()
        for (part in listOf(R.string.part_look, R.string.part_layout, R.string.part_gestures, R.string.part_backup)) {
            tap(part)
            rule.audit(text(part))
        }
    }

    @Test fun lowPowerModeLeavesOutTexturesAndMovement() {
        show()
        rule.onNode(hasText(text(R.string.on)) and isSelectable()).performClick()
        until("everything is calm") { Nour.calm }
        assertEquals(LowPower.ON, now.lowPower)
        assertEquals(0, Nour.settle<Float>().durationMillis)
        val (shown, edited) = on { appearance.theme(emptyList()).first().look to appearance.theme(emptyList(), designing = true).first().look }
        assertEquals(Look().calm(), shown)
        assertEquals("what is being designed stays visible", Look(), edited)
        rule.onNode(hasText(text(R.string.off)) and isSelectable()).performClick()
        until("everything moves again") { !Nour.calm }
        assertEquals(Look(), on { appearance.theme(emptyList()).first().look })
    }

    @Test fun warnsAboutUnreadableTextAndRepairsIt() {
        appearance.update { it.copy(look = Look().copy(text = 0xFF101010.toInt()).changesFrom(Look())) }
        show()
        until("the warning") { rule.onAllNodesWithText(text(R.string.hard_to_read_help)).fetchSemanticsNodes().isNotEmpty() }
        tap(R.string.repair)
        until("it is gone") { rule.onAllNodesWithText(text(R.string.hard_to_read_help)).fetchSemanticsNodes().isEmpty() }
        press(text(R.string.undo))
        assertEquals(0xFF101010.toInt(), now.general.text)
    }

    @Test fun listsMoveByButtonAndByFinger() {
        show()
        tap(R.string.part_layout)
        val before = now.tabs.order
        press(text(R.string.move_down_of, text(before[0].label)))
        assertEquals(listOf(before[1], before[0]), now.tabs.order.take(2))
        rule.onNodeWithContentDescription(text(R.string.move_entry, text(before[1].label))).performTouchInput {
            down(center)
            repeat(12) { moveBy(Offset(0f, height * 52f / 48f * 2.2f / 12)) }
            up()
        }
        rule.waitForIdle()
        assertEquals("two rows down", listOf(before[0], before[2], before[1]), now.tabs.order.take(3))
        rule.onNodeWithContentDescription(text(before[0].label)).performClick()
        rule.waitForIdle()
        assertTrue(before[0] in now.tabs.hidden)
        assertEquals("the bar takes the next ones", before[2], now.bar.first())
    }

    @Test fun gesturesAreRemapped() {
        show()
        tap(R.string.part_gestures)
        rule.onAllNodesWithText(text(R.string.favorite)).onFirst().performClick()
        rule.waitForIdle()
        assertEquals(GestureAction.FAVORITE, now.action(Gesture.ROW_TO_END))
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text(R.string.reset_gestures)))
        tap(R.string.reset_gestures)
        assertEquals(Custom(), now)
    }

    @Test fun gradientsGetMoreColorsAndMarksMove() {
        appearance.update { it.copy(look = Look().copy(backdrop = Backdrop.GRADIENT).changesFrom(Look())) }
        show()
        val before = now.general.gradient
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasContentDescription(text(R.string.add_color)))
        press(text(R.string.add_color))
        assertEquals(before.stops.size + 1, now.general.gradient.stops.size)
        val at = now.general.gradient.stops[1].at
        rule.onAllNodes(hasContentDescription(text(R.string.backdrop_gradient))).onFirst().performTouchInput {
            down(Offset(width * at / 100f, centerY))
            repeat(8) { moveBy(Offset(-width * 0.02f, 0f)) }
            up()
        }
        rule.waitForIdle()
        assertTrue("it went from $at to ${now.general.gradient.stops[1].at}", now.general.gradient.stops[1].at in at - 18..at - 10)
    }

    @Test fun aPageChangesOnlyItself() {
        val folder = on { library.createPlaylist("Night", PlaylistKind.FOLDER, null) }
        val list = on { library.createPlaylist("Late", PlaylistKind.SONGS, folder) }
        val pages = listOf(Page(PageKind.PLAYLIST, folder.toString()), Page(PageKind.PLAYLIST, list.toString()))
        val red = 0xFFE04040.toInt()
        val blue = 0xFF60A0FF.toInt()
        on { appearance.setPageLook(pages[0], Look().copy(accent = red, noise = 90).changesFrom(Look())) }
        assertEquals("taken from the folder", red, on { appearance.look(pages).first { it.noise == 90 } }.accent)
        show(Target(pages, "Late"))
        rule.onAllNodesWithText(text(R.string.reset_page)).fetchSemanticsNodes() // the list may be longer than the screen
        on { appearance.setPageLook(pages[1], mapOf("accent" to Look().copy(accent = blue).changesFrom(Look()).getValue("accent"))) }
        val look = on { appearance.look(pages).first { it.accent == blue } }
        assertEquals("the rest still comes from the folder", 90, look.noise)
        assertEquals("the app is as before", Look(), on { appearance.look(emptyList()).first() })
        scrollTo(R.string.reset_page)
        tap(R.string.reset_page)
        assertEquals(red, on { appearance.look(pages).first { it.accent != blue } }.accent)
        // It is written to the database, not only kept in memory.
        until("saved") { runBlocking { library.pages.first() }[pages[0]]?.look?.get("noise") == "90" }
    }

    @Test fun picturesAreCutAndMadeSmaller() = on {
        val big = Bitmap.createBitmap(3000, 2000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val file = File(context.cacheDir, "big.png").also { out -> out.outputStream().use { big.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val opened = appearance.open(Uri.fromFile(file))!!
        assertTrue("${opened.width}", opened.width in 1600..3000)
        val name = appearance.keep(opened, Rect(0, 0, opened.height, opened.height), 500)!!
        val kept = BitmapFactory.decodeFile(library.pictures.file(name)!!.path)
        assertEquals(500 to 500, kept.width to kept.height)
        file.writeText("not a picture")
        assertNull(appearance.open(Uri.fromFile(file)))
    }

    @Test fun aBackupBringsEverythingBackAndADamagedOneChangesNothing() = on {
        val picture = appearance.keep(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }, Rect(0, 0, 64, 64), 64)!!
        val look = Look().copy(accent = 0xFF60A0FF.toInt(), backdrop = Backdrop.IMAGE, image = picture, corner = 0).changesFrom(Look())
        val mine = Custom(look = look, presets = listOf(LookPreset(Custom.OWN + "Mine", "Mine", look)), gestures = mapOf(Gesture.ROW_TO_END to GestureAction.FAVORITE))
            .let { it.copy(tabs = it.tabs.move(it.tabs.order[0], 2).toggle(it.tabs.order[3])) }
        appearance.update { mine }
        library.vibes.first().forEach { library.deleteVibe(it.id) }
        val rules = Rules(false, listOf(Rule(Field.ENERGY, Check.AT_MOST, "33"), Rule(Field.GENRE, Check.CONTAINS, "dub \"x\"")))
        library.saveVibe(null, "Night ride", rules)
        // A song that is not here waits for it, and so does what was heard of it.
        library.listening.clear()
        library.importListens(listOf(PortableListens(listOf("primary:Music/away.mp3", "0", "abc"), longArrayOf(1_000_000, 60, 200_000, 1, 2_000_000, -90, 5_000, 0))))
        fun heard(all: List<PortableListens>) = all.map { it.place to it.numbers.toList() }
        val listens = heard(library.exportListens())
        assertEquals(8, listens.single().second.size)
        val file = File(context.cacheDir, "backup.zip")
        assertTrue(backup.write(Uri.fromFile(file)))
        library.listening.clear()
        val good = file.readBytes()

        library.vibes.first().forEach { library.deleteVibe(it.id) }
        library.addDefaultVibes()
        val other = Custom(look = mapOf("corner" to "1"))
        appearance.update { other }
        library.pictures.file(picture)!!.delete()
        for (bad in listOf(good.copyOf(good.size / 2), good.copyOf(40), "no zip".toByteArray(), ByteArray(0), good.clone().also { for (i in 60..90) it[i] = 7 })) {
            withContext(Dispatchers.IO) { file.writeBytes(bad) }
            assertFalse("${bad.size} bytes", backup.read(Uri.fromFile(file)))
            assertEquals(other, now)
            assertEquals(library.defaultVibes.sorted(), library.vibes.first().map { it.name })
            assertTrue(library.exportListens().isEmpty())
        }
        assertFalse("a file that is not there", backup.read(Uri.fromFile(File(context.cacheDir, "nothing.zip"))))

        withContext(Dispatchers.IO) { file.writeBytes(good) }
        assertTrue(backup.read(Uri.fromFile(file)))
        assertEquals(mine, now)
        assertNotNull("the picture is back", appearance.picture(picture))
        assertEquals(listOf("Night ride" to rules), library.vibes.first().map { it.name to it.rules })
        assertEquals(listens, heard(library.exportListens()))
        library.listening.clear()
    }
}
