// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Palette
import io.github.abdelrahmanmahmoud237.nourman.theme.Tone
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Loads covers in the size they are shown in. Small ones are kept on disk, because reading a large picture out of
 * a music file for every row of a grid is too slow. [read] returns the original picture, or null if there is none, and fails
 * with an [IOException] if it cannot be read now.
 */
class Covers(context: Context, private val read: suspend (art: String) -> ByteArray?) {
    /** [TINY] is for the rows of lists, [SMALL] for grids and shelves, and [FULL] is as wide as the screen. */
    enum class Size { TINY, SMALL, NOTIFICATION, FULL }

    private val folder = File(context.cacheDir, "covers")
    private val fullPixels = context.resources.displayMetrics.widthPixels.coerceIn(480, 1200)
    // About a screen full of albums. The memory class alone says nothing: some phones with 2 GB allow each app 512 MB.
    private val small = cache((context.getSystemService(ActivityManager::class.java).memoryClass / 8).coerceAtMost(16) * MB)
    // What Android scales the picture of a media notification down to, as far as that is worth the memory.
    private val notificationPixels = (320 * context.resources.displayMetrics.density).toInt().coerceIn(320, 720)
    private val full = cache(fullPixels * fullPixels * 4 * 2)
    /** What has no picture. */
    private val none = ConcurrentHashMap.newKeySet<String>()
    /** Counts how often [retry] was called. */
    private val chances = MutableStateFlow(0)
    // Few at a time: more would take the processor from scrolling. Rows that scroll away leave the line.
    private val worker = Dispatchers.IO.limitedParallelism(2)

    private fun cache(bytes: Int) = object : LruCache<Pair<String, Size>, ImageBitmap>(bytes) {
        override fun sizeOf(key: Pair<String, Size>, value: ImageBitmap) = value.width * value.height * 4
    }

    private fun cache(size: Size) = if (size <= Size.SMALL) small else full

    fun cached(art: String, size: Size): ImageBitmap? = cache(size)[art to size]

    /** What can be shown until [size] was read: rather a larger one than a smaller one. */
    fun instead(art: String, size: Size): ImageBitmap? =
        (Size.entries.drop(size.ordinal) + Size.entries.take(size.ordinal).asReversed()).firstNotNullOfOrNull { cached(art, it) }

    suspend fun load(art: String, size: Size): ImageBitmap? {
        cached(art, size)?.let { return it }
        if (art in none) return null
        return withContext(worker) { decode(art, size) }?.asImageBitmap()?.also {
            it.prepareToDraw()
            // Looking at it makes it the last one to go.
            playing?.let { full[it to Size.FULL] }
            cache(size).put(art to size, it)
        }
    }

    /** Like [load], but waits for a picture that cannot be read yet, and for ever if there is none. */
    suspend fun await(art: String, size: Size): ImageBitmap = chances.mapNotNull { load(art, size) }.first()

    /** Call after a scan. It finds files that have another address now, as after a memory card was away, so their covers can be read again. */
    fun retry() = chances.update { it + 1 }

    /** The song that plays. The player can be opened at any time, so its cover stays, whatever else is looked at. */
    @Volatile private var playing: String? = null

    /** An open player keeps the covers of the previous, [current] and next song, a closed one only the current one and that of an open album. */
    fun keep(current: String?, neighbors: Boolean) {
        playing = current?.also { full[it to Size.FULL] }
        full.resize(fullPixels * fullPixels * 4 * if (neighbors) 3 else 2)
    }

    /** 0 stands for covers without a color. */
    private val tones = LruCache<String, Int>(500)
    fun knownTone(art: String): Int? = tones[art]?.takeIf { it != 0 }

    /** The color of the light a cover gives. Null if it is gray or cannot be read. */
    suspend fun tone(art: String): Int? {
        tones[art]?.let { return it.takeIf { it != 0 } }
        val image = load(art, Size.TINY)?.asAndroidBitmap() ?: return null
        val tone = withContext(Dispatchers.Default) {
            Tone.of(IntArray(TONE * TONE) { i -> image.getPixel((i % TONE * 2 + 1) * image.width / (2 * TONE), (i / TONE * 2 + 1) * image.height / (2 * TONE)) })
        }
        tones.put(art, tone ?: 0)
        return tone
    }

