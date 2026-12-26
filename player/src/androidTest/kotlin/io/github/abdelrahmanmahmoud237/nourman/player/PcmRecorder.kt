// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal object Fixtures {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    val cache: File get() = instrumentation.targetContext.cacheDir

    fun text(name: String) = instrumentation.context.assets.open(name).use { it.readBytes().decodeToString() }

    fun file(name: String) = File(cache, name).also { target ->
        instrumentation.context.assets.open(name).use { input -> target.outputStream().use(input::copyTo) }
    }

    /** A song that is long enough for things that take a while: a tone of its own for each [name]. */
    fun tone(name: String, seconds: Int, rate: Int = 16_000) = File(cache, "$name.wav").also { file ->
        val samples = rate * seconds
        if (file.length() == 44L + samples * 2) return@also
        val bytes = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(samples * 2)
        val pitch = 200 + name.hashCode().mod(400)
        for (i in 0 until samples) bytes.putShort((sin(2 * PI * pitch * i / rate) * 3000).toInt().toShort())
        file.writeBytes(bytes.array())
    }
}

/** Left channel of what mpv produced, at 48 kHz. */
internal class Recording(val samples: ShortArray, val error: String?) {
    val seconds get() = samples.size / 48000.0

    /** Share of the energy in the middle of the recording that lies within 3% of [tone]. */
    fun toneShare(tone: Double, from: Int = samples.size / 2 - WINDOW / 2): Double {
        val x = DoubleArray(WINDOW) { samples[from + it] * (0.5 - 0.5 * cos(2 * PI * it / WINDOW)) }
        val total = x.sumOf { it * it }
        if (total == 0.0) return 0.0
        var best = 0.0
        var f = tone * 0.97
        while (f <= tone * 1.03) {
            val c = 2 * cos(2 * PI * f / 48000)
            var s1 = 0.0
            var s2 = 0.0
            for (v in x) { val s = v + c * s1 - s2; s2 = s1; s1 = s }
            // A Hann-windowed pure sine gives exactly 1 with this scale.
            best = maxOf(best, (s1 * s1 + s2 * s2 - c * s1 * s2) * 3 / (WINDOW * total))
            f += 1.0
        }
        return best
    }

    /** Loudness of the last [seconds], in dB. */
    fun level(seconds: Double = 0.5): Double =
        10 * kotlin.math.log10(samples.takeLast((seconds * 48000).toInt()).sumOf { it.toDouble() * it } / (seconds * 48000))

    fun longestSilence(): Int {
        var longest = 0
        var run = 0
        for (s in samples) { run = if (abs(s.toInt()) < 200) run + 1 else 0; longest = maxOf(longest, run) }
        return longest
    }

    private companion object { const val WINDOW = 9600 }
}

/** Decodes files through the real bridge into memory, as fast as the CPU allows. */
internal fun record(vararg files: File): Recording = record(files.toList())

/** [whilePlaying] runs once, after the first sound was made and before the rest is. */
internal fun record(files: List<File>, extra: Map<String, String> = emptyMap(), whilePlaying: ((handle: Long) -> Unit)? = null): Recording {
    val output = File.createTempFile("pcm", ".wav", Fixtures.cache)
    val handle = Mpv.create { id ->
        ParcelFileDescriptor.open(files[id.toInt()], ParcelFileDescriptor.MODE_READ_ONLY).detachFd()
    }
    check(handle != 0L)
    val options = PlaybackEngine.DEFAULT_OPTIONS + mapOf(
        "ao" to "pcm", "ao-pcm-file" to output.path, "audio-format" to "s16", "audio-samplerate" to "48000",
        "pause" to if (whilePlaying == null) "no" else "yes",
    ) + extra
    options.forEach { (name, value) ->
        val result = Mpv.setOption(handle, name, value)
        check(result >= 0) { "$name=$value: ${Mpv.errorString(result)}" }
    }
    check(Mpv.initialize(handle) >= 0)
    files.forEachIndexed { i, file ->
        Mpv.command(handle, arrayOf("loadfile", "nourman://$i/${file.name}", if (i == 0) "replace" else "append"))
    }
    var ended = 0
    var changed = false
    var error: String? = null
    val sink = object : Mpv.Sink {
        override fun onEvent(event: Int, entryId: Long, reason: Int, error: Int) {
            if (event == Mpv.EVENT_PLAYBACK_RESTART && !changed && whilePlaying != null) {
                changed = true
                whilePlaying(handle)
                Mpv.setProperty(handle, "pause", "no")
            }
            if (event != Mpv.EVENT_END_FILE) return
            ended++
            if (reason == Mpv.END_ERROR) errorText(Mpv.errorString(error))
        }
        private fun errorText(text: String) { error = text }
        override fun onProperty(name: String, value: String?) = Unit
    }
    val deadline = System.nanoTime() + 60_000_000_000
    while (ended < files.size) {
        check(System.nanoTime() < deadline) { "Decoding ${files.map { it.name }} did not finish" }
        Mpv.poll(handle, 1.0, sink)
    }
    Mpv.destroy(handle) // also flushes the output file
    val bytes = output.readBytes()
    output.delete()
    return Recording(leftChannel(bytes), error)
}

private fun leftChannel(wav: ByteArray): ShortArray {
    if (wav.size < 44) return ShortArray(0)
    val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    val channels = b.getShort(22).toInt()
    var at = 12
    while (b.getInt(at) != 0x61746164) at += 8 + b.getInt(at + 4) // "data"
    at += 8
    return ShortArray((wav.size - at) / (2 * channels)) { b.getShort(at + it * 2 * channels) }
}
