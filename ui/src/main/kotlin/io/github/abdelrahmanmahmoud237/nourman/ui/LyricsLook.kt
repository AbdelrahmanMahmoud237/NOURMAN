// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.abdelrahmanmahmoud237.nourman.library.LyricsFiles
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Align
import io.github.abdelrahmanmahmoud237.nourman.lyrics.LyricsStyle
import io.github.abdelrahmanmahmoud237.nourman.theme.Fonts
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A [LyricsStyle] with its fonts loaded, ready to draw. */
@Immutable
data class LyricsLook(val style: LyricsStyle, private val family: FontFamily, private val quietFamily: FontFamily) {
    val current = Color(style.current)
    val sung = Color(style.sung)
    val others = Color(style.others)
    val background = Color(style.background)

    /** For the line that is sung. */
    val active = text(family, style.weight, 1f)
    /** For all others: lighter and smaller. */
    val quiet = text(quietFamily, quietWeight(style.weight), QUIET_SIZE)

    private fun text(family: FontFamily, weight: Int, scale: Float) = TextStyle(
        fontFamily = family, fontWeight = FontWeight(weight), fontSize = (style.size * scale).sp, lineHeight = (style.spacing / 100f).em,
        letterSpacing = (style.tracking / 100f).em,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        // Start is the right side for a line in Arabic, whatever the language of the app is.
        textAlign = when (style.align) { Align.START -> TextAlign.Start; Align.CENTER -> TextAlign.Center; Align.END -> TextAlign.End },
    )

    companion object {
        const val QUIET_SIZE = 0.68f
        private fun quietWeight(weight: Int) = (weight - 200).coerceAtLeast(minOf(weight, 300))

        suspend fun load(style: LyricsStyle, fonts: LyricsFonts) =
            LyricsLook(style, fonts.family(style.font, style.weight), fonts.family(style.font, quietWeight(style.weight)))
    }
}

/** Fonts for lyrics: those of the app, those of the phone, and files the user imported. */
class LyricsFonts(context: Context) {
    private val app = context.applicationContext
    private val folder = File(app.filesDir, "fonts")

    /** Names for [LyricsStyle.font]. */
    suspend fun imported(): List<String> = withContext(Dispatchers.IO) {
        folder.list().orEmpty().sortedBy(String::lowercase).map { LyricsStyle.FILE + it }
    }

    suspend fun family(font: String, weight: Int): FontFamily = when (font) {
        "mono" -> Fonts.mono
        "sans" -> FontFamily.SansSerif
        "serif" -> FontFamily.Serif
        else -> font.takeIf { it.startsWith(LyricsStyle.FILE) }?.let { withContext(Dispatchers.IO) { load(file(it), weight) } }
            ?.let { FontFamily(it) } ?: Fonts.grotesk(weight)
    }

    private fun file(font: String) = File(folder, File(font.removePrefix(LyricsStyle.FILE)).name)

    /** Null if it is no font. A font without a weight axis ignores [weight]. */
    private fun load(file: File, weight: Int): Typeface? = try {
        if (!file.isFile) null else Typeface.Builder(file).setFontVariationSettings("'wght' $weight").build()
    } catch (e: RuntimeException) {
        null
    }

    /** Copies a font file into the app. Returns its name, or null if the file is no font. */
    suspend fun import(uri: Uri): String? = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val name = LyricsFiles.name(app, uri).replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trimStart('.').take(60).ifEmpty { "font" }
        val part = File.createTempFile("new", null, app.cacheDir)
        try {
            val copied = app.contentResolver.openInputStream(uri)?.use { input ->
                part.outputStream().use { output -> input.copyTo(output) } in 1..MAX_FONT
            } ?: false
            if (!copied || load(part, 400) == null) return@withContext null
            part.copyTo(File(folder, name), overwrite = true)
            LyricsStyle.FILE + name
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) { // storage providers of other apps can throw anything
            Log.w("nourman", "Cannot import a font: ${e.javaClass.simpleName}")
            null
        } finally {
            part.delete()
        }
    }

    suspend fun remove(font: String) { withContext(Dispatchers.IO) { file(font).delete() } }

    private companion object { const val MAX_FONT = 32L * 1024 * 1024 }
}
