// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import java.text.Normalizer
import java.util.Locale

/**
 * Turns text into a key for sorting, grouping and matching: no case, accents, Arabic diacritics or
 * letter variants, and no leading punctuation. Never shown to the user.
 */
internal object TextKey {
    private val MARKS = Regex("\\p{M}+")
    private val SPACES = Regex("\\s+")
    private val LEADING = Regex("^[^\\p{L}\\p{N}]+")

    fun of(text: String): String {
        val plain = if (text.all { it.code < 128 }) text
            else MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFKD), "")
        val folded = buildString(plain.length) {
            for (c in plain.lowercase(Locale.ROOT)) when (c) {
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
        val clean = SPACES.replace(folded, " ").trim()
        // A title made only of symbols keeps them.
        return LEADING.replace(clean, "").ifEmpty { clean }
    }
}
