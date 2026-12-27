// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Measures sounds whose tempo, loudness and brightness are known, because the tests make them. */
class SoundAnalysisTest {
    private val context = InstrumentationRegistry.getInstrumentation()
    private val folder = context.targetContext.cacheDir

    /** Writes a 16-bit WAV file from samples between -1 and 1. */
    private fun wav(name: String, seconds: Double, channels: Int = 1, sample: (time: Double) -> Double): File {
        val count = (seconds * RATE).toInt()
        val data = ByteBuffer.allocate(44 + count * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + count * channels * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort())
            .putInt(RATE).putInt(RATE * channels * 2).putShort((channels * 2).toShort()).putShort(16).put("data".toByteArray()).putInt(count * channels * 2)
        for (i in 0 until count) {
            val value = (sample(i.toDouble() / RATE).coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
            repeat(channels) { data.putShort(value) }
        }
        return File(folder, name).apply { writeBytes(data.array()) }
    }

    private fun measure(file: File, startMs: Long = 0, endMs: Long = 0, stop: () -> Boolean = { false }) =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { SoundAnalysis.measure(it.fd, file.name, startMs, endMs, stop) }

    private fun tone(hz: Double, decibels: Double) = { t: Double -> 10.0.pow(decibels / 20) * sin(2 * PI * hz * t) }

    /** A drum kit: bass drum on one and three, snare on two and four, hi-hat on every half beat, over a quiet chord. */
    private fun drums(tempo: Double, swing: Double = 0.0): (Double) -> Double {
        val random = Random(1)
        return { t ->
            val beat = t * tempo / 60
            val inBeat = (beat % 1) * 60 / tempo
            val half = beat % 1 >= 0.5 + swing
            val inHat = if (half) inBeat - (0.5 + swing) * 60 / tempo else inBeat
            val noise = random.nextDouble(-1.0, 1.0)
            val drum = if (beat.toInt() % 2 == 0) 0.6 * exp(-inBeat * 14) * sin(2 * PI * 58 * inBeat) else 0.35 * exp(-inBeat * 22) * noise
            drum + 0.1 * exp(-inHat * 60) * noise + 0.04 * (sin(2 * PI * 220 * t) + sin(2 * PI * 277 * t) + sin(2 * PI * 330 * t))
        }
    }

    @Test
    fun findsTheTempoOfDrums() {
        val found = listOf(66.0, 75.0, 84.0, 93.5, 100.0, 110.0, 120.0, 128.0, 140.0, 150.0, 160.0, 174.0).map { tempo ->
            val m = measure(wav("drums.wav", 40.0, sample = drums(tempo)))!!
            Log.i(TAG, "tempo $tempo $m")
            tempo to m
        }
        for ((tempo, m) in found) {
            // Hearing 87 for 174 is not wrong, since people disagree on that as well.
            val right = listOf(tempo, tempo / 2, tempo * 2).minBy { abs(it - m.tempo) }
            assertEquals("$tempo", right, m.tempo.toDouble(), right * 0.01)
            assertTrue("$tempo has a clear beat: ${m.clarity}", m.clarity > 0.3f)
        }
        val same = found.count { (tempo, m) -> abs(tempo - m.tempo) < tempo * 0.01 }
        assertTrue("$same of ${found.size} at the same speed", same >= 9)
    }

    @Test
    fun hearsNoBeatWhereThereIsNone() {
        val random = Random(2)
        val chord = { t: Double -> // changes every two and a half seconds and swells slowly
            val root = listOf(110.0, 98.0, 130.8, 87.3)[(t / 2.5).toInt() % 4]
            0.1 * (1 + 0.5 * sin(2 * PI * 0.13 * t)) * (sin(2 * PI * root * t) + sin(2 * PI * root * 1.5 * t) + 0.5 * sin(2 * PI * root * 2.52 * t))
        }
        for ((name, sound) in listOf("noise" to { _: Double -> random.nextDouble(-0.3, 0.3) }, "chord" to chord, "tone" to tone(440.0, -20.0))) {
            val m = measure(wav("none.wav", 40.0, sample = sound))!!
            Log.i(TAG, "$name $m")
            assertTrue("$name: $m", m.tempo == 0f || m.clarity < 0.2f)
        }
    }

    /** The reference of BS.1770: a full-scale 997 Hz tone in one channel has -3.01 LUFS. */
    @Test
    fun measuresLoudnessLikeTheStandard() {
        assertEquals(-3.01f, measure(wav("loud.wav", 5.0, sample = tone(997.0, 0.0)))!!.loudness, 0.1f)
        assertEquals(-23.0f, measure(wav("loud.wav", 5.0, channels = 2, sample = tone(997.0, -23.0)))!!.loudness, 0.1f)
        // Deep tones are less loud for the ear.
        assertTrue(measure(wav("loud.wav", 5.0, sample = tone(40.0, 0.0)))!!.loudness < -6)
    }

    @Test
    fun measuresDynamicsAndBrightness() {
        val steady = measure(wav("a.wav", 30.0, sample = tone(400.0, -20.0)))!!
        assertEquals(0f, steady.dynamics, 0.5f)
        assertEquals(400f, steady.centroid, 60f)
        val changing = measure(wav("a.wav", 40.0) { t -> tone(5000.0, if (t % 20 < 10) -14.0 else -26.0)(t) })!!
        assertEquals(12f, changing.dynamics, 1f)
        assertEquals(5000f, changing.centroid, 200f)
        assertTrue("$steady", steady.onsets < 0.2f)
        val drums = measure(wav("a.wav", 30.0, sample = drums(120.0)))!!
        assertEquals("$drums", 4f, drums.onsets, 0.5f)
    }

    /** Long songs are heard in parts, and songs of a CUE sheet are parts of one file. */
    @Test
    fun hearsPartsOfFiles() {
        val slow = drums(90.0)
        val fast = drums(125.0)
        val file = wav("long.wav", 240.0) { t -> if (t < 120) slow(t) else fast(t) }
        assertEquals(90f, measure(file, 0, 120_000)!!.tempo, 1f)
        assertEquals(125f, measure(file, 120_000, 240_000)!!.tempo, 1f)
        assertEquals(125f, measure(file, 200_000, 0)!!.tempo, 1f)
        val start = SystemClock.elapsedRealtime()
        assertNotNull(measure(file))
        Log.i(TAG, "four minutes of WAV: ${SystemClock.elapsedRealtime() - start} ms")
        file.delete()
    }

    @Test
    fun stopsWhenTold() {
        val file = wav("stop.wav", 60.0, sample = tone(440.0, -20.0))
        var asked = 0
        assertNull(measure(file) { ++asked == 3 })
        assertEquals(3, asked)
    }

    @Test
    fun hearsEveryFormat() {
        val assets = context.context.assets
        val list = JSONArray(assets.open("manifest.json").readBytes().decodeToString())
        val wrong = ArrayList<String>()
        for (i in 0 until list.length()) {
            val entry = list.getJSONObject(i)
            val file = File(folder, entry.getString("file"))
            assets.open(file.name).use { from -> file.outputStream().use(from::copyTo) }
            val m = measure(file)
            // The files are three seconds of one tone.
            if (m == null || m.loudness < -40 || !entry.isNull("tone") && abs(m.centroid - entry.getDouble("tone")) > 500) wrong += "${file.name}: $m"
            file.delete()
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
        for (name in listOf("corrupt.mp3", "empty.flac")) {
            val file = File(folder, name)
            assets.open(name).use { from -> file.outputStream().use(from::copyTo) }
            assertNull(name, measure(file))
        }
    }

    private companion object {
        const val RATE = 44100
        const val TAG = "nourman-perf"
    }
}
