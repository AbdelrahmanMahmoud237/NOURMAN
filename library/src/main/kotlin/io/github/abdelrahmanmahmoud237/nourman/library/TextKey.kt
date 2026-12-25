// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import java.text.Normalizer
import java.util.Locale

/**
 * Turns text into a key for sorting, grouping and matching: no case, accents, Arabic diacritics or
 * letter variants, and no leading punctuation. Never shown to the user.
 */
internal object TextKey {
    private val SPACES = Regex("\\s+")
    private val LEADING = Regex("^[^\\p{L}\\p{N}]+")

    fun of(text: String): String {
        val clean = SPACES.replace(fold(text), " ").trim()
        // A title made only of symbols keeps them.
        return LEADING.replace(clean, "").ifEmpty { clean }
    }

    /** Only the letters are made comparable. Everything else stays as it is. */
    fun fold(text: String): String {
        val plain = if (text.all { it.code < 128 }) text else Normalizer.normalize(text, Normalizer.Form.NFKD)
        return buildString(plain.length) {
            for (c in plain.lowercase(Locale.ROOT)) if (!isAccent(c)) when (c) {
                'ٱ' -> append('ا')
                'ى', 'ی' -> append('ي')
                'ة' -> append('ه')
                'ک' -> append('ك')
                'ـ' -> Unit // stretches words, carries no meaning
                'ß' -> append("ss")
                'ø' -> append('o')
                'ł' -> append('l')
                'æ' -> append("ae")
                else -> append(c)
            }
        }
    }

    /**
     * Marks that people leave out when they type. Between U+0900 and U+1AB0, as in Hindi and Thai, marks are vowels and
     * other parts of the word, and U+3099 and U+309A make different letters in Japanese.
     */
    private fun isAccent(c: Char) = c.code >= 0x300 && Character.getType(c) == Character.NON_SPACING_MARK.toInt() &&
        (c < '\u0900' || c >= '\u1AB0' && c != '\u3099' && c != '\u309A')
}
