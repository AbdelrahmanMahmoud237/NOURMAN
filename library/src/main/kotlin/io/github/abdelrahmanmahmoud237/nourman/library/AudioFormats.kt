// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import java.util.Locale

object AudioFormats {
    private val EXTENSIONS = setOf(
        "mp3", "mp2", "mp1", "aac", "m4a", "m4b", "m4p", "mp4a", "alac", "caf", "flac", "oga", "ogg", "opus", "spx", "wav", "wave",
        "w64", "aif", "aiff", "aifc", "au", "snd", "wma", "asf", "ape", "wv", "mpc", "mp+", "mpp", "tta", "tak", "shn",
        "ac3", "ec3", "eac3", "dts", "dtshd", "thd", "mlp", "dsf", "dff", "amr", "awb", "3ga", "mka", "mod", "xm", "s3m", "it",
    )
    private val LOSSLESS = setOf("flac", "alac", "ape", "wavpack", "tta", "tak", "shorten", "wmalossless", "truehd", "mlp", "dsd")

    private val MODULES = setOf("mod", "xm", "s3m", "it")

    internal fun extension(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    internal fun isAudio(name: String) = extension(name) in EXTENSIONS
    internal fun isModule(name: String) = extension(name) in MODULES
    private val COVER = Regex("(cover|folder|front|album)\\.(jpe?g|png|webp)")
    private val COVER_ORDER = listOf("cover", "folder", "front", "album")

    /** How well a file name fits a folder's picture. Lower is better, null means not at all. */
    internal fun coverRank(name: String): Int? =
        COVER.matchEntire(name.lowercase(Locale.ROOT))?.let { COVER_ORDER.indexOf(it.groupValues[1]) }

    internal fun isWanted(name: String) = isAudio(name) || isCue(name) || isLyrics(name) || coverRank(name) != null
    internal fun isCue(name: String) = extension(name) == "cue"
    internal fun isLyrics(name: String) = extension(name) == "lrc" || extension(name) == "txt"

    /** Folds the many PCM and DSD variants FFmpeg names into one each. */
    internal fun codec(raw: String): String = when {
        raw == "pcm_float" || raw.startsWith("pcm_f") -> "pcm_float"
        raw.startsWith("pcm") -> "pcm"
        raw.startsWith("dsd") -> "dsd"
        raw == "musepack7" || raw == "musepack8" -> "musepack"
        else -> raw
    }

    internal fun isLossless(codec: String) = codec in LOSSLESS || codec == "pcm" || codec == "pcm_float"

    fun label(codec: String): String = when (codec) {
        "pcm", "pcm_float" -> "PCM"
        "wavpack", "wavpack_lossy" -> "WavPack"
        "musepack" -> "MPC"
        "wmav1", "wmav2" -> "WMA"
        "wmapro" -> "WMA Pro"
        "wmalossless" -> "WMA Lossless"
        "vorbis" -> "Vorbis"
        "opus" -> "Opus"
        "eac3" -> "E-AC3"
        "truehd" -> "TrueHD"
        "amrnb", "amr_nb" -> "AMR"
        "amrwb", "amr_wb" -> "AMR-WB"
        else -> if (codec.startsWith("adpcm")) "ADPCM" else codec.uppercase(Locale.ROOT)
    }
}
