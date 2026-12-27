// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.abdelrahmanmahmoud237.nourman.library.LyricsStore.Companion.isBinary
import io.github.abdelrahmanmahmoud237.nourman.library.LyricsStore.Companion.readNBytesCompat
import io.github.abdelrahmanmahmoud237.nourman.lyrics.TextFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Files the user picks one by one. */
object LyricsFiles {
    /** The name of a picked file. Blocks. */
    fun name(context: Context, uri: Uri): String = LyricsStore.name(context.contentResolver, uri)

    /** The text of a lyrics file, or null if it cannot be read or is no text. */
    suspend fun read(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(LyricsStore.MAX_TEXT) }
                ?.takeUnless { it.isBinary() }?.let(TextFile::decode)
        } catch (e: Exception) { // storage providers of other apps can throw anything
            Log.w("nourman", "Cannot read lyrics: ${e.javaClass.simpleName}")
            null
        }
    }

    /** The text of a playlist file, or null if it cannot be read. */
    suspend fun readPlaylist(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_PLAYLIST) }?.takeUnless { it.isBinary() }?.let(TextFile::decode)
        } catch (e: Exception) {
            Log.w("nourman", "Cannot read a playlist: ${e.javaClass.simpleName}")
            null
        }
    }

    private const val MAX_PLAYLIST = 8 shl 20

    /** Returns false if the file could not be written. */
    suspend fun write(context: Context, uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null
        } catch (e: Exception) {
            Log.w("nourman", "Cannot write lyrics: ${e.javaClass.simpleName}")
            false
        }
    }
}
