// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.Palette
import kotlin.math.roundToInt

/** A widget as it looks now. It is built once for each size it has somewhere. */
internal fun interface Face { fun views(size: DpSize): RemoteViews }

/** What all widgets share: the look of the app, and how dense their background is, in percent. */
internal class WidgetStyle(val context: Context, val look: Look, val percent: Int, val calm: Boolean) {
    val colors = Palette(look)
    val art = WidgetArt(context.resources.displayMetrics.densityDpi)
    /** How much larger the user wants text. */
    val textScale = context.resources.configuration.fontScale
    val isMirrored = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

    fun views(layout: Int, build: RemoteViews.() -> Unit) = RemoteViews(context.packageName, layout).apply(build)

    /** What lies behind everything, with the [light] on it. */
    fun RemoteViews.ground(light: Bitmap? = null) {
        val alpha = (percent * 2.55f).roundToInt()
        for ((id, color) in listOf(R.id.widget_ground to colors.surface, R.id.widget_edge to colors.line)) {
            tint(id, color)
            setInt(id, "setImageLevel", look.corner)
            setInt(id, "setImageAlpha", alpha)
        }
        setImageViewBitmap(R.id.widget_light, light)
        setInt(R.id.widget_light, "setImageAlpha", alpha)
    }

    fun RemoteViews.text(id: Int, text: String?, color: Color = colors.text) {
        setTextViewText(id, text)
        setTextColor(id, color.toArgb())
    }
    /** Text as large as the user wants it, but smaller if it would not fit into [room] dp. It never gets smaller than it usually is. */
    fun RemoteViews.fit(id: Int, text: String, sp: Float, room: Float, color: Color = colors.text, longest: String = text, font: Typeface = Typeface.DEFAULT) {
        text(id, text, color)
        val metrics = context.resources.displayMetrics
        val wanted = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics) / metrics.density
        val width = Paint().apply { typeface = font; textSize = 100f }.measureText(longest) / 100
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, wanted.coerceAtMost(room / width).coerceAtLeast(minOf(sp, wanted)))
    }
    fun RemoteViews.tint(id: Int, color: Color) = setInt(id, "setColorFilter", color.toArgb())
    fun RemoteViews.show(id: Int, visible: Boolean) = setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)
    fun RemoteViews.click(id: Int, does: PendingIntent) = setOnClickPendingIntent(id, does)
    fun px(size: Dp) = (size.value * context.resources.displayMetrics.density).roundToInt()
}

/** The song that plays with its buttons. The shadow of the eclipse shows how far it is. */
internal class PlayerFace(private val style: WidgetStyle, private val now: Now?, private val cover: ImageBitmap?, private val turn: Turn) : Face {
    override fun views(size: DpSize): RemoteViews = when {
        now == null || size.height < 100.dp -> strip(size)
        size.height < 230.dp -> card(size, now)
        else -> page(size, now)
    }

    private fun strip(size: DpSize) = with(style) {
        views(R.layout.widget_strip) {
            val side = min(min(size.height - 16.dp, size.width * 0.24f), 72.dp).coerceAtLeast(24.dp)
            ground(light(size, Offset(8 + side.value / 2, size.height.value / 2)))
            cover(style, art.disc(cover, DpSize(side, side), colors, now?.played), turn)
            if (now == null) {
                text(R.id.widget_title, context.getString(R.string.brand))
                text(R.id.widget_artist, context.getString(R.string.widget_nothing), colors.muted)
            } else names(now)
            show(R.id.widget_artist, size.height >= 40.dp * textScale)
            controls()
            show(R.id.widget_previous, now != null && size.width >= 360.dp * textScale)
            show(R.id.widget_next, now != null && size.width >= 200.dp * textScale)
            click(R.id.widget_open, Entry.toPlayer(context))
        }
    }

    private fun card(size: DpSize, now: Now) = with(style) {
        views(R.layout.widget_card) {
            val side = min(size.height - 24.dp, size.width * 0.42f)
            ground(light(size, Offset(12 + side.value / 2, size.height.value / 2)))
            cover(style, art.cover(cover, DpSize(side, side), colors, look.corner, now.played), turn)
            names(now)
            // What is left above the buttons, in lines of usual text.
            val room = (size.height.value - 58) / textScale
            show(R.id.widget_artist, room >= 42)
            show(R.id.widget_time, room >= 64)
            setInt(R.id.widget_title, "setMaxLines", if (room >= 84) 2 else 1)
            time(now, (size.width.value - side.value - 12 - 8 - 24 - 12) / 2)
            controls()
            for (id in listOf(R.id.widget_open, R.id.widget_names)) click(id, Entry.toPlayer(context))
            setContentDescription(R.id.widget_open, context.getString(R.string.open_player))
        }
    }

