// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/** Where files from another phone go. Called on any thread but the main one. */
interface Shelf {
    /** What the user has to allow first. Null if nothing is missing. */
    val permission: String?
    /** Bytes that may be written. */
    fun room(): Long
    /** A place for a new file. Null if there is none, for example because the user does not allow it. */
    fun place(parcel: Parcel): Place?

    interface Place {
        val output: OutputStream
        /** The file is complete. Returns false if it could not be kept. */
        fun keep(): Boolean
        fun drop()
    }

    companion object {
        /** A name from another phone must not lead out of the folder, hide the file or be longer than files can be called. */
        fun clean(name: String, fallback: String, mostBytes: Int = 180): String {
            val safe = name.map { if (it in "\\/:*?\"<>|" || it.isISOControl()) '_' else it }.joinToString("").trim(' ', '.')
            var end = safe.length
            while (safe.substring(0, end).toByteArray().size > mostBytes) end--
            if (end in 1 until safe.length && safe[end - 1].isHighSurrogate()) end--
            return safe.substring(0, end).trim(' ', '.').ifEmpty { fallback }
        }

        fun fileName(name: String): String {
            val extension = name.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.take(8)
            return clean(name.substringBeforeLast('.'), "Song") + if (extension.isEmpty()) "" else ".$extension"
        }
    }
}

/** The folder Music/NOURMAN, or Download/NOURMAN for what Android does not know as music, with a folder for each album. The library finds new files there by itself. */
class MusicShelf(context: Context) : Shelf {
    private val app = context.applicationContext

    override val permission: String?
        get() = Manifest.permission.WRITE_EXTERNAL_STORAGE.takeIf { Build.VERSION.SDK_INT < 29 && app.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    override fun room(): Long = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes - RESERVE }.getOrDefault(0).coerceAtLeast(0)

    override fun place(parcel: Parcel): Shelf.Place? = try {
        val name = Shelf.fileName(parcel.name)
        val folder = listOfNotNull(FOLDER, parcel.album?.let { Shelf.clean(it, "").ifEmpty { null } }).joinToString("/")
        if (Build.VERSION.SDK_INT >= 29) inStore(name, folder)
        else @Suppress("DEPRECATION") inFolder(name, File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), folder))
    } catch (e: Exception) { // no permission, no storage, or a media store that does not like something about the file
        Log.w("nourman", "No place for a file: ${e.javaClass.simpleName}")
        null
    }

    private fun inStore(name: String, folder: String): Shelf.Place? {
        if (Build.VERSION.SDK_INT < 29) return null
        val resolver = app.contentResolver
        val extension = name.substringAfterLast('.').lowercase()
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
        fun insert(list: Uri, folder: String, type: String): Uri? = resolver.insert(
            list,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        )
        // From Android 11 on, the music folder takes only what Android itself knows as audio. APE and some others go to the downloads.
        // An unknown extension stays as it is only if the type is unknown, too.
        val uri = try {
            insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), "${Environment.DIRECTORY_MUSIC}/$folder", type?.takeIf { it.startsWith("audio/") } ?: "audio/x-$extension")
        } catch (e: IllegalArgumentException) {
            insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), "${Environment.DIRECTORY_DOWNLOADS}/$folder", type ?: "application/octet-stream")
        } ?: return null
        val output = resolver.openOutputStream(uri, "w") ?: return null.also { resolver.delete(uri, null, null) }
        return object : Shelf.Place {
            override val output = output
            override fun keep(): Boolean = try {
                output.close()
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0
            } catch (e: Exception) { drop(); false }
            override fun drop() { quietly { output.close() }; quietly { resolver.delete(uri, null, null) } }
        }
    }

    /** Before Android 10 files are written directly. Others see them only when they are complete. */
    private fun inFolder(name: String, folder: File): Shelf.Place? {
        if (!folder.isDirectory && !folder.mkdirs()) return null
        val part = File.createTempFile("receiving", ".part", folder)
        val output = FileOutputStream(part)
        return object : Shelf.Place {
            override val output: OutputStream = output
            override fun keep(): Boolean {
                val done = runCatching(output::close).isSuccess
                val target = generateSequence(1) { it + 1 }
                    .map { File(folder, if (it == 1) name else "${name.substringBeforeLast('.')} ($it).${name.substringAfterLast('.')}") }.first { !it.exists() }
                if (!done || !part.renameTo(target)) return false.also { part.delete() }
                MediaScannerConnection.scanFile(app, arrayOf(target.path), null, null)
                return true
            }
            override fun drop() { quietly { output.close() }; part.delete() }
        }
    }

    private companion object {
        const val FOLDER = "NOURMAN"
        /** Phones become slow and strange when they are full. */
        const val RESERVE = 200L * 1024 * 1024
    }
}
