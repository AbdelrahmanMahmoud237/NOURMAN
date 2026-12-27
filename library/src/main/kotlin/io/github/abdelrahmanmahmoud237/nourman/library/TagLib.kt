// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

internal object TagLib {
    init { System.loadLibrary("nourman_tags") }

    /** Returns key, value, key, value... with technical keys starting with `~`, or null for unknown files. */
    @JvmStatic external fun read(fd: Int, name: String): Array<String>?

    /** Returns the front cover inside a file, or any other picture if it has none. */
    @JvmStatic external fun picture(fd: Int, name: String): ByteArray?
}
