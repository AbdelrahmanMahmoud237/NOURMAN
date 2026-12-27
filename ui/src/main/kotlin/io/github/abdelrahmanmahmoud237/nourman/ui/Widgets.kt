// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.Util
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.player.LastQueue
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackService
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import io.github.abdelrahmanmahmoud237.nourman.theme.calm
import io.github.abdelrahmanmahmoud237.nourman.theme.fullMoon
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.EnumMap
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The widgets of the app. [size] is one they look good in, for pictures of them. */
enum class WidgetKind(internal val provider: Class<out Widget>, internal val label: Int, internal val help: Int, internal val size: DpSize) {
    PLAYER(PlayerWidget::class.java, R.string.widget_player, R.string.widget_player_help, DpSize(320.dp, 148.dp)),
    ECLIPSE(EclipseWidget::class.java, R.string.widget_eclipse, R.string.widget_eclipse_help, DpSize(148.dp, 160.dp)),
    TONIGHT(TonightWidget::class.java, R.string.widget_tonight, R.string.widget_tonight_help, DpSize(320.dp, 148.dp)),
    WEEK(WeekWidget::class.java, R.string.widget_week, R.string.widget_week_help, DpSize(320.dp, 104.dp)),
    RECENTS(RecentsWidget::class.java, R.string.widget_recents, R.string.widget_recents_help, DpSize(320.dp, 120.dp)),
}

/** Implemented by the application, because widgets are there without any screen of it. */
interface WidgetHost { val widgets: Widgets }

/** The system calls these when widgets come, go or change their size. Their names must stay: placed widgets are bound to them. */
abstract class Widget internal constructor(private val kind: WidgetKind) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = show(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = show(context)
    override fun onDeleted(context: Context, ids: IntArray) = show(context)

    private fun show(context: Context) = hold(context) { it.show(kind) }
}

class PlayerWidget : Widget(WidgetKind.PLAYER)
class EclipseWidget : Widget(WidgetKind.ECLIPSE)
class TonightWidget : Widget(WidgetKind.TONIGHT)
class WeekWidget : Widget(WidgetKind.WEEK)
class RecentsWidget : Widget(WidgetKind.RECENTS)

/** The buttons of widgets, and changes of the clock and the language, on which widgets depend. */
class WidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val deed = Deed.entries.find { it.name == intent.action }
        hold(context) { if (deed != null) it.perform(deed) else it.turnPage() }
    }
}

/** Keeps the process running until [block] is through, but not longer than the system allows. */
private fun BroadcastReceiver.hold(context: Context, block: suspend (Widgets) -> Unit) {
    val widgets = (context.applicationContext as? WidgetHost)?.widgets ?: return
    val pending = goAsync()
    widgets.launch { try { withTimeoutOrNull(9000) { block(widgets) } } finally { pending?.finish() } }
}

/** What buttons on widgets do. */
internal enum class Deed { PLAY_PAUSE, NEXT, PREVIOUS, TONIGHT }

/** The ways from outside into the app. */
object Entry {
    /** On the launch intent: which list to open, see [LibraryAction.OpenList]. The shortcuts of the launcher icon use this, too. */
    const val LIST = "io.github.abdelrahmanmahmoud237.nourman.LIST"

    /** On the launch intent: play the mix of this night. */
    const val TONIGHT = "io.github.abdelrahmanmahmoud237.nourman.TONIGHT"

    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    // Two intents are the same for the system if only their extras differ, so each gets an address of its own.
    private fun activity(context: Context, address: String, fill: Intent.() -> Unit): PendingIntent {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()
        return PendingIntent.getActivity(context, 0, intent.setPackage(null).apply { data = Uri.fromParts("nourman-open", address, null); fill() }, FLAGS)
    }

