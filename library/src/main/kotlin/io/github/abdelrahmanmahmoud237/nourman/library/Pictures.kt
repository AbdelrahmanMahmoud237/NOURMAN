// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pictures the user chose, kept in the app and named after their content. Music files are never touched. */
class Pictures internal constructor(private val folder: File) {
    /** Keeps the content of an image file and returns its name. */
    suspend fun add(content: ByteArray): String = withContext(Dispatchers.IO) {
        val name = MessageDigest.getInstance("SHA-256").digest(content).take(16).joinToString("") { "%02x".format(Locale.ROOT, it) }
        val file = File(folder, name)
        if (!file.exists()) {
            folder.mkdirs()
            val target = AtomicFile(file)
            val out = target.startWrite()
            try { out.write(content); target.finishWrite(out) } catch (e: java.io.IOException) { target.failWrite(out); throw e }
        } else file.setLastModified(System.currentTimeMillis()) // used again, so not to be cleaned up
        name
    }

    /** Null if there is no picture of that name. */
    fun file(name: String): File? = if (isName(name)) File(folder, name).takeIf { it.exists() } else null

    /** Deletes what is not in [used]. Recent ones stay, because an undo may bring them back. */
    suspend fun clean(used: Set<String>) = withContext(Dispatchers.IO) {
        val old = System.currentTimeMillis() - DAY_MS
        folder.listFiles()?.forEach { if (it.name !in used && it.lastModified() < old) it.delete() }
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private val NAME = Regex("[0-9a-f]{32}")
        /** Tells these pictures from the covers of songs. */
        fun isName(art: String) = NAME.matches(art)
    }
}