    private fun page(size: DpSize, now: Now) = with(style) {
        views(R.layout.widget_page) {
            val below = 72 + 39 * textScale
            val rows = ((size.height.value - 2 - below - 130) / 37).toInt().coerceIn(0, now.next.size)
            ground()
            cover(style, art.cover(cover, DpSize(size.width - 2.dp, size.height - (2 + below + rows * 37).dp), colors, 0, now.played), turn)
            names(now)
            time(now, (size.width.value - 2 - 32 - 3 * 56) / 2 - 2)
            controls()
            show(R.id.widget_list, rows > 0)
            removeAllViews(R.id.widget_list)
            for ((title, artist) in now.next.take(rows)) addView(R.id.widget_list, views(R.layout.widget_row) {
                tint(R.id.widget_line, colors.line)
                text(R.id.widget_title, title ?: context.getString(R.string.unknown_file))
                text(R.id.widget_artist, artist ?: context.getString(R.string.unknown_artist), colors.muted)
            })
            for (id in listOf(R.id.widget_open, R.id.widget_names, R.id.widget_list)) click(id, Entry.toPlayer(context))
            setContentDescription(R.id.widget_open, context.getString(R.string.open_player))
        }
    }

    /** The light of the cover, which reaches over the whole widget. */
    private fun light(size: DpSize, middle: Offset) = with(style) {
        if (calm || cover == null) null else art.light(size, if (isMirrored) middle.copy(x = size.width.value - middle.x) else middle, size.width.value * 0.8f, colors.fog, 0.34f)
    }

    private fun RemoteViews.names(now: Now) = with(style) {
        text(R.id.widget_title, now.title ?: context.getString(R.string.unknown_file))
        text(R.id.widget_artist, now.artist ?: context.getString(R.string.unknown_artist), colors.muted)
    }

    private fun RemoteViews.controls() = with(style) {
        val plays = now?.isPlaying == true
        setImageViewResource(R.id.widget_play, if (plays) R.drawable.widget_pause else R.drawable.widget_play)
        setContentDescription(R.id.widget_play, context.getString(if (plays) R.string.pause else R.string.play))
        for ((id, deed) in listOf(R.id.widget_previous to Deed.PREVIOUS, R.id.widget_play to Deed.PLAY_PAUSE, R.id.widget_next to Deed.NEXT)) {
            tint(id, if (deed == Deed.PLAY_PAUSE) colors.accent else colors.text)
            show(id, now != null)
            click(id, Entry.button(context, deed))
        }
    }

    /** The launcher counts the seconds, as long as they are as long as usual. Each time has [room] dp. */
    private fun RemoteViews.time(now: Now, room: Float) = with(style) {
        val runs = now.isPlaying && now.speed == 1f
        val still = DateUtils.formatElapsedTime(now.positionMs() / 1000)
        val length = now.durationMs?.let { DateUtils.formatElapsedTime(it / 1000) }.orEmpty()
        val longest = maxOf(still, length, compareBy { it.length })
        show(R.id.widget_running, runs)
        show(R.id.widget_still, !runs)
        for ((id, text) in listOf(R.id.widget_running to still, R.id.widget_still to still, R.id.widget_length to length)) fit(id, text, 12f, room, colors.muted, longest, Typeface.MONOSPACE)
        setChronometer(R.id.widget_running, SystemClock.elapsedRealtime() - now.positionMs(), null, runs)
    }
}

/**
 * Two pictures lie on each other, and the launcher fades the upper one in or out. So one song turns into the next: with every
 * change the other picture gets the new cover. [upper] tells which one that is, and [isOver] whether the old one can go.
 */
internal class Turn(val upper: Boolean, val isOver: Boolean)

private fun RemoteViews.cover(style: WidgetStyle, picture: Bitmap, turn: Turn) = with(style) {
    setImageViewBitmap(if (turn.upper) R.id.widget_cover_b else R.id.widget_cover_a, picture)
    if (turn.isOver) setImageViewBitmap(if (turn.upper) R.id.widget_cover_a else R.id.widget_cover_b, null)
    show(R.id.widget_cover_b, turn.upper)
}