    /** For the notification, which keeps its own copy. */
    suspend fun bitmap(art: String): Bitmap? = withContext(worker) { decode(art, Size.NOTIFICATION) }

    private suspend fun decode(art: String, size: Size): Bitmap? {
        val file = File(folder, art)
        if (size <= Size.SMALL) {
            val options = BitmapFactory.Options().apply { inSampleSize = if (size == Size.TINY) 2 else 1 }
            BitmapFactory.decodeFile(file.path, options)?.let { file.setLastModified(System.currentTimeMillis()); return it }
        }
        val data = try { read(art) } catch (e: IOException) { return null }
        val target = when (size) { Size.TINY, Size.SMALL -> SMALL_PIXELS; Size.NOTIFICATION -> notificationPixels; Size.FULL -> fullPixels }
        val bitmap = data?.let { shrink(it, target) }
        if (bitmap == null) none += art else if (size <= Size.SMALL) save(bitmap, file)
        return if (size == Size.TINY) bitmap?.times(0.5f) else bitmap
    }

    private fun shrink(data: ByteArray, target: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
        val shortest = minOf(options.outWidth, options.outHeight)
        if (shortest <= 0) return null
        options.inSampleSize = 1
        while (shortest / (options.inSampleSize * 2) >= target) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val decoded = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null
        val scale = target.toFloat() / minOf(decoded.width, decoded.height)
        return if (scale >= 1) decoded else decoded.times(scale)
    }

    /** The large original goes now. Waiting for the garbage collector lets many of them pile up when songs change quickly. */
    private fun Bitmap.times(scale: Float): Bitmap =
        Bitmap.createScaledBitmap(this, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true).also { if (it !== this) recycle() }

    private fun save(bitmap: Bitmap, file: File) = try {
        folder.mkdirs()
        val part = File.createTempFile("new", null, folder)
        part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        part.renameTo(file)
    } catch (e: IOException) {
        false // a full disk only costs speed
    }

    /** Deletes the covers that were not used for the longest time once they take too much space. Call when idle. */
    suspend fun trim() = withContext(worker) {
        var left = MAX_DISK
        // The dates are read once: covers that are shown meanwhile change theirs, and sorting by moving values fails.
        folder.listFiles()?.map { it to it.lastModified() }?.sortedByDescending { it.second }?.forEach { (file, _) -> left -= file.length(); if (left < 0) file.delete() }
    }

    companion object {
        private const val MB = 1024 * 1024
        private const val SMALL_PIXELS = 360
        const val TINY_PIXELS = SMALL_PIXELS / 2
        /** So many points along each side are enough to know the color of a cover. */
        private const val TONE = 24
        private const val MAX_DISK = 96L * MB

        /** The address of a cover inside this app, used in the queue. */
        fun uri(art: String): Uri = Uri.fromParts("nourman-art", art, null)
        fun art(uri: Uri): String? = uri.takeIf { it.scheme == "nourman-art" }?.schemeSpecificPart
    }
}

val LocalCovers = staticCompositionLocalOf<Covers> { error("No Covers") }

/** A cover, or an empty moon where the music has none. */
@Composable
fun Cover(art: String?, size: Covers.Size, modifier: Modifier = Modifier) {
    val covers = LocalCovers.current
    var image by remember(art, size) { mutableStateOf(art?.let { covers.cached(it, size) }) }
    LaunchedEffect(art, size) { if (image == null && art != null) image = covers.await(art, size) }
    val shown = image ?: art?.let { covers.instead(it, size) }
    if (shown != null) return Image(shown, null, modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    val colors = Nour.colors
    Spacer(modifier.fillMaxSize().drawBehind { noCover(colors) })
}

/** The empty moon. */
internal fun DrawScope.noCover(colors: Palette) {
    drawRect(colors.raised)
    drawCircle(colors.line, size.minDimension * 0.33f, style = Stroke(1.dp.toPx()))
}
