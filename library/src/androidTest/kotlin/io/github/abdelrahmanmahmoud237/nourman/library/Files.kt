// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal fun asset(name: String) = InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }

/** A real folder of real files, scanned the way storage is. */
internal class TestFolder(private val root: File) : FileSource {
    var opened = 0
        private set

    init { root.deleteRecursively(); root.mkdirs() }

    fun add(asset: String, path: String = asset, modified: Long = 1_700_000_000) = write(path, asset(asset), modified)
    fun write(path: String, bytes: ByteArray, modified: Long = 1_700_000_000) {
        val file = File(root, path)
        file.parentFile!!.mkdirs()
        file.writeBytes(bytes)
        file.setLastModified(modified * 1000)
    }
    fun move(from: String, to: String) {
        File(root, to).parentFile!!.mkdirs()
        check(File(root, from).renameTo(File(root, to)))
    }
    fun delete(path: String) = check(File(root, path).delete())

    override fun list(): List<FoundFile> = root.walk().filter { it.isFile }.map {
        val path = it.relativeTo(root).path
        FoundFile("test:$path", Uri.fromFile(it), it.name, path.substringBeforeLast('/', "/"), it.length(), it.lastModified() / 1000)
    }.toList()

    override fun open(file: FoundFile): ParcelFileDescriptor {
        synchronized(this) { opened++ }
        return ParcelFileDescriptor.open(File(file.uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
    }
}
