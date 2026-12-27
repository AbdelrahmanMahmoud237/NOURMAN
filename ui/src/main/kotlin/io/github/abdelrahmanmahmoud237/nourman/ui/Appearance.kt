// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.PowerManager
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.Page
import io.github.abdelrahmanmahmoud237.nourman.library.PageKind
import io.github.abdelrahmanmahmoud237.nourman.library.PageStyle
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.library.SongDetails
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import io.github.abdelrahmanmahmoud237.nourman.theme.Backdrop
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Typography
import io.github.abdelrahmanmahmoud237.nourman.theme.calm
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Context.appearance by preferencesDataStore("appearance", Storage.startOver)

/** Implemented by the application, so that everything shares the one [Appearance] of the process. */
interface AppearanceHost { val appearance: Appearance }

/** A [Look] with its font and picture loaded, ready to draw. */
@Immutable
data class Theme(val look: Look, val type: Typography = Typography(), val picture: ImageBitmap? = null)

/** How the app looks and is arranged, and what single pages change about it. One per process. */
class Appearance(context: Context, private val library: Library) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + Storage.handler)
    internal val fonts = LyricsFonts(app)
    /** What was saved. It is there before [custom], which waits until the main thread has time. */
    internal val stored: Deferred<Custom> = scope.async(Dispatchers.Default) {
        Custom.decode(runCatching { app.appearance.data.first().asMap() }.getOrDefault(emptyMap()).map { (key, value) -> key.name to value.toString() }.toMap())
    }
    private val mutableCustom = MutableStateFlow<Custom?>(null)
    /** Null until it was read, which takes a moment after the app starts. */
    val custom: StateFlow<Custom?> = mutableCustom

    // A finger on a slider changes a page many times a second. What is not written down yet is kept here.
    private val edited = MutableStateFlow<Map<Page, Map<String, String>>>(emptyMap())
    private val writing = HashMap<Page, Job>()
    val pages: Flow<Map<Page, PageStyle>> = combine(library.pages, edited) { saved, edited ->
        if (edited.isEmpty()) saved else saved + edited.mapValues { (page, look) -> PageStyle(look, saved[page]?.image) }
    }.distinctUntilChanged()

    // A picture for the general look and one for a page. Each takes up to 6 MB.
    private val pictures = LruCache<String, ImageBitmap>(2)
    private var type = Look.FONTS[0] to Typography()

    private val power = app.getSystemService(PowerManager::class.java)
    private val saver = MutableStateFlow(power.isPowerSaveMode)
    private val calm = MutableStateFlow(false)
    /** Whether low-power mode is on right now. [Nour.calm] says the same to everything that moves. */
    val isCalm: StateFlow<Boolean> = calm
    private fun setCalm(mode: LowPower, saver: Boolean) {
        val now = when (mode) { LowPower.AUTO -> saver; LowPower.ON -> true; LowPower.OFF -> false }
        Nour.calm = now
        calm.value = now
    }

    init {
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { saver.value = power.isPowerSaveMode }
        }, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch { combine(mutableCustom.filterNotNull().map { it.lowPower }, saver, ::Pair).collect { (mode, saver) -> setCalm(mode, saver) } }
        scope.launch {
            val custom = stored.await()
            // Before the first picture of the app is drawn.
            setCalm(custom.lowPower, saver.value)
            mutableCustom.value = custom
            save(mutableCustom.value!!)
        }
    }

    @OptIn(FlowPreview::class)
    private suspend fun save(custom: Custom) {
        var last = custom
        mutableCustom.filterNotNull().debounce(WAIT_MS).collect { now ->
            if (now == last) return@collect
            last = now
            Storage.attempt { app.appearance.edit { settings -> now.encode().forEach { (name, value) -> settings[stringPreferencesKey(name)] = value } } }
        }
    }

    fun update(change: (Custom) -> Custom) = mutableCustom.update { it?.let(change) }

    /** Changes the look of a page. [look] is what differs from the pages and the general look below it. */
    fun setPageLook(page: Page, look: Map<String, String>) {
        edited.update { it + (page to look) }
        writing[page]?.cancel()
        writing[page] = scope.launch { delay(WAIT_MS); library.setPageLook(page, look) }
    }

    /**
     * What the last of [pages] looks like: the general look, with the changes of each page on top of those before.
     * Low-power mode does not change it while it is [designing].
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun theme(pages: List<Page>, designing: Boolean = false): Flow<Theme> = combine(look(pages), isCalm) { look, calm ->
        if (calm && !designing) look.calm() else look
    }.distinctUntilChanged().mapLatest { look ->
        Theme(look, type(look.font), look.image?.takeIf { look.backdrop == Backdrop.IMAGE }?.let { picture(it) })
    }

    /** The general look does not wait for the database, so the app can show itself early. */
    fun look(pages: List<Page>): Flow<Look> = if (pages.isEmpty()) custom.filterNotNull().map { look(it, pages, emptyMap()) }.distinctUntilChanged()
        else combine(custom.filterNotNull(), this.pages) { custom, styles -> known = styles; look(custom, pages, styles) }.distinctUntilChanged()

    private fun look(custom: Custom, pages: List<Page>, styles: Map<Page, PageStyle>): Look {
        fun Look.and(changes: Map<String, String>) = with(changes).let { if ("fogColor" in changes && "lit" !in changes) it.copy(lit = false) else it }
        return pages.fold(Look().and(custom.look)) { look, page -> look.and(styles[page]?.look.orEmpty().filterKeys(Look.OF_PAGES::contains)) }
    }

    /** What pages looked like when somebody last asked. */
    private var known: Map<Page, PageStyle>? = null

    /** The same as [theme], if everything for it is in memory. It saves a page from beginning in another look than its own. */
    fun known(pages: List<Page>): Theme? {
        val custom = custom.value ?: return null
        val look = look(custom, pages, (if (pages.isEmpty()) emptyMap() else known) ?: return null).let { if (isCalm.value) it.calm() else it }
        val picture = if (look.backdrop == Backdrop.IMAGE) look.image?.let { pictures[it] ?: return null } else null
        return Theme(look, if (type.first == look.font) type.second else return null, picture)
    }

    private suspend fun type(font: String): Typography {
        if (type.first != font) type = font to
            if (font == Look.FONTS[0]) Typography() else Typography().with(fonts.family(font, 300), fonts.family(font, 400), fonts.family(font, 600))
        return type.second
    }

    // Pictures for backgrounds and covers.

    suspend fun picture(name: String): ImageBitmap? = pictures[name] ?: withContext(Dispatchers.IO) {
        library.pictures.file(name)?.let { BitmapFactory.decodeFile(it.path) }?.asImageBitmap()?.also(ImageBitmap::prepareToDraw)
    }?.also { pictures.put(name, it) }

    /** Colors from all over a picture, to tell whether text on it can be read. */
    suspend fun colors(name: String): List<Int> {
        val picture = picture(name) ?: return emptyList()
        return withContext(Dispatchers.Default) {
            val small = Bitmap.createScaledBitmap(picture.asAndroidBitmap(), 8, 8, true)
            IntArray(64).also { small.getPixels(it, 0, 8, 0, 0, 8, 8) }.toList()
        }
    }

    /** Opens a picture to cut it, upright and not larger than needed. Null if it cannot be read. */
    suspend fun open(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
            if (size.outWidth <= 0) return@withContext null
            val options = BitmapFactory.Options().apply { inSampleSize = 1 }
            while (maxOf(size.outWidth, size.outHeight) / (options.inSampleSize * 2) >= OPEN_PIXELS) options.inSampleSize *= 2
            val bitmap = app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return@withContext null
            // Cameras store pictures lying down and note which way is up.
            val turn = app.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
                }
            } ?: 0f
            if (turn == 0f) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(turn) }, true)
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) { // storage providers of other apps can throw anything
            Log.w("nourman", "Cannot open a picture: ${e.javaClass.simpleName}")
            null
        }
    }

    /** Keeps [part] of a picture in the app, not longer than [longest] pixels, and returns its name. Null if there is no space left. */
    suspend fun keep(picture: Bitmap, part: Rect, longest: Int): String? = withContext(Dispatchers.IO) {
        val cut = Bitmap.createBitmap(picture, part.left, part.top, part.width(), part.height())
        val scale = longest.toFloat() / maxOf(cut.width, cut.height)
        val small = if (scale >= 1) cut else Bitmap.createScaledBitmap(cut, (cut.width * scale).toInt().coerceAtLeast(1), (cut.height * scale).toInt().coerceAtLeast(1), true)
        val data = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        try { library.pictures.add(data) } catch (e: IOException) { null }
    }

    /** Gives a page a cover, or its old one back if [image] is null, also where its songs are queued already. */
    suspend fun setCover(page: Page, image: String?, connection: PlayerConnection) {
        library.setPageImage(page, image)
        val songs = when (page.kind) {
            PageKind.SONG -> library.songsById(listOf(page.key.toLong())).filterNotNull()
            PageKind.ALBUM -> library.songList(Scope.In(GroupKind.ALBUM, page.key), emptyList())
            else -> return
        }
        connection.setCovers(songs.associate { it.id to it.art })
    }

    /** Deletes pictures nothing uses any more. Call when idle. */
    suspend fun clean() {
        val custom = custom.filterNotNull().first()
        val looks = listOf(custom.look) + custom.presets.map { it.changes } + library.exportPages().flatMap { listOf(it.style.look, mapOf("image" to it.style.image.orEmpty())) }
        library.pictures.clean(looks.mapNotNullTo(HashSet()) { it["image"] })
    }

    /** Puts everything back that a backup contains. */
    internal fun replace(custom: Custom) {
        writing.values.forEach(Job::cancel)
        writing.clear()
        edited.value = emptyMap()
        mutableCustom.value = custom
    }

    companion object {
        private const val WAIT_MS = 400L
        private const val OPEN_PIXELS = 1600
        const val COVER_PIXELS = 1200
        const val BACKGROUND_PIXELS = 1440
    }
}