/** The cover as a moon on the wallpaper. It shines while it plays. */
internal class EclipseFace(private val style: WidgetStyle, private val now: Now?, private val cover: ImageBitmap?, private val turn: Turn) : Face {
    override fun views(size: DpSize): RemoteViews = with(style) {
        views(R.layout.widget_eclipse) {
            val named = size.height >= 100.dp + 26.dp * textScale
            val side = min(size.width, size.height - if (named) 26.dp * textScale else 0.dp)
            val plays = now?.isPlaying == true
            cover(style, art.disc(cover, DpSize(side, side), colors, now?.played, if (plays && !calm) colors.fog else Color.Transparent, isDim = !plays), turn)
            show(R.id.widget_sign, !plays && now != null)
            tint(R.id.widget_sign, colors.text)
            show(R.id.widget_title, named)
            setTextViewText(R.id.widget_title, if (now == null) context.getString(R.string.brand) else now.title ?: context.getString(R.string.unknown_file))
            setContentDescription(R.id.widget_play, context.getString(if (now == null) R.string.open_app else if (plays) R.string.pause else R.string.play))
            click(R.id.widget_play, if (now == null) Entry.toPlayer(context) else Entry.button(context, Deed.PLAY_PAUSE))
            click(R.id.widget_title, Entry.toPlayer(context))
        }
    }
}

/** The moon of tonight, and its mix. [songs] is how many are in it. */
internal class TonightFace(private val style: WidgetStyle, private val moon: ImageBitmap, private val phase: Float, private val isEvening: Boolean, private val songs: Int) : Face {
    override fun views(size: DpSize) = if (size.width >= 220.dp) wide(size) else small(size)

    private fun small(size: DpSize) = with(style) {
        views(R.layout.widget_tonight) {
            val w = size.width.value
            val h = size.height.value
            // With little room there is only the moon, and the button stands in the corner beside it.
            val named = w - 62 >= 62 * textScale && h >= 84 + 38 * textScale
            val above = h - 16 - 38 * textScale
            val radius = if (named) minOf(w * 0.36f, above / 2 - 8) else minOf(w, h) * 0.37f
            val middle = if (named) Offset(w / 2, above / 2 + 2) else Offset(w * if (isMirrored) 0.58f else 0.42f, h * 0.42f)
            whole(art.sky(size, moon, phase, middle, radius, colors, look.corner, calm) { !named || it.y < above })
            show(R.id.widget_title, named)
            show(R.id.widget_moon, named)
            fit(R.id.widget_title, title, 18f, w - 62)
            // The button stands beside the title.
            val lift = px(if (named) (27 * textScale - 8).dp else 2.dp)
            setViewPadding(R.id.widget_corner, px(2.dp), 0, px(2.dp), lift)
        }
    }

    private fun wide(size: DpSize) = with(style) {
        views(R.layout.widget_tonight_wide) {
            val w = size.width.value
            val h = size.height.value
            val radius = minOf(h * 0.4f, w * 0.19f)
            val from = (h / 2).coerceIn(radius + 14, radius + 26)
            val start = from + radius + 18
            val room = w - start - 12
            whole(art.sky(size, moon, phase, Offset(if (isMirrored) w - from else from, h / 2), radius, colors, look.corner, calm) { (if (isMirrored) w - it.x else it.x) < start - 6 })
            fit(R.id.widget_title, title, 20f, room)
            show(R.id.widget_moon, h - 52 >= 46 * textScale)
            setInt(R.id.widget_moon, "setMaxLines", if (h - 52 >= 62 * textScale) 2 else 1)
            setViewPadding(R.id.widget_names, px((if (isMirrored) 12f else start).dp), 0, px((if (isMirrored) start else 12f).dp), 0)
            fit(R.id.widget_length, context.resources.getQuantityString(R.plurals.songs, songs, songs), 14f, room - 48)
        }
    }

    private val title = style.context.getString(if (isEvening) R.string.home_tonight else R.string.home_today)

    private fun RemoteViews.whole(sky: Bitmap) = with(style) {
        ground(sky)
        text(R.id.widget_moon, context.getString(moonName(phase)), colors.muted)
        show(R.id.widget_play, songs > 0)
        tint(R.id.widget_sign, colors.accent)
        setContentDescription(R.id.widget_play, context.getString(R.string.play_tonight))
        setContentDescription(R.id.widget_open, title + ", " + context.getString(moonName(phase)))
        click(R.id.widget_play, Entry.button(context, Deed.TONIGHT))
        click(R.id.widget_open, Entry.toList(context, Tab.HOME))
    }
}

