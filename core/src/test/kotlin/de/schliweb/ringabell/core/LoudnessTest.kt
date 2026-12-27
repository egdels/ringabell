// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoudnessTest {
    private val rate = 16_000

    private fun tone(amplitude: Float, seconds: Double, hertz: Double = 997.0) =
        FloatArray((rate * seconds).toInt()) { (amplitude * sin(2 * PI * hertz * it / rate)).toFloat() }

    private fun level(samples: ShortArray) = loudness(FloatArray(samples.size) { samples[it] / 32768f }, rate)

    @Test
    fun measuresAsTheStandardSays() {
        // A sine of 997 Hz at full scale in one channel is -3.01 LUFS; a tenth of it 20 LU less.
        assertEquals(-3.01, loudness(tone(1f, 3.0), rate)!!, 0.1)
        assertEquals(-23.01, loudness(tone(0.1f, 3.0), rate)!!, 0.1)
        assertNull(loudness(FloatArray(rate * 3), rate))
        assertNull(loudness(tone(0.5f, 0.3), rate))
        assertEquals(loudness(tone(0.1f, 3.0), rate)!!, voiceLoudness(tone(0.1f, 3.0), rate)!!, 0.01)
        // Words with silence between them count as the words.
        val words = tone(0.1f, 1.0) + FloatArray(rate) + tone(0.1f, 1.0) + FloatArray(rate / 2)
        assertEquals(-23.0, voiceLoudness(words, rate)!!, 1.0)
    }

    @Test
    fun aQuietRecordingIsHeard() {
        val quiet = tone(0.01f, 3.0)
        assertEquals(-43.0, loudness(quiet, rate)!!, 0.2)
        assertEquals(SPOKEN, level(spoken(quiet, rate))!!, 0.3)
        // A cough does not keep the rest quiet, and nothing goes over full scale.
        val cough = quiet.copyOf().also { for (i in 8000 until 8160) it[i] = 0.9f }
        assertTrue(loudness(cough, rate)!! > -25)
        assertEquals(-43.0, voiceLoudness(cough, rate)!!, 0.5)
        val played = spoken(cough, rate)
        assertEquals(SPOKEN, level(played.copyOfRange(rate, 3 * rate))!!, 0.5)
        assertTrue(played.all { abs(it.toInt()) <= 29_300 }, "${played.maxOf { abs(it.toInt()) }}")
        // The words are where they were.
        assertEquals(cough.size, played.size)
        assertTrue(abs(played[100].toInt()) > 100)
    }

    @Test
    fun whatIsLoudStaysAsItIs() {
        val loud = tone(0.5f, 3.0)
        assertEquals(1f, spokenGain(loud, rate))
        val played = spoken(loud, rate)
        for (i in loud.indices step 97) assertEquals((loud[i] * Short.MAX_VALUE).toInt().toDouble(), played[i].toDouble(), 1.0)
    }

    @Test
    fun silenceStaysSilent() {
        assertEquals(1f, spokenGain(FloatArray(rate * 3), rate))
        assertEquals(1f, spokenGain(FloatArray(rate * 3) { if (it % 2 == 0) 0.0003f else -0.0003f }, rate))
        // Far away, but somebody speaks: not more than the most.
        val far = tone(0.0015f, 3.0)
        assertEquals(MOST_GAIN, 20 * kotlin.math.log10(spokenGain(far, rate).toDouble()), 0.01)
        // Too short to measure: by its loudest sample.
        assertTrue(spoken(tone(0.05f, 0.2), rate).maxOf { abs(it.toInt()) } in 28_000..29_300)
    }

    @Test
    fun readsWhatItWrote() {
        val file = File.createTempFile("ringabell", ".wav")
        try {
            val samples = tone(0.25f, 0.5)
            WavFile(file, rate).use { it.add(samples.copyOfRange(0, 3000)); it.add(samples.copyOfRange(3000, samples.size)) }
            val (read, back) = assertNotNull(WavFile.read(file))
            assertEquals(rate, read)
            assertEquals(samples.size, back.size)
            for (i in samples.indices step 53) assertEquals(samples[i], back[i], 0.0001f)
            file.writeText("not a recording, but long enough to be taken for one by its length alone")
            assertNull(WavFile.read(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun theBellSaysWhatWasSaid() {
        val file = File.createTempFile("ringabell", ".wav")
        try {
            val bell = bellStrokes(44_100)
            // One second of quiet words between two seconds of nothing and five.
            WavFile(file, rate).use { it.add(FloatArray(2 * rate) + tone(0.01f, 1.0) + FloatArray(5 * rate)) }
            val rings = ringing(44_100, file)
            assertTrue(rings.copyOf(bell.size).contentEquals(bell))
            val seconds = (rings.size - bell.size) / 44_100.0
            assertEquals(1.0 + 0.35 + 0.7, seconds, 0.15)
            // Loud enough beside the bell.
            assertTrue(rings.drop(bell.size).maxOf { abs(it.toInt()) } > 5000)
            // Nothing said, no recording, or not one of ours: the bell alone.
            WavFile(file, rate).use { it.add(FloatArray(3 * rate)) }
            assertTrue(ringing(44_100, file).contentEquals(bell))
            assertTrue(ringing(44_100, null).contentEquals(bell))
            assertTrue(ringing(44_100, File(file.path + ".gone")).contentEquals(bell))
            // A long story is cut.
            WavFile(file, rate).use { it.add(tone(0.1f, 40.0)) }
            assertEquals(20.7, (ringing(44_100, file).size - bell.size) / 44_100.0, 0.1)
        } finally {
            file.delete()
        }
    }
}