    internal fun toPlayer(context: Context) = activity(context, "player") { putExtra(PlaybackService.EXTRA_OPEN_PLAYER, true) }
    internal fun toList(context: Context, id: String) = activity(context, id) { putExtra(LIST, id) }
    internal fun toList(context: Context, tab: Tab) = toList(context, TAB + tab.name)
    /** Works after the app was stopped, too: some phones do that when it is swiped away from the open apps. */
    internal fun button(context: Context, deed: Deed): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(deed.name, null, context, WidgetReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES), FLAGS,
    )
    internal fun later(context: Context): PendingIntent = PendingIntent.getBroadcast(context, 0, Intent("LATER", null, context, WidgetReceiver::class.java), FLAGS)

    internal const val TAB = "tab:"
    internal const val SCREEN = "screen:"
}

/** What a widget needs to know about the player. [placeMs] is where the song was [at] this time of the device's clock. */
internal data class Now(
    val song: Long?, val title: String?, val artist: String?, val art: String?, val isPlaying: Boolean, private val placeMs: Long, private val at: Long,
    val durationMs: Long?, val speed: Float = 1f, val next: List<Pair<String?, String?>> = emptyList(),
) {
    fun positionMs(time: Long = SystemClock.elapsedRealtime()): Long =
        (if (isPlaying) placeMs + ((time - at) * speed).toLong() else placeMs).coerceIn(0, durationMs ?: Long.MAX_VALUE)
    val played: Float get() = durationMs?.takeIf { it > 0 }?.let { positionMs().toFloat() / it } ?: 0f

    fun paused() = copy(isPlaying = false, placeMs = positionMs(), at = SystemClock.elapsedRealtime())

    /** Whether [other] shows the same. Asked at two times, a player is never at exactly the same place. */
    fun isLike(other: Now) = copy(placeMs = 0, at = 0) == other.copy(placeMs = 0, at = 0) && abs(positionMs() - other.positionMs()) < 800

    companion object {
        /** So many songs after the current one can be shown. */
        const val NEXT = 3

        fun of(p: Player): Now? {
            val item = p.currentMediaItem ?: return null
            val facts = item.mediaMetadata
            val from = p.currentMediaItemIndex + 1
            return Now(
                item.mediaId.toLongOrNull(), facts.title?.toString(), facts.artist?.toString(), facts.artworkUri?.let(Covers::art), !Util.shouldShowPlayButton(p),
                p.currentPosition, SystemClock.elapsedRealtime(), p.duration.takeIf { it > 0 } ?: facts.durationMs, p.playbackParameters.speed,
                (from until minOf(from + NEXT, p.mediaItemCount)).map { i -> p.getMediaItemAt(i).mediaMetadata.run { title?.toString() to artist?.toString() } },
            )
        }

        fun of(songs: List<Song?>, positionMs: Long): Now? = songs.firstOrNull()?.run {
            Now(id, title, artist, art, false, positionMs, SystemClock.elapsedRealtime(), durationMs, next = songs.drop(1).filterNotNull().map { it.title to it.artist })
        }
    }
}

