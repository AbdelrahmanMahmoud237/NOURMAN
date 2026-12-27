// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

/** Which loudness written into the files counts: that of each song, or of its whole album. */
enum class Leveling { OFF, SONG, ALBUM }

enum class ShuffleStyle {
    /** Every order is equally likely. */
    EVEN,
    /** Favorites and songs that are played a lot tend to come early. */
    FAVORITES,
    /** Songs that were not heard for long tend to come early. */
    FORGOTTEN,
    /** Smart mix: tempo and energy change little from one song to the next. */
    SMOOTH,
}

/** Everything the user can change about how music sounds and follows on. */
data class Sound(
    val equalizer: Equalizer = Equalizer(),
    /** Whole seconds. 0 plays songs without a gap instead. */
    val crossfade: Int = 0,
    /** Songs of one album that follow each other are never mixed. */
    val keepAlbums: Boolean = true,
    val leveling: Leveling = Leveling.OFF,
    /** dB on top of the loudness in the files. */
    val levelingGain: Int = 0,
    /** dB for files that do not say how loud they are. */
    val untaggedGain: Int = -6,
    /** Percent. */
    val speed: Int = 100,
    /** Half tones. */
    val pitch: Int = 0,
    val shuffle: ShuffleStyle = ShuffleStyle.EVEN,
    /** Long recordings go on where they were left. */
    val continueLong: Boolean = true,
    /** When the queue comes to its end, songs like the last one are added. */
    val keepGoing: Boolean = false,
) {
    internal fun encode(): Map<String, String> = mapOf(
        "eq" to "${equalizer.on}", "eq.gains" to gains(equalizer.gains), "eq.bands" to bands(equalizer.bands),
        "eq.preamp" to "${equalizer.preamp}", "eq.headroom" to "${equalizer.headroom}", "crossfade" to "$crossfade",
        "keep_albums" to "$keepAlbums", "leveling" to leveling.name, "leveling.gain" to "$levelingGain", "leveling.untagged" to "$untaggedGain",
        "speed" to "$speed", "pitch" to "$pitch", "shuffle" to shuffle.name, "continue_long" to "$continueLong",
        "keep_going" to "$keepGoing",
    )

    companion object {
        val CROSSFADES = 0..12
        val LEVELS = -12..12
        val SPEEDS = 50..200
        val PITCHES = -12..12

        private fun gains(gains: List<Float>) = gains.joinToString(",")
        private fun bands(bands: List<Band>) = bands.joinToString(";") { "${it.shape}:${it.frequency}:${it.gain}:${it.q}" }

        private fun gains(text: String?): List<Float>? =
            text?.split(',')?.mapNotNull { number(it, Band.GAINS) }?.takeIf { it.size == Equalizer.CENTERS.size }

        private fun number(text: String?, range: ClosedFloatingPointRange<Float>) = text?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(range)

        private fun bands(text: String?): List<Band> = text.orEmpty().split(';').mapNotNull { part ->
            val (shape, frequency, gain, q) = part.split(':').takeIf { it.size == 4 } ?: return@mapNotNull null
            Band(
                one<Shape>(shape) ?: return@mapNotNull null, number(frequency, Band.FREQUENCIES) ?: return@mapNotNull null,
                number(gain, Band.GAINS) ?: return@mapNotNull null, number(q, Band.WIDTHS) ?: return@mapNotNull null,
            )
        }.take(Equalizer.MAX_BANDS)

        private inline fun <reified T : Enum<T>> one(name: String?): T? = enumValues<T>().find { it.name == name }

        /** Anything missing or damaged falls back to its default. */
        internal fun decode(saved: Map<String, String>): Sound {
            val d = Sound()
            fun flag(name: String, default: Boolean) = saved[name]?.toBooleanStrictOrNull() ?: default
            fun whole(name: String, range: IntRange, default: Int) = saved[name]?.toIntOrNull()?.coerceIn(range) ?: default
            return Sound(
                Equalizer(
                    flag("eq", false), gains(saved["eq.gains"]) ?: Equalizer.FLAT, bands(saved["eq.bands"]),
                    number(saved["eq.preamp"], Band.GAINS) ?: 0f, flag("eq.headroom", true),
                ),
                whole("crossfade", CROSSFADES, d.crossfade), flag("keep_albums", d.keepAlbums), one<Leveling>(saved["leveling"]) ?: d.leveling,
                whole("leveling.gain", LEVELS, d.levelingGain), whole("leveling.untagged", LEVELS, d.untaggedGain), whole("speed", SPEEDS, d.speed),
                whole("pitch", PITCHES, d.pitch), one<ShuffleStyle>(saved["shuffle"]) ?: d.shuffle, flag("continue_long", d.continueLong),
                flag("keep_going", d.keepGoing),
            )
        }

        /** One preset per line: name, gains and bands with tabs between them. */
        internal fun encode(presets: List<Preset>) = presets.joinToString("\n") { "${it.name}\t${gains(it.gains)}\t${bands(it.bands)}" }

        internal fun decodePresets(text: String?): List<Preset> = text.orEmpty().lines().mapNotNull { line ->
            val parts = line.split('\t')
            Preset(OWN + parts[0], parts[0], gains(parts.getOrNull(1)) ?: return@mapNotNull null, bands(parts.getOrNull(2)))
        }

        internal const val OWN = "own:"
        fun cleanName(name: String) = name.replace(Regex("\\s+"), " ").trim().take(40)
    }
}

/** What the player knows about a song to shuffle it by. Packed into one number, because a queue can hold thousands of songs. */
data class ShuffleFacts(val favorite: Boolean, val plays: Int, val lastPlayedMs: Long?, val feel: Feel = Feel(0, null)) {
    /** From the lowest bit: 1 for the favorite, 16 for the plays, 20 for the day, 9 for the tempo, 7 for the energy and one more than it. */
    fun pack(): Long = (if (favorite) 1L else 0L) or (plays.coerceIn(0, 0xFFFF).toLong() shl 1) or (((lastPlayedMs ?: 0) / DAY and 0xFFFFF) shl 17) or
        (feel.tempo.coerceIn(0, 0x1FF).toLong() shl 37) or ((feel.energy?.coerceIn(0, 100)?.plus(1) ?: 0).toLong() shl 46)

    /** How much sooner than others this song tends to come. */
    fun weight(style: ShuffleStyle, nowMs: Long): Double = when (style) {
        ShuffleStyle.EVEN, ShuffleStyle.SMOOTH -> 1.0
        ShuffleStyle.FAVORITES -> (if (favorite) 4.0 else 1.0) * (1 + kotlin.math.ln(1.0 + plays))
        ShuffleStyle.FORGOTTEN -> 0.25 + (if (lastPlayedMs == null) 90 else (nowMs - lastPlayedMs) / DAY).coerceIn(0, 90) / 30.0
    }

    companion object {
        private const val DAY = 86_400_000L
        fun unpack(packed: Long) = ShuffleFacts(
            packed and 1 == 1L, (packed shr 1 and 0xFFFF).toInt(), (packed shr 17 and 0xFFFFF).takeIf { it > 0 }?.times(DAY),
            Feel((packed shr 37 and 0x1FF).toInt(), (packed shr 46 and 0x7F).toInt().minus(1).takeIf { it >= 0 }),
        )
    }
}
