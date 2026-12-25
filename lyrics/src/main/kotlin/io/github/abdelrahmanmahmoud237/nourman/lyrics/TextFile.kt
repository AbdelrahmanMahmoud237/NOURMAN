// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.lyrics

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Locale

/** Reads text files that do not say how they are encoded. */
object TextFile {
    private val BY_LANGUAGE = mapOf(
        "ar" to "windows-1256", "fa" to "windows-1256", "ur" to "windows-1256", "he" to "windows-1255", "iw" to "windows-1255",
        "el" to "windows-1253", "ru" to "windows-1251", "uk" to "windows-1251", "bg" to "windows-1251", "sr" to "windows-1251",
        "zh" to "GB18030", "ja" to "Shift_JIS", "ko" to "EUC-KR", "th" to "TIS-620",
    )
    private const val ALEF = 0xC7 // in windows-1256

    /**
     * Unicode is recognized for certain. Older encodings are guessed: rare foreign letters mean a western language, many
     * mean another script. Arabic shows by its most common letter, and otherwise the phone's [language] decides.
     */
    fun decode(bytes: ByteArray, language: String = Locale.getDefault().language): String {
        fun at(i: Int) = bytes.getOrElse(i) { 0 }.toInt() and 0xFF
        if (at(0) == 0xFF && at(1) == 0xFE || at(0) == 0xFE && at(1) == 0xFF) return String(bytes, Charsets.UTF_16)
        strict(bytes, Charsets.UTF_8)?.let { return it.removePrefix("\uFEFF") }
        val high = bytes.count { it < 0 }
        val latin = bytes.count { it in 'a'.code..'z'.code || it in 'A'.code..'Z'.code }
        if (high < latin) return String(bytes, Charset.forName("windows-1252"))
        val alefs = bytes.count { it.toInt() and 0xFF == ALEF }
        val names = listOfNotNull("windows-1256".takeIf { alefs * 20 > high }, BY_LANGUAGE[language], "windows-1251", "windows-1252")
        return names.firstNotNullOfOrNull { name -> if (Charset.isSupported(name)) strict(bytes, Charset.forName(name)) else null }
            ?: String(bytes, Charsets.ISO_8859_1)
    }

    private fun strict(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