val LocalCustom = staticCompositionLocalOf { Custom() }

/** For parts of the app that find the look of a page themselves. Null in previews and tests of single parts. */
val LocalAppearance = staticCompositionLocalOf<Appearance?> { null }

/** The theme for [pages]. It stays as it is until the next one is loaded, and is null only until the first one is. */
@Composable
fun rememberTheme(appearance: Appearance, pages: List<Page>, designing: Boolean = false): State<Theme?> {
    val theme = remember(appearance) { mutableStateOf(if (designing) null else appearance.known(pages)) }
    LaunchedEffect(appearance, pages) { appearance.theme(pages, designing).collect { theme.value = it } }
    return theme
}

/** The pages a song takes its look from, the most general first. */
fun pages(song: Long?, details: SongDetails?): List<Page> = if (song == null || details == null) emptyList() else listOfNotNull(
    Page(PageKind.FOLDER, details.folder), details.albumId?.let { Page(PageKind.ALBUM, it) }, Page(PageKind.SONG, song),
)

/** The pages the list on screen takes its look from. Playlists also take it from the folders they were opened from. */
val LibraryUi.pages: List<Page> get() = when (val top = top) {
    is Place.OfGroup -> when (top.kind) {
        GroupKind.ALBUM -> PageKind.ALBUM
        GroupKind.ARTIST, GroupKind.ALBUM_ARTIST -> PageKind.ARTIST
        GroupKind.FOLDER -> PageKind.FOLDER
        else -> null
    }?.takeIf { top.group.key.isNotEmpty() }.let { listOfNotNull(it?.let { kind -> Page(kind, top.group.key) }) }
    is Place.OfPlaylist -> trail.filterIsInstance<Place.OfPlaylist>().map { Page(PageKind.PLAYLIST, it.playlist.id) }
    else -> emptyList()
}
