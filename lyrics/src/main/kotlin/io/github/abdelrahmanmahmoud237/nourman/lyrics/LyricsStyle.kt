// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.lyrics

/** How the line that is sung stands out, besides its size. */
enum class Highlight { WORDS, MARKER, BLOCK }
/** How the lines move on. */
enum class Motion { GLIDE, FADE, NONE }
enum class Align { START, CENTER, END }
enum class Backdrop { NIGHT, COVER, COLOR }

/**
 * How lyrics look. Colors are ARGB. The defaults are the design's.
 *
 * It is saved as the values that differ, so what a song changes sits on top of what all songs use, and everything else
 * follows along when the general look changes.
 */
data class LyricsStyle(
    /** One of [FONTS], or the name of an imported file after `file:`. */
    val font: String = FONTS[0],
    /** Of the current line, in sp. The others are smaller by a fixed proportion. */
    val size: Int = 36,
    val weight: Int = 500,
    /** Of wrapped lines, in percent of the size. */
    val spacing: Int = 115,
    /** Between lines, in dp. */
    val gap: Int = 24,
    /** In hundredths of the size. */
    val tracking: Int = -1,
    val align: Align = Align.START,
    val current: Int = 0xFFF2F3F4.toInt(),
    val sung: Int = 0xFFFF6B57.toInt(),
    /** Of the line that comes next. Lines further away fade. */
    val others: Int = 0xFFD5D7DA.toInt(),
    val highlight: Highlight = Highlight.WORDS,
    val motion: Motion = Motion.GLIDE,
    val backdrop: Backdrop = Backdrop.NIGHT,
    val background: Int = 0xFF08090A.toInt(),
) {
    fun values(): Map<String, String> = mapOf(
        "font" to font, "size" to "$size", "weight" to "$weight", "spacing" to "$spacing", "gap" to "$gap", "tracking" to "$tracking",
        "align" to align.name, "current" to hex(current), "sung" to hex(sung), "others" to hex(others), "highlight" to highlight.name,
        "motion" to motion.name, "backdrop" to backdrop.name, "background" to hex(background),
    )

    /** This look with [changes] on top. Values that make no sense are ignored. */
    fun with(changes: Map<String, String>): LyricsStyle {
        fun int(key: String, range: IntRange, old: Int) = changes[key]?.toIntOrNull()?.coerceIn(range) ?: old
        fun color(key: String, old: Int) = changes[key]?.toLongOrNull(16)?.toInt()?.let { it or (0xFF shl 24) } ?: old
        return LyricsStyle(
            changes["font"]?.takeIf { it in FONTS || it.startsWith(FILE) } ?: font, int("size", SIZES, size), int("weight", WEIGHTS, weight),
            int("spacing", SPACINGS, spacing), int("gap", GAPS, gap), int("tracking", TRACKINGS, tracking), enum(changes["align"], align),
            color("current", current), color("sung", sung), color("others", others), enum(changes["highlight"], highlight),
            enum(changes["motion"], motion), enum(changes["backdrop"], backdrop), color("background", background),
        )
    }

    /** What has to be put on top of [base] to get this look. */
    fun changesFrom(base: LyricsStyle): Map<String, String> = base.values().let { old -> values().filter { (key, value) -> old[key] != value } }

    companion object {
        val FONTS = listOf("grotesk", "mono", "sans", "serif")
        const val FILE = "file:"
        val SIZES = 16..72
        val WEIGHTS = 100..900
        val SPACINGS = 90..200
        val GAPS = 0..64
        val TRACKINGS = -5..20

        private fun hex(color: Int) = "%08X".format(java.util.Locale.ROOT, color)
        private inline fun <reified T : Enum<T>> enum(name: String?, old: T): T = enumValues<T>().find { it.name == name } ?: old

        fun encode(changes: Map<String, String>) = changes.entries.joinToString("\n") { "${it.key}=${it.value}" }
        fun decode(text: String?): Map<String, String> =
            text.orEmpty().lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
    }
}
