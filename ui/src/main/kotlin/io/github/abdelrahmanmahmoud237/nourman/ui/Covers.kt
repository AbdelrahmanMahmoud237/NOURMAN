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
import kotlinx.coroutines.withContext

/**
 * Loads covers in the size they are shown in. Small ones are kept on disk, because reading a large picture out of
 * a music file for every row of a grid is too slow. [read] returns the original picture.
 */
class Covers(context: Context, private val read: suspend (art: String) -> ByteArray?) {
    enum class Size { SMALL, NOTIFICATION, FULL }

    private val folder = File(context.cacheDir, "covers")
    private val fullPixels = context.resources.displayMetrics.widthPixels.coerceIn(480, 1200)
    // About a screen full of albums. The memory class alone says nothing: some phones with 2 GB allow each app 512 MB.
    private val small = cache((context.getSystemService(ActivityManager::class.java).memoryClass / 8).coerceAtMost(24) * MB)
    // What Android scales the picture of a media notification down to, as far as that is worth the memory.
    private val notificationPixels = (320 * context.resources.displayMetrics.density).toInt().coerceIn(320, 720)
    private val full = cache(fullPixels * fullPixels * 4 * 2)
    private val none = ConcurrentHashMap.newKeySet<String>()
    // Few at a time: more would take the processor from scrolling. Rows that scroll away leave the line.
    private val worker = Dispatchers.IO.limitedParallelism(2)

    private fun cache(bytes: Int) = object : LruCache<String, ImageBitmap>(bytes) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    private fun cache(size: Size) = if (size == Size.SMALL) small else full

    fun cached(art: String, size: Size): ImageBitmap? = cache(size)[art]

    suspend fun load(art: String, size: Size): ImageBitmap? {
        cached(art, size)?.let { return it }
        if (art in none) return null
        return withContext(worker) { decode(art, size) }?.asImageBitmap()?.also {
            it.prepareToDraw()
            cache(size).put(art, it)
        }
    }

    /** An open player keeps the covers of the previous, current and next song, a closed one only the current one and that of an open album. */
    fun keepNeighbors(keep: Boolean) = full.resize(fullPixels * fullPixels * 4 * if (keep) 3 else 2)

    /** 0 stands for covers without a color. */
    private val tones = LruCache<String, Int>(500)
    fun knownTone(art: String): Int? = tones[art]?.takeIf { it != 0 }

    /** The color of the light a cover gives. Null if it is gray or cannot be read. */
    suspend fun tone(art: String): Int? {
        tones[art]?.let { return it.takeIf { it != 0 } }
        val image = load(art, Size.SMALL)?.asAndroidBitmap() ?: return null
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
        if (size == Size.SMALL) BitmapFactory.decodeFile(file.path)?.let { file.setLastModified(System.currentTimeMillis()); return it }
        val data = read(art)
        val target = when (size) { Size.SMALL -> SMALL_PIXELS; Size.NOTIFICATION -> notificationPixels; Size.FULL -> fullPixels }
        val bitmap = data?.let { shrink(it, target) }
        if (bitmap == null) none += art else if (size == Size.SMALL) save(bitmap, file)
        return bitmap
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
        if (scale >= 1) return decoded
        // The large original goes now. Waiting for the garbage collector lets many of them pile up when songs change quickly.
        return Bitmap.createScaledBitmap(
            decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true,
        ).also { if (it !== decoded) decoded.recycle() }
    }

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
    LaunchedEffect(art, size) { if (image == null && art != null) image = covers.load(art, size) }
    val shown = image ?: art?.let { covers.cached(it, Covers.Size.SMALL) }
    if (shown != null) return Image(shown, null, modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    val colors = Nour.colors
    Spacer(modifier.fillMaxSize().drawBehind { noCover(colors) })
}

/** The empty moon. */
internal fun DrawScope.noCover(colors: Palette) {
    drawRect(colors.raised)
    drawCircle(colors.line, size.minDimension * 0.33f, style = Stroke(1.dp.toPx()))
}
