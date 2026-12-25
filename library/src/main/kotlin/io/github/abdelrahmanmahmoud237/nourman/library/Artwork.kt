// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import java.io.ByteArrayOutputStream

/** Reads the picture that belongs to a song. Methods block. */
internal object Artwork {
    /** The picture inside the file comes first, then one next to it. */
    fun load(context: Context, source: ArtSource): ByteArray? {
        val resolver = context.contentResolver
        val uri = Uri.parse(source.uri)
        if (source.art) resolver.openFileDescriptor(uri, "r")?.use { TagLib.picture(it.fd, source.name) }?.let { return it }
        if (source.cover != null) return resolver.openInputStream(Uri.parse(source.cover))?.use { it.readBytes() }
        if (source.art && Build.VERSION.SDK_INT >= 33 && uri.authority == MediaStore.AUTHORITY) {
            val bitmap = resolver.loadThumbnail(uri, Size(MAX, MAX), null)
            return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
        }
        return null
    }

    private const val MAX = 1200
}
