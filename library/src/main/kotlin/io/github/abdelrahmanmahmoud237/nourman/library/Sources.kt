// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.util.Log
import java.io.File
import java.io.IOException

/** A file some source reported. [location] is the same whichever source found it. */
internal data class FoundFile(
    val location: String, val uri: Uri, val name: String, val folder: String, val size: Long, val modified: Long,
)

/** Somewhere music can be. Methods block. */
internal interface FileSource {
    fun list(): List<FoundFile>
    fun open(file: FoundFile): ParcelFileDescriptor?
}

internal abstract class ResolverSource(protected val resolver: ContentResolver) : FileSource {
    override fun open(file: FoundFile): ParcelFileDescriptor? = resolver.openFileDescriptor(file.uri, "r")
}

/** Everything Android has indexed. */
internal class MediaStoreSource(private val context: Context) : ResolverSource(context.contentResolver) {
    override fun list(): List<FoundFile> {
        if (!hasPermission(context)) return emptyList()
        val files = MediaStore.Files.getContentUri("external")
        val columns = arrayOf(FileColumns._ID, FileColumns.DATA, FileColumns.SIZE, FileColumns.DATE_MODIFIED, FileColumns.MEDIA_TYPE)
        val found = ArrayList<FoundFile>()
        // Android does not know many formats as audio, so all files are read and matched by extension.
        // Without an answer the songs are not gone. Better no scan than an empty library.
        (resolver.query(files, columns, null, null, null) ?: throw IOException("No media index")).use { c ->
            while (c.moveToNext()) {
                val path = c.getString(1) ?: continue
                val name = path.substringAfterLast('/')
                if (!AudioFormats.isWanted(name)) continue
                val place = place(path) ?: continue
                // Before Android 10, files deleted by other apps can stay in the index for days.
                if (Build.VERSION.SDK_INT < 29 && !File(path).exists()) continue
                if (NOT_MUSIC.any { place.second.startsWith(it) }) continue
                val root = if (c.getInt(4) == FileColumns.MEDIA_TYPE_AUDIO) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else files
                found += FoundFile(
                    "${place.first}:${place.second}", ContentUris.withAppendedId(root, c.getLong(0)), name,
                    folder(place.first, place.second), c.getLong(2), c.getLong(3),
                )
            }
        }
        return found
    }

    companion object {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        private val NOT_MUSIC = listOf("Android/", "Ringtones/", "Notifications/", "Alarms/")
        private val PATH = Regex("/storage/(?:emulated/\\d+|([^/]+))/(.+)")

        fun hasPermission(context: Context) =
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

        /** Splits a path into the volume name the storage provider uses and the path inside it. */
        fun place(path: String): Pair<String, String>? =
            PATH.matchEntire(path)?.destructured?.let { (card, inside) -> card.ifEmpty { "primary" } to inside }

        /** The [FoundFile.location] of the file that an address of Android's list leads to now. */
        fun locate(resolver: ContentResolver, uri: Uri): String? =
            resolver.query(uri, arrayOf(FileColumns.DATA), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?.let(::place)?.let { (volume, inside) -> "$volume:$inside" }

        /** The folder as shown to the user. */
        fun folder(volume: String, inside: String): String {
            val parent = inside.substringBeforeLast('/', "")
            return if (volume == "primary") parent.ifEmpty { "/" } else "$volume/$parent".trimEnd('/')
        }
    }
}

/** A folder the user picked, for places and formats Android does not index. */
internal class FolderSource(resolver: ContentResolver, private val tree: Uri) : ResolverSource(resolver) {
    override fun list(): List<FoundFile> {
        val found = ArrayList<FoundFile>()
        val pending = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree) to ""))
        val seen = HashSet<String>()
        while (pending.isNotEmpty()) {
            val (id, path) = pending.removeLast()
            if (!seen.add(id)) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            resolver.query(children, COLUMNS, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val child = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == Document.MIME_TYPE_DIR) { pending += child to "$path/$name"; continue }
                    if (!AudioFormats.isWanted(name)) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child)
                    val local = tree.authority == STORAGE && ':' in child
                    val (volume, inside) = if (local) child.split(':', limit = 2) else listOf("", "")
                    found += FoundFile(
                        if (local) child else uri.toString(), uri, name,
                        if (local) MediaStoreSource.folder(volume, inside) else path.ifEmpty { "/" }, c.getLong(3), c.getLong(4) / 1000,
                    )
                }
            }
        }
        return found
    }

    companion object {
        private const val STORAGE = "com.android.externalstorage.documents"
        private val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
    }
}

/** All places music comes from right now. A folder that fails counts as empty, for example on a removed card. */
internal class AllSources(private val context: Context) : FileSource {
    private val store = MediaStoreSource(context)

    override fun list(): List<FoundFile> {
        val folders = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
            .map { FolderSource(context.contentResolver, it.uri) }
        val found = LinkedHashMap<String, FoundFile>()
        store.list().associateByTo(found) { it.location }
        for (source in folders) try {
            source.list().forEach { found.putIfAbsent(it.location, it) }
        } catch (e: Exception) { // storage providers of other apps can throw anything
            Log.w("nourman", "Cannot list a music source: ${e.javaClass.simpleName}")
        }
        return found.values.toList()
    }

    override fun open(file: FoundFile) = store.open(file)
}
