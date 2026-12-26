// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException

/** Reads the picture that belongs to a song. Methods block. */
internal object Artwork {
    /** The picture inside the file comes first, then one next to it. Null if there is none. Fails if it cannot be read now. */
    fun load(context: Context, source: ArtSource): ByteArray? {
        val resolver = context.contentResolver
        val uri = Uri.parse(source.uri)
        if (source.art) {
            resolver.expect(uri) { it == source.location }
            resolver.openFileDescriptor(uri, "r")?.use { TagLib.picture(it.fd, source.name) }?.let { return it }
        }
        if (source.cover != null) {
            val cover = Uri.parse(source.cover)
            resolver.expect(cover) { folder(it) == folder(source.location) && AudioFormats.coverRank(it.substringAfterLast('/').substringAfter(':')) != null }
            return resolver.openInputStream(cover)?.use { it.readBytes() }
        }
        if (source.art && Build.VERSION.SDK_INT >= 33 && uri.authority == MediaStore.AUTHORITY) {
            // The file could be opened, so this only means that there is no picture.
            val bitmap = try { resolver.loadThumbnail(uri, Size(MAX, MAX), null) } catch (e: IOException) { return null }
            return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
        }
        return null
    }

    /**
     * When Android makes its list of files anew, an old address can lead to another file until the next scan. A picture from there
     * would be kept as the cover of this song.
     */
    private fun ContentResolver.expect(uri: Uri, isRight: (location: String) -> Boolean) {
        if (uri.authority == MediaStore.AUTHORITY && MediaStoreSource.locate(this, uri)?.let(isRight) != true) throw FileNotFoundException("$uri")
    }

    private fun folder(location: String) = location.substringBeforeLast('/', "")

    private const val MAX = 1200
}
