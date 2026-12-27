// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.fullMoon
import java.io.File
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The widgets, as a launcher draws them. */
@RunWith(AndroidJUnit4::class)
class WidgetTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val covers = drawnCovers(context)
    private lateinit var window: ActivityScenario<ComponentActivity>

    @Before fun open() { window = ActivityScenario.launch(ComponentActivity::class.java) }
    @After fun close() = window.close()

    /** How a device can show text. */
    private enum class Text(val scale: Float, val language: String) { USUAL(1f, "en"), LARGE(2f, "en"), MIRRORED(1f, "ar") }

    private fun cover(name: String): ImageBitmap = runBlocking { covers.bitmap(name)!!.asImageBitmap() }

    private fun views(view: View): Sequence<View> = sequenceOf(view) + if (view is ViewGroup) (0 until view.childCount).asSequence().flatMap { views(view.getChildAt(it)) } else emptySequence()

    /** Draws the widget as large as it is, and looks for controls that are too small and text that is cut off. */
    private fun check(name: String, context: Context, face: Face, size: DpSize, onWallpaper: Boolean = true) {
        val density = context.resources.displayMetrics.density
        val w = (size.width.value * density).roundToInt()
        val h = (size.height.value * density).roundToInt()
        val begin = System.nanoTime()
        val made = face.views(size)
        Log.i("nourman-perf", "widget-$name was drawn in ${(System.nanoTime() - begin) / 100_000 / 10f} ms")
        val edge = if (onWallpaper) 20 else 0
        val picture = createBitmap(w + 2 * edge, h + 2 * edge)
        val wrong = ArrayList<String>()
        window.onActivity { activity ->
            val frame = FrameLayout(context)
            frame.layoutDirection = context.resources.configuration.layoutDirection
            activity.setContentView(frame)
            frame.addView(made.apply(context, frame))
            frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            frame.layout(0, 0, w, h)
            Canvas(picture).run {
                // A wallpaper.
                if (onWallpaper) drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF5C6F7E.toInt(), 0xFFB99C86.toInt(), Shader.TileMode.CLAMP) })
                translate(edge.toFloat(), edge.toFloat())
                frame.draw(this)
            }
            for (view in views(frame).filter { it.isShown || it.visibility == View.VISIBLE }) {
                if (generateSequence(view) { it.parent as? View }.any { it.visibility != View.VISIBLE }) continue
                val top = IntArray(2).also(view::getLocationInWindow)[1] - IntArray(2).also(frame::getLocationInWindow)[1]
                val label = view.contentDescription ?: (view as? TextView)?.text
                // Some widgets are one large button.
                if (view.isClickable && view.contentDescription != null && view.width < w && (view.width < 43.5f * density || view.height < 43.5f * density))
                    wrong += "$label is ${(view.width / density).roundToInt()} x ${(view.height / density).roundToInt()}"
                if (view is TextView && !view.text.isNullOrEmpty()) {
                    if (view.layout.getLineBottom(minOf(view.lineCount, view.maxLines) - 1) > view.height + density) wrong += "\"$label\" is cut off"
                    if (view.width < 24 * density && view.text.length > 2) wrong += "\"$label\" has no room"
                    if (top < 0 || top + view.height > h + 1) wrong += "\"$label\" is outside: $top to ${top + view.height} of $h"
                }
                if (view.isClickable && views(view).none { !it.contentDescription.isNullOrEmpty() || it is TextView && !it.text.isNullOrEmpty() }) wrong += "Something to tap has no name"
            }
        }
        keep("widget-$name", picture)
        assertTrue("$name: $wrong", wrong.isEmpty())
    }

    @Test fun everyWidgetFitsEverySize() {
        val moon = runBlocking { fullMoon(context) }
        val here = SystemClock.elapsedRealtime()
        val song = Now(1, "Moonlight on the water", "Penumbra", "a", true, 84_000, here, 212_000, next = listOf("Halo" to "Penumbra", "The long way home from the observatory" to "Nadir", null to null))
        val failures = ArrayList<String>()
        fun check(name: String, context: Context, face: Face, vararg sizes: Pair<Int, Int>) {
            for ((w, h) in sizes) try { check("$name-${w}x$h", context, face, DpSize(w.dp, h.dp)) } catch (e: AssertionError) { failures += e.message!! }
        }
        for (text in Text.entries) {
            val with = context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = text.scale; setLocale(Locale.forLanguageTag(text.language)) })
            val style = WidgetStyle(with, Look().under(0xFF7FC4D6.toInt()), 100, false)
            val key = text.name.lowercase()
            check("player-$key", with, PlayerFace(style, song, cover("a"), Turn(false, true)), 180 to 40, 250 to 56, 320 to 72, 340 to 96, 250 to 110, 320 to 148, 340 to 200, 320 to 260, 340 to 420)
            check("eclipse-$key", with, EclipseFace(style, song, cover("a"), Turn(false, true)), 90 to 90, 148 to 160, 220 to 230)
            check("tonight-$key", with, TonightFace(style, moon, 0.36f, true, 40), 110 to 110, 148 to 160, 250 to 110, 320 to 148, 340 to 200)
            check("week-$key", with, WeekFace(style, listOf(4L, 9L, 0L, 6L, 2L, 0L, 0L), listOf("M", "T", "W", "T", "F", "S", "S"), 4, "3h 12m", "3 hours 12 minutes"), 180 to 40, 320 to 72, 320 to 104, 340 to 160)
            check(
                "recents-$key", with,
                RecentsFace(style, listOf("Halo", "Nadir", "An album with a long name", "Ambient", "Late", "Penumbra", "Songs of the year").mapIndexed { i, name -> RecentsFace.Shown("$i", name, if (i == 3) null else cover(name), i == 1) }),
                180 to 80, 320 to 120, 340 to 220, 340 to 330,
            )
        }
        val style = WidgetStyle(context, Look(), 100, false)
        val pale = WidgetStyle(context, Look().with(Custom.PRESETS.first { it.id == "daylight" }.changes), 60, true)
        check("player-empty", context, PlayerFace(style, null, null, Turn(false, true)), 250 to 56, 320 to 148)
        check("player-paused", context, PlayerFace(pale, song.paused(), null, Turn(true, true)), 250 to 56, 320 to 148, 340 to 330)
        check("eclipse-empty", context, EclipseFace(style, null, null, Turn(false, true)), 148 to 160)
        check("eclipse-paused", context, EclipseFace(pale, song.paused(), cover("a"), Turn(true, true)), 148 to 160)
        check("tonight-new", context, TonightFace(style, moon, 0.02f, false, 0), 148 to 160, 320 to 148)
        check("tonight-calm", context, TonightFace(pale, moon, 0.8f, true, 40), 320 to 148)
        check("week-empty", context, WeekFace(style, List(7) { 0L }, listOf("M", "T", "W", "T", "F", "S", "S"), 0, "0m", "0 minutes"), 320 to 104)
        check("recents-empty", context, RecentsFace(style, emptyList()), 320 to 120)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** What launchers show where widgets are chosen, before Android 15 always. tools/branding/widgets.py makes them part of the app. */
    @Test fun picturesForChoosing() {
        // On every device the same: 3 points for each dp, and English.
        val context = context.createConfigurationContext(Configuration(context.resources.configuration).apply { densityDpi = 480; fontScale = 1f; setLocale(Locale.ENGLISH) })
        val moon = runBlocking { fullMoon(context) }
        val style = WidgetStyle(context, Look(), 100, false)
        fun moonAt(phase: Float): ImageBitmap {
            val size = DpSize(120.dp, 120.dp)
            val sky = style.art.sky(size, moon, phase, Offset(60f, 60f), 46f, style.colors, 0, false) { true }.asImageBitmap()
            return style.art.picture(size) { drawRect(style.colors.surface); drawImage(sky) }.asImageBitmap()
        }
        val song = Now(1, context.getString(R.string.brand), "Music player", "a", true, 84_000, SystemClock.elapsedRealtime(), 212_000)
        val names = listOf(R.string.tab_albums, R.string.tab_artists, R.string.tab_playlists)
        val faces = mapOf(
            WidgetKind.PLAYER to PlayerFace(style, song, moonAt(0.5f), Turn(false, true)),
            WidgetKind.ECLIPSE to EclipseFace(style, song, moonAt(0.5f), Turn(false, true)),
            WidgetKind.TONIGHT to TonightFace(style, moon, 0.36f, true, 40),
            WidgetKind.WEEK to WeekFace(style, listOf(4L, 9L, 0L, 6L, 2L, 0L, 0L), listOf("M", "T", "W", "T", "F", "S", "S"), 4, "3h 12m", ""),
            WidgetKind.RECENTS to RecentsFace(style, names.mapIndexed { i, name -> RecentsFace.Shown("$i", context.getString(name), moonAt(0.2f + 0.2f * i), i == 1) }),
        )
        for ((kind, face) in faces) check("preview-${kind.name.lowercase()}", context, face, kind.size, onWallpaper = false)
    }

    @Test fun aPlayerIsAtTheSamePlaceWhenAskedLater() {
        val song = Now(1, "A", "B", null, true, 10_000, 5_000, 60_000)
        assertEquals(12_000, song.positionMs(7_000))
        assertEquals(60_000, song.positionMs(900_000))
        assertEquals(14_000, song.copy(speed = 2f).positionMs(7_000))
        val now = SystemClock.elapsedRealtime()
        assertTrue(Now(1, "A", "B", null, true, 10_000, now, 60_000).isLike(Now(1, "A", "B", null, true, 8_000, now - 2_000, 60_000)))
        assertFalse(Now(1, "A", "B", null, true, 10_000, now, 60_000).isLike(Now(1, "A", "B", null, true, 20_000, now, 60_000)))
        assertFalse(Now(1, "A", "B", null, true, 10_000, now, 60_000).isLike(Now(1, "A", "B", null, false, 10_000, now, 60_000)))
        assertEquals(0f, Now(1, null, null, null, false, 10_000, now, null).played)
    }

    /** A player without sound. */
    private class Fake : SimpleBasePlayer(Looper.getMainLooper()) {
        private var plays = false
        private var at = 0
        fun show(song: Int, plays: Boolean) { at = song; this.plays = plays; invalidateState() }
        override fun getState(): State = State.Builder().setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(List(3) { i -> MediaItemData.Builder(i).setMediaItem(MediaItem.Builder().setMediaId("${i + 1}").setMediaMetadata(MediaMetadata.Builder().setTitle("Song $i").build()).build()).setDurationUs(200_000_000).build() })
            .setCurrentMediaItemIndex(at).setPlayWhenReady(plays, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).setPlaybackState(Player.STATE_READY).setContentPositionMs(50_000).build()
    }

    /** This test is the home screen. */
    @Test fun aHomeScreenShowsWhatPlays() {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("appwidget grantbind --package ${context.packageName} --user 0")).use { it.readBytes() }
        File(context.noBackupFilesDir, "queue").delete()
        val manager = AppWidgetManager.getInstance(context)
        val library = Library(context)
        val widgets = Host(context, library).widgets
        val host = AppWidgetHost(context, 7)
        val fake = arrayOfNulls<Fake>(1)
        fun <T> main(block: () -> T): T { var result: Result<T>? = null; instrumentation.runOnMainSync { result = runCatching(block) }; return result!!.getOrThrow() }
        try {
            val shown = WidgetKind.entries.associateWith { kind ->
                val id = host.allocateAppWidgetId()
                val options = Bundle().apply {
                    for (key in listOf(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)) putInt(key, kind.size.width.value.toInt())
                    for (key in listOf(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)) putInt(key, kind.size.height.value.toInt())
                    if (Build.VERSION.SDK_INT >= 31) putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(kind.size.width.value, kind.size.height.value)))
                }
                assertTrue("$kind", manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, kind.provider), options))
                main { host.startListening(); host.createView(context, id, manager.getAppWidgetInfo(id)) }
            }
            fun texts(kind: WidgetKind) = main { views(shown.getValue(kind)).flatMap { view -> listOfNotNull(view.contentDescription, (view as? TextView)?.text) }.map(Any::toString).toList() }
            fun until(kind: WidgetKind, text: Int, vararg more: String) {
                val wanted = more.toList() + context.getString(text)
                val end = SystemClock.elapsedRealtime() + 10_000
                while (!texts(kind).containsAll(wanted)) { assertTrue("$kind never showed $wanted but ${texts(kind)}", SystemClock.elapsedRealtime() < end); SystemClock.sleep(50) }
            }
            main { widgets.start() }
            until(WidgetKind.PLAYER, R.string.widget_nothing)
            until(WidgetKind.ECLIPSE, R.string.open_app)
            until(WidgetKind.TONIGHT, if (Home.night(LocalDateTime.now()).second) R.string.home_tonight else R.string.home_today)
            until(WidgetKind.WEEK, R.string.this_week)
            until(WidgetKind.RECENTS, R.string.widget_no_recents)
            // They follow the player: a song, the next one, a pause.
            main { fake[0] = Fake().also { it.show(0, true); widgets.setPlayer(it); it.show(1, true) } }
            until(WidgetKind.PLAYER, R.string.pause, "Song 1")
            until(WidgetKind.ECLIPSE, R.string.pause, "Song 1")
            main { fake[0]!!.show(2, false) }
            until(WidgetKind.PLAYER, R.string.play, "Song 2")
            until(WidgetKind.ECLIPSE, R.string.play, "Song 2")
            // And what was there stays when the player ends.
            main { fake[0]!!.show(2, true) }
            until(WidgetKind.PLAYER, R.string.pause, "Song 2")
            main { widgets.setPlayer(null) }
            until(WidgetKind.PLAYER, R.string.play, "Song 2")
            if (Build.VERSION.SDK_INT >= 35) {
                val end = SystemClock.elapsedRealtime() + 20_000
                while (WidgetKind.entries.any { manager.getWidgetPreview(ComponentName(context, it.provider), null, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) == null }) {
                    assertTrue("The system has no previews", SystemClock.elapsedRealtime() < end)
                    SystemClock.sleep(200)
                }
            }
        } finally {
            main { host.stopListening(); host.deleteHost() }
        }
    }
}
