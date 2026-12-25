// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class Shape { PEAK, LOW_SHELF, HIGH_SHELF }

/** One filter: [gain] in dB around, below or above [frequency] in Hz. A higher [q] makes it narrower. */
data class Band(val shape: Shape, val frequency: Float, val gain: Float, val q: Float) {
    /** What this filter does to a tone, in dB. The same calculation as FFmpeg's, so the curve on screen is the truth. */
    fun response(tone: Float, rate: Float = 48000f): Double {
        if (gain == 0f) return 0.0
        val a = 10.0.pow(gain / 40.0)
        val w0 = 2 * PI * frequency / rate
        val alpha = sin(w0) / (2 * q)
        val c = cos(w0)
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        if (shape == Shape.PEAK) {
            b0 = 1 + alpha * a; b1 = -2 * c; b2 = 1 - alpha * a
            a0 = 1 + alpha / a; a1 = -2 * c; a2 = 1 - alpha / a
        } else {
            val s = if (shape == Shape.LOW_SHELF) 1 else -1
            val beta = 2 * sqrt(a) * alpha
            b0 = a * ((a + 1) - s * (a - 1) * c + beta); b1 = s * 2 * a * ((a - 1) - s * (a + 1) * c); b2 = a * ((a + 1) - s * (a - 1) * c - beta)
            a0 = (a + 1) + s * (a - 1) * c + beta; a1 = s * -2 * ((a - 1) + s * (a + 1) * c); a2 = (a + 1) + s * (a - 1) * c - beta
        }
        val w = 2 * PI * tone / rate
        fun power(x0: Double, x1: Double, x2: Double): Double {
            val re = x0 + x1 * cos(w) + x2 * cos(2 * w)
            val im = x1 * sin(w) + x2 * sin(2 * w)
            return re * re + im * im
        }
        return 10 * log10(power(b0, b1, b2) / power(a0, a1, a2))
    }

    companion object {
        val FREQUENCIES = 20f..20000f
        val GAINS = -12f..12f
        val WIDTHS = 0.2f..10f
    }
}

/** Ten fixed bands an octave apart, and as many free ones as the user adds. */
data class Equalizer(
    val on: Boolean = false,
    val gains: List<Float> = FLAT,
    val bands: List<Band> = emptyList(),
    /** Louder or quieter as a whole, in dB. */
    val preamp: Float = 0f,
    /** Lowers everything by as much as the loudest frequency was raised, so that nothing distorts. */
    val headroom: Boolean = true,
) {
    val all: List<Band> get() = gains.mapIndexed { i, gain -> Band(Shape.PEAK, CENTERS[i], gain, OCTAVE) } + bands

    /** What the bands do to a tone, in dB, without the preamp. */
    fun response(tone: Float): Double = all.sumOf { it.response(tone) }

    /** The change in level that comes before the bands, in dB. */
    val level: Double get() = preamp - if (headroom) (0..STEPS).maxOf { response(tone(it / STEPS.toFloat())) }.coerceAtLeast(0.0) else 0.0

    fun sameSound(other: Equalizer) = gains == other.gains && bands == other.bands

    companion object {
        val CENTERS = listOf(31.25f, 62.5f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
        val FLAT = List(10) { 0f }
        const val MAX_BANDS = 10
        /** A quality of 1.41 makes a filter one octave wide. */
        const val OCTAVE = 1.41f
        private const val STEPS = 120

        /** The frequency at [place], 0 to 1, on a scale where every octave is equally wide. */
        fun tone(place: Float): Float = 20f * 1000f.pow(place)
        fun place(tone: Float): Float = log10(tone / 20f) / 3f
    }
}

/** An equalizer setting with a name. Built-in ones have an [id] the screens translate. */
data class Preset(val id: String, val name: String?, val gains: List<Float>, val bands: List<Band> = emptyList()) {
    companion object {
        private fun of(id: String, vararg gains: Int) = Preset(id, null, gains.map { it.toFloat() })
        val BUILT_IN = listOf(
            Preset("flat", null, Equalizer.FLAT),
            of("bass", 6, 5, 4, 2, 0, 0, 0, 0, 0, 0),
            of("less_bass", -6, -5, -4, -2, 0, 0, 0, 0, 0, 0),
            of("treble", 0, 0, 0, 0, 0, 0, 2, 4, 5, 6),
            of("voice", -6, -4, -2, 0, 2, 4, 4, 2, 0, -2),
            of("quiet", 6, 5, 2, 0, -1, 0, 0, 2, 4, 5),
            of("small_speaker", -12, -8, 2, 4, 2, 0, 0, 1, 2, 0),
            of("warm", 2, 3, 3, 2, 1, 0, -1, -2, -3, -4),
            of("clear", -1, -1, -2, -2, 0, 1, 3, 3, 2, 2),
        )
    }
}

/** One FFmpeg filter. [name] stays the same while its [values] change, so a running filter can be adjusted. */
internal data class SoundFilter(val name: String, val values: Map<String, String>, val fixed: String = "") {
    override fun toString() = "$name=" + (values.map { (key, value) -> "$key=$value" } + listOf(fixed).filter(String::isNotEmpty)).joinToString(":")
}

internal fun Equalizer.filters(): List<SoundFilter> {
    if (!on) return emptyList()
    fun number(value: Number) = String.format(Locale.ROOT, "%.4f", value.toDouble())
    val level = SoundFilter("volume@level", mapOf("volume" to number(10.0.pow(level / 20))), "precision=double")
    return listOf(level) + all.mapIndexed { i, band ->
        val kind = when (band.shape) { Shape.PEAK -> "equalizer"; Shape.LOW_SHELF -> "lowshelf"; Shape.HIGH_SHELF -> "highshelf" }
        SoundFilter("$kind@band$i", mapOf("f" to number(band.frequency), "w" to number(band.q), "g" to number(band.gain)), "t=q")
    }
}

/**
 * The value of mpv's `af`. FFmpeg refuses bands above half the sample rate, so slow formats such as AMR are converted
 * to 44.1 kHz. All others keep their rate.
 */
internal fun List<SoundFilter>.graph(): String = if (isEmpty()) "" else
    "@$EQUALIZER:lavfi=[aformat=sample_fmts=dblp:sample_rates=44100|48000|88200|96000|176400|192000|352800|384000|705600|1411200," +
        "${joinToString(",")}]"

internal const val EQUALIZER = "equalizer"