/** The days of this week, each lit by how much was heard. */
internal class WeekFace(private val style: WidgetStyle, private val times: List<Long>, private val names: List<String>, private val today: Int, private val total: String, private val spoken: String) : Face {
    override fun views(size: DpSize): RemoteViews = with(style) {
        views(R.layout.widget_week) {
            ground()
            val headed = size.height.value >= 62 + 30 * textScale
            show(R.id.widget_names, headed)
            text(R.id.widget_title, context.getString(R.string.this_week))
            text(R.id.widget_length, total)
            setContentDescription(R.id.widget_open, context.getString(R.string.widget_week_spoken, spoken))
            val lettered = size.height.value - 16 - 21 * textScale >= 20
            val room = size.height.value - 16 - (if (lettered) 21 * textScale else 0f) - if (headed) 10 + 20 * textScale else 0f
            val side = minOf((size.width.value - 16) / 7 * 0.74f, room, 52f).coerceAtLeast(10f).dp
            val most = times.max().coerceAtLeast(1)
            removeAllViews(R.id.widget_list)
            times.forEachIndexed { i, ms ->
                addView(R.id.widget_list, views(R.layout.widget_day) {
                    setImageViewBitmap(R.id.widget_moon, art.day(DpSize(side, side), Dial.phase(ms.toFloat() / most), colors))
                    setInt(R.id.widget_moon, "setImageAlpha", if (i > today) 90 else 255)
                    text(R.id.widget_title, names[i], if (i == today) colors.accent else colors.muted)
                    show(R.id.widget_title, lettered)
                })
            }
            click(R.id.widget_open, Entry.toList(context, Tab.LISTENING))
        }
    }
}

/** The lists that were played last, each with a cover. */
internal class RecentsFace(private val style: WidgetStyle, private val lists: List<Shown>) : Face {
    class Shown(val id: String, val name: String, val cover: ImageBitmap?, val isRound: Boolean)

    override fun views(size: DpSize): RemoteViews = with(style) {
        views(R.layout.widget_recents) {
            ground()
            show(R.id.widget_title, lists.isEmpty())
            text(R.id.widget_title, context.getString(R.string.widget_no_recents), colors.muted)
            click(android.R.id.background, Entry.toList(context, Tab.HOME))
            removeAllViews(R.id.widget_list)
            val w = size.width.value - 10
            val h = size.height.value - 10
            val name = 6 + 15 * textScale
            fun isNamed(rows: Int) = h / rows >= 60 + name
            fun side(rows: Int, columns: Int) = minOf(w / columns, h / rows - if (isNamed(rows)) name else 0f) - 8
            // Many covers or large ones: whatever fills the widget best, if it is large enough for a finger. Names are worth a few covers.
            val (rows, columns) = (1..3).flatMap { rows -> (1..5).map { rows to it } }
                .filter { (rows, columns) -> rows * columns == 1 || w / columns >= 46 && h / rows >= 46 }
                .maxBy { (rows, columns) -> minOf(lists.size, rows * columns) * minOf(side(rows, columns), 96f) * if (isNamed(rows)) 1.4f else 1f }
            val named = isNamed(rows)
            val side = side(rows, columns).coerceAtLeast(24f)
            for (row in lists.take(rows * columns).chunked(columns)) addView(R.id.widget_list, views(R.layout.widget_shelf) {
                // Empty places keep a last row that is not full below the others.
                for (i in 0 until columns) if (i >= row.size) addView(R.id.widget_list, views(R.layout.widget_recent) { setViewVisibility(R.id.widget_open, View.INVISIBLE) }) else row[i].let { list -> addView(R.id.widget_list, views(R.layout.widget_recent) {
                    val of = DpSize(side.dp, side.dp)
                    setImageViewBitmap(R.id.widget_cover_a, if (list.isRound) art.disc(list.cover, of, colors, null) else art.cover(list.cover, of, colors, look.corner, null))
                    show(R.id.widget_title, named)
                    text(R.id.widget_title, list.name)
                    setContentDescription(R.id.widget_open, list.name)
                    click(R.id.widget_open, Entry.toList(context, list.id))
                }) }
            })
        }
    }
}
