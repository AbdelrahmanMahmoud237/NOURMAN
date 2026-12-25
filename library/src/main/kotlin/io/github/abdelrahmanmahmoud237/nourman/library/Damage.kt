// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.Context
import android.util.Log
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import java.io.File
import java.io.IOException

/**
 * A database file can break, for example when a phone loses power while it writes. Then the app would end at every start.
 * The first time this shows, a mark is left. At the next start the broken file is put aside and the library is built anew.
 */
internal class Damage(context: Context) {
    private val database = context.getDatabasePath("library.db")
    /** The saved queue. Its numbers would belong to other songs in a new library. */
    private val queue = listOf("queue", "queue.place").map { File(context.noBackupFilesDir, it) }
    private val mark = File(context.noBackupFilesDir, "library.damaged")

    fun note(e: Throwable) {
        if (Storage.isDamage(e)) try { mark.createNewFile() } catch (_: IOException) { }
    }

    /** Call before the database is opened. True if it had to start over. */
    fun repair(): Boolean {
        val broken = mark.exists() || database.exists() && !hasHeader()
        if (!broken) return false
        Log.w("nourman", "The library was damaged and starts over")
        // Kept, because somebody may be able to save playlists from it.
        database.renameTo(File(database.path + ".damaged"))
        for (end in listOf("-wal", "-shm", ".lck")) File(database.path + end).delete()
        queue.forEach(File::delete)
        mark.delete()
        return true
    }

    /** An empty file is a new database. */
    private fun hasHeader() = database.length() == 0L || try {
        database.inputStream().use { file -> ByteArray(HEADER.size).let { file.read(it) == it.size && it.contentEquals(HEADER) } }
    } catch (e: IOException) { true }

    private companion object { val HEADER = "SQLite format 3\u0000".toByteArray() }
}
