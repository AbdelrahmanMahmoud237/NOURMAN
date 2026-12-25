// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import java.util.Locale
import kotlin.math.roundToInt

/** What lies behind everything: the grainy surface color, a gradient, or a picture. */
enum class Backdrop { PLAIN, GRADIENT, IMAGE }
/** How much room rows take. */
enum class Density { COMPACT, NORMAL, ROOMY }
enum class IconStyle { SHARP, FINE, BOLD, ROUND }

/** A color at a place between 0 and 100 along a gradient. */
data class Stop(val at: Int, val color: Int)

/** Colors along a line. An [angle] of 0 runs from the bottom to the top, 90 from left to right. The stops are in order. */
data class Gradient(val angle: Int, val stops: List<Stop>) {
    fun colorAt(at: Float): Int {
        val next = stops.indexOfFirst { it.at >= at }
        if (next < 0) return stops.last().color
        if (next == 0) return stops[0].color
        val (from, to) = stops[next - 1] to stops[next]
        return mix(from.color, to.color, (at - from.at) / (to.at - from.at).coerceAtLeast(1))
    }

    internal fun encode() = "$angle " + stops.joinToString(" ") { "${it.at}:${hex(it.color)}" }

    companion object {
        val STOPS = 2..6
        internal fun decode(text: String?): Gradient? {
            val parts = text.orEmpty().split(' ')
            val angle = parts[0].toIntOrNull()?.coerceIn(0, 360) ?: return null
            val stops = parts.drop(1).take(STOPS.last).mapNotNull { stop ->
                val at = stop.substringBefore(':').toIntOrNull() ?: return@mapNotNull null
                color(stop.substringAfter(':', ""))?.let { Stop(at.coerceIn(0, 100), it) }
            }
            return Gradient(angle, stops.sortedBy { it.at }).takeIf { it.stops.size >= STOPS.first }
        }
    }
}

/**
 * How the app looks. Colors are ARGB and opaque. The defaults are the Eclipse design.
 *
 * Like the look of lyrics, it is saved as the values that differ. So a page keeps only what it changes, and follows the
 * general look, the folder or the album in everything else.
 */
data class Look(
    val surface: Int = 0xFF08090A.toInt(),
    val raised: Int = 0xFF0F1113.toInt(),
    val line: Int = 0xFF2A2E33.toInt(),
    val text: Int = 0xFFF2F3F4.toInt(),
    val muted: Int = 0xFFA0A5AC.toInt(),
    val accent: Int = 0xFFFF6B57.toInt(),
    val fogColor: Int = 0xFFCDD4DE.toInt(),
    val backdrop: Backdrop = Backdrop.PLAIN,
    val gradient: Gradient = Gradient(180, listOf(Stop(0, 0xFF1D2A3A.toInt()), Stop(55, 0xFF0C1016.toInt()), Stop(100, 0xFF08090A.toInt()))),
    /** The name of a picture in the app. */
    val image: String? = null,
    /** How much of the surface color covers the picture, in percent. */
    val dim: Int = 70,
    /** Grain and fog, in percent. The design has 50 of each. */
    val noise: Int = 50,
    val fog: Int = 50,
    /** One of [FONTS], or the name of an imported file after `file:`. */
    val font: String = FONTS[0],
    val density: Density = Density.NORMAL,
    /** In dp. */
    val corner: Int = 4,
    val icons: IconStyle = IconStyle.SHARP,
    /** The light takes the color of the cover where there is one, instead of [fogColor]. */
    val lit: Boolean = true,
) {
    fun values(): Map<String, String> = linkedMapOf(
        "surface" to hex(surface), "raised" to hex(raised), "line" to hex(line), "text" to hex(text), "muted" to hex(muted),
        "accent" to hex(accent), "fogColor" to hex(fogColor), "backdrop" to backdrop.name, "gradient" to gradient.encode(),
        "image" to image.orEmpty(), "dim" to "$dim", "noise" to "$noise", "fog" to "$fog", "font" to font, "density" to density.name,
        "corner" to "$corner", "icons" to icons.name, "lit" to "$lit",
    )

    /** This look with [changes] on top. Values that make no sense are ignored, because they may come from a file. */
    fun with(changes: Map<String, String>): Look {
        if (changes.isEmpty()) return this
        fun int(key: String, range: IntRange, old: Int) = changes[key]?.toIntOrNull()?.coerceIn(range) ?: old
        fun color(key: String, old: Int) = color(changes[key]) ?: old
        return Look(
            color("surface", surface), color("raised", raised), color("line", line), color("text", text), color("muted", muted),
            color("accent", accent), color("fogColor", fogColor), enum(changes["backdrop"], backdrop), Gradient.decode(changes["gradient"]) ?: gradient,
            changes["image"]?.let { name -> name.takeIf(PICTURE::matches) } ?: image.takeIf { "image" !in changes },
            int("dim", 0..100, dim), int("noise", 0..100, noise), int("fog", 0..100, fog),
            changes["font"]?.takeIf { it in FONTS || it.startsWith(FILE) } ?: font, enum(changes["density"], density),
            int("corner", CORNERS, corner), enum(changes["icons"], icons), changes["lit"]?.toBooleanStrictOrNull() ?: lit,
        )
    }

    /** This look in the light of a cover with this [tone]. */
    fun under(tone: Int?): Look = if (tone == null || !lit) this else copy(fogColor = tone)

    /** What has to be put on top of [base] to get this look. */
    fun changesFrom(base: Look): Map<String, String> = base.values().let { old -> values().filter { (key, value) -> old[key] != value } }

    companion object {
        /** What a single page can change. Everything else is the same all over the app. */
        val OF_PAGES = setOf("surface", "accent", "fogColor", "backdrop", "gradient", "image", "dim", "noise", "fog", "lit")
        val FONTS = listOf("grotesk", "mono", "sans", "serif")
        const val FILE = "file:"
        /** Corners stay sharp: this is a console, not a candy box. */
        val CORNERS = 0..4
        /** Names of pictures in the app. Nothing else may ever become part of a path. */
        val PICTURE = Regex("[0-9a-f]{8,64}")

        private inline fun <reified T : Enum<T>> enum(name: String?, old: T): T = enumValues<T>().find { it.name == name } ?: old

        fun encode(changes: Map<String, String>) = changes.entries.joinToString("\n") { "${it.key}=${it.value}" }
        fun decode(text: String?): Map<String, String> =
            text.orEmpty().lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
    }
}

/** A look with a name. Built-in ones are named by the app in the user's language, so [name] is null there. */
data class LookPreset(val id: String, val name: String?, val changes: Map<String, String>)

private fun hex(color: Int) = "%06X".format(Locale.ROOT, color and 0xFFFFFF)
private fun color(text: String?): Int? = text?.takeIf { it.length == 6 }?.toIntOrNull(16)?.or(0xFF shl 24)

/** Between [from] and [to]. */
fun mix(from: Int, to: Int, part: Float): Int {
    fun channel(shift: Int): Int {
        val a = from shr shift and 0xFF
        val b = to shr shift and 0xFF
        return (a + (b - a) * part).roundToInt().coerceIn(0, 255) shl shift
    }
    return 0xFF shl 24 or channel(16) or channel(8) or channel(0)
}