/**
 * Keeps the widgets on the home screen up to date. One per process. A widget only costs something while it is placed: for each kind
 * that is, one job looks at what it shows as long as the process lives. After that the system wakes the process when there is a reason.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Widgets(context: Context, private val library: Library, private val covers: Covers, private val appearance: Appearance) {
    private val app = context.applicationContext
    private val manager: AppWidgetManager? = AppWidgetManager.getInstance(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + Storage.handler)
    private val jobs = EnumMap<WidgetKind, Job>(WidgetKind::class.java)
    private val starting = Mutex()
    private val home = Home(library, scope)

    internal fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)

    // What plays.

    private var player: Player? = null
    private val now = MutableStateFlow<Now?>(null)
    private var knowsNow = false
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val next = Now.of(player)
            // A new player is empty until it has read the last queue.
            if (next == null && !knowsNow) return
            knowsNow = true
            now.update { old -> if (old != null && next != null && old.isLike(next)) old else next }
        }
    }

    /** Called when a player starts, and with null when it ends. */
    fun setPlayer(player: Player?) {
        this.player?.removeListener(listener)
        this.player = player
        if (player == null) return now.update { it?.paused() }
        knowsNow = false
        player.addListener(listener)
        // Only a player that has just started is empty. One that was put aside for a while has its queue.
        Now.of(player)?.let { knowsNow = true; now.value = it }
        for (kind in listOf(WidgetKind.PLAYER, WidgetKind.ECLIPSE)) if (jobs[kind]?.isActive != true) launch { show(kind) }
    }

    /** As long as no player has a queue, the last one says what will play. */
    private suspend fun recall() {
        if (knowsNow || now.value != null) return
        val queue = LastQueue.read(app) ?: return
        val last = Now.of(library.songsById(queue.mediaIds.drop(queue.index).take(1 + Now.NEXT).map { it.toLongOrNull() ?: 0 }), queue.positionMs)
        if (!knowsNow) now.update { it ?: last }
    }

    // What the widgets look like.

    private val percent get() = appearance.custom.filterNotNull().map { it.widgets }.distinctUntilChanged()
    private val style: Flow<WidgetStyle> get() = combine(appearance.look(emptyList()), appearance.isCalm, percent) { look, calm, ground -> WidgetStyle(app, if (calm) look.calm() else look, ground, calm) }

    /** Tells those that depend on the clock or the language to look again. */
    private val turns = MutableStateFlow(0)

    /** What a widget of this [kind] shows, as long as somebody looks. */
    internal fun faces(kind: WidgetKind): Flow<Face> = turns.flatMapLatest {
        when (kind) {
            WidgetKind.PLAYER -> playing(::PlayerFace)
            WidgetKind.ECLIPSE -> playing(::EclipseFace)
            WidgetKind.TONIGHT -> tonight()
            WidgetKind.WEEK -> week()
            WidgetKind.RECENTS -> recents()
        }
    }

    private fun playing(face: (WidgetStyle, Now?, ImageBitmap?, Turn) -> Face): Flow<Face> = flow {
        recall()
        var art: String? = null
        var cover: ImageBitmap? = null
        var upper = false
        emitAll(now.flatMapLatest { now ->
            if (now?.art != art) {
                art = now?.art
                cover = art?.let { covers.bitmap(it) }?.asImageBitmap()
                upper = !upper
            }
            val tone = art?.let { covers.tone(it) }
            // Between two songs both are already the new ones, because everything here runs one after the other.
            val shown = cover
            val side = upper
            combine(styleOf(now?.song), ticks(now?.isPlaying == true)) { style, isOver ->
                face(WidgetStyle(app, if (style.calm) style.look else style.look.under(tone), style.percent, style.calm), now, shown, Turn(side, isOver))
            }
        })
    }

    /** A song has the look of its own page, as in the player. */
    private fun styleOf(song: Long?): Flow<WidgetStyle> {
        val look = if (song == null) appearance.look(emptyList()) else library.details(song).map { pages(song, it) }.distinctUntilChanged().flatMapLatest(appearance::look)
        return combine(look, appearance.isCalm, percent) { it, calm, ground -> WidgetStyle(app, if (calm) it.calm() else it, ground, calm) }
    }

    /**
     * Now, once more when the new cover has faded in, and while it [runs] as often as the shadow of the eclipse has to move on.
     * Nothing moves while the screen is off. Says whether the old cover is gone.
     */
    private fun ticks(runs: Boolean): Flow<Boolean> = flow {
        emit(false)
        delay(FADE_MS)
        if (!runs) emit(true) else emitAll(combine(isScreenOn, appearance.isCalm, ::Pair).transformLatest { (on, calm) ->
            emit(true)
            while (on) {
                delay(if (calm) CALM_TICK_MS else TICK_MS)
                emit(true)
            }
        })
    }

    private val isScreenOn: Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { trySend(intent.action == Intent.ACTION_SCREEN_ON) }
        }
        trySend(app.getSystemService(PowerManager::class.java).isInteractive)
        ContextCompat.registerReceiver(app, receiver, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }, ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitClose { app.unregisterReceiver(receiver) }
    }.conflate()

    private fun tonight(): Flow<Face> {
        val (night, isEvening) = Home.night(LocalDateTime.now())
        val sky = Home.sky(night)
        val songs = home.tonight(night).map { it.songs.size }.distinctUntilChanged()
        return combine(style, songs) { style, songs -> TonightFace(style, fullMoon(app), sky, isEvening, songs) }
    }

    private fun week(): Flow<Face> {
        val words = Words(app, app.resources.configuration.locales[0])
        val today = LocalDate.now()
        val week = Period.of(Stretch.WEEK, today, weekStart(words.locale))
        val names = List(week.days) { week.day(it).dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, words.locale) }
        return combine(style, home.heard(week, null)) { style, heard ->
            val total = heard.week?.totals?.heardMs ?: 0
            WeekFace(style, heard.week?.times(week) ?: List(week.days) { 0L }, names, (today.toEpochDay() - week.first.toEpochDay()).toInt(), words.duration(total), words.duration(total, true))
        }
    }

    private fun recents(): Flow<Face> = combine(style, library.recents(MOST_RECENTS)) { style, recents ->
        RecentsFace(style, recents.map { recent ->
            val art = recent.group?.art ?: if (recent.tab == null) library.covers(recent.scope, 1).first().firstOrNull() else null
            RecentsFace.Shown(recent.id, recent.name(app.resources), art?.let { covers.load(it, Covers.Size.SMALL) }, recent.isPeople)
        })
    }

    // The home screen.

    /** Begins to show what is placed there. Call when the app has nothing more urgent to do. */
    fun start() {
        for (kind in WidgetKind.entries) if (jobs[kind]?.isActive != true) launch { show(kind) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) launch { publish() }
    }

    /** Shows this [kind] as it should be now, and from then on whenever it changes. Returns when the first is done. */
    internal suspend fun show(kind: WidgetKind) {
        val first = CompletableDeferred<Unit>()
        starting.withLock {
            jobs[kind]?.cancelAndJoin()
            jobs[kind] = launch {
                if (ids(kind).isEmpty()) return@launch
                remind()
                faces(kind).conflate().collect { face ->
                    withContext(Dispatchers.Default) { for (id in ids(kind)) place(id, kind, face) }
                    first.complete(Unit)
                }
            }.also { it.invokeOnCompletion { first.complete(Unit) } }
        }
        first.await()
    }

    /** What depends on the time of day shows the new one. */
    internal suspend fun turnPage() {
        turns.value++
        for (kind in WidgetKind.entries) show(kind)
    }

    private fun ids(kind: WidgetKind): IntArray = manager?.getAppWidgetIds(ComponentName(app, kind.provider)) ?: IntArray(0)

    private fun place(id: Int, kind: WidgetKind, face: Face) {
        val manager = manager ?: return
        try {
            manager.updateAppWidget(id, views(manager.getAppWidgetOptions(id), kind, face))
        } catch (e: RuntimeException) { // the systems of some phones throw their own
            Log.w("nourman", "A widget cannot be shown: ${e.javaClass.simpleName}")
        }
    }

    /** One picture for every size that the launcher will show it in, usually an upright and a lying one. */
    private fun views(options: Bundle, kind: WidgetKind, face: Face): RemoteViews {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION") val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().filter { it.width > 0 && it.height > 0 }.distinct()
            if (sizes.isNotEmpty()) return RemoteViews(sizes.take(MOST_SIZES).associateWith { face.views(DpSize(it.width.dp, it.height.dp)) })
        }
        fun size(width: String, height: String) = DpSize(options.getInt(width).dp, options.getInt(height).dp).takeIf { it.width > 0.dp && it.height > 0.dp }
        val upright = size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: kind.size
        val lying = size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ?: kind.size
        return if (upright == lying) face.views(upright) else RemoteViews(face.views(lying), face.views(upright))
    }

    /** Comes back when the evening, the night or a new day begins. The device is not woken for it. */
    private fun remind() {
        if (ids(WidgetKind.TONIGHT).isEmpty() && ids(WidgetKind.WEEK).isEmpty()) return
        val time = LocalDateTime.now()
        val next = minOf(Home.change(Home.night(time)), time.toLocalDate().plusDays(1).atStartOfDay())
        app.getSystemService(AlarmManager::class.java)
            .set(AlarmManager.RTC, System.currentTimeMillis() + Duration.between(time, next).toMillis() + 1000, Entry.later(app))
    }

    /** Shows the user's own music where widgets are chosen. Once a day is enough. */
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private suspend fun publish() {
        val manager = manager ?: return
        val done = File(app.cacheDir, "widgets")
        if (withContext(Dispatchers.IO) { System.currentTimeMillis() - done.lastModified() < DAY_MS || !Storage.attempt { done.writeText("") } }) return
        for (kind in WidgetKind.entries) {
            val views = withTimeoutOrNull(5000) { faces(kind).first() }?.views(kind.size) ?: continue
            // The system only takes a few in an hour. The rest comes next time.
            if (!manager.setWidgetPreview(ComponentName(app, kind.provider), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, views)) return
        }
    }

    /** Whether the launcher can place widgets when the app asks for it. */
    internal val canPin: Boolean get() = manager?.isRequestPinAppWidgetSupported == true
    internal fun pin(kind: WidgetKind) {
        launch {
            // The launcher shows this while it asks the user.
            val views = withTimeoutOrNull(1000) { faces(kind).first() }?.views(kind.size)
            manager?.requestPinAppWidget(ComponentName(app, kind.provider), Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, views) }, null)
        }
    }

    // Their buttons.

    private var connection: PlayerConnection? = null
    private var leaving: Job? = null

    /** Plays the mix of this night. */
    fun playTonight() { launch { perform(Deed.TONIGHT) } }

    internal suspend fun perform(deed: Deed) {
        leaving?.cancel()
        val connection = connection ?: PlayerConnection(app, scope).also { connection = it }
        try {
            withTimeoutOrNull(WAIT_MS) {
                if (deed == Deed.TONIGHT) {
                    val (night, _) = Home.night(LocalDateTime.now())
                    val songs = home.tonight(night).first().songs
                    if (songs.isEmpty()) return@withTimeoutOrNull
                    connection.send(PlayerAction.PlaySongs(songs, inOrder = true))
                    connection.state.first { it.isPlaying }
                } else {
                    // A player that has just started reads the last queue first. Until then the widget already shows what will be.
                    recall()
                    if (!knowsNow && deed == Deed.PLAY_PAUSE) now.update { it?.copy(isPlaying = true, at = SystemClock.elapsedRealtime()) }
                    val plays = !connection.state.first { it.count > 0 }.showPlay
                    connection.send(when (deed) { Deed.NEXT -> PlayerAction.Next; Deed.PREVIOUS -> PlayerAction.Previous; else -> PlayerAction.PlayPause })
                    if (deed == Deed.PLAY_PAUSE && !plays) connection.state.first { it.isPlaying }
                }
            }
            player?.let { player -> Now.of(player)?.let { now.value = it } } ?: now.update { it?.paused() }
        } finally {
            // The service needs a moment until it runs by itself. Until then the connection keeps it alive.
            leaving = launch {
                delay(LEAVE_MS)
                this@Widgets.connection?.release()
                this@Widgets.connection = null
            }
        }
    }

    private companion object {
        const val FADE_MS = 800L
        const val TICK_MS = 10_000L
        const val CALM_TICK_MS = 60_000L
        const val WAIT_MS = 7000L
        const val LEAVE_MS = 5000L
        const val MOST_RECENTS = 10
        const val DAY_MS = 24 * 60 * 60_000L
        /** The system allows no more. */
        const val MOST_SIZES = 16
    }
}
