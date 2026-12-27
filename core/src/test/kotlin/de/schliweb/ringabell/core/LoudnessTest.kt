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

    private val said = java.time.LocalDateTime.of(2026, 12, 24, 9, 0)

    /** To the hundredth of a second. */
    private fun pieces(reminder: Reminder) =
        reminder.titleSaid()?.map { Math.round(it.start * 100) / 100.0..Math.round(it.endInclusive * 100) / 100.0 }

    private fun heard(sentence: String, times: String?) =
        understand(sentence, said, Language.GERMAN).let { draft ->
            Reminder(1, sentence, said, "1.wav", heard = times).planned(draft.title, draft.schedule!!, java.time.Instant.EPOCH)
        }

    @Test
    fun onlyTheTitleIsSaid() {
        // erinnere mich morgen um 15 uhr an den zahnarzt
        val times = "0.50-0.90 1.00-1.20 1.40-1.80 1.90-2.00 2.10-2.50 2.60-2.80 3.00-3.10 3.20-3.30 3.40-4.00"
        val dentist = heard("Erinnere mich morgen um 15 Uhr an den Zahnarzt", times)
        assertEquals("Zahnarzt", dentist.title)
        assertEquals(listOf(3.34..4.45), pieces(dentist))
        // In two pieces around the time, or one short word: the whole sentence says it better.
        val call = heard("Oma morgen um 15 Uhr anrufen", "0.10-0.40 0.80-1.20 1.30-1.40 1.50-1.90 2.00-2.20 2.60-3.20")
        assertEquals("Oma anrufen", call.title)
        assertNull(call.titleSaid())
        assertNull(heard("Morgen um 15 Uhr Tee", "0.1-0.5 0.6-0.7 0.8-1.2 1.3-1.5 1.6-1.75").titleSaid())
        // Words that follow each other are one piece.
        val bin = heard("Morgen um 15 Uhr den Müll rausbringen", "0.1-0.5 0.6-0.7 0.8-1.2 1.3-1.5 1.6-1.7 1.8-2.1 2.2-2.9")
        assertEquals(listOf(1.74..3.35), pieces(bin))
        // A corrected word is still the same sound; a typed sentence is not in the recording.
        assertEquals(listOf(3.34..4.45), pieces(dentist.copy(title = "Zahnärztin")))
        assertNull(dentist.said("Zahnarzt morgen um 15 Uhr", Language.GERMAN, java.time.Instant.EPOCH).titleSaid())
        // Not known, or not fitting the sentence: the whole recording.
        assertNull(heard("Erinnere mich morgen um 15 Uhr an den Zahnarzt", null).titleSaid())
        assertNull(heard("Erinnere mich morgen um 15 Uhr an den Zahnarzt", "0.5-0.9 1.0-1.2").titleSaid())
        assertNull(heard("Erinnere mich morgen um 15 Uhr an den Zahnarzt", "nonsense").titleSaid())
        // Other devices do not get it.
        assertTrue("heard" !in export(listOf(dentist)))
        assertEquals(times, merged(listOf(dentist), imported(export(listOf(dentist.copy(title = "x", named = java.time.Instant.now())))) ).single().heard)
    }

    @Test
    fun theNumberThatMayBeMinutes() {
        val times = "0.1-0.5 0.6-0.7 0.8-1.2 1.3-1.5 1.6-1.9 2.0-2.9"
        val draft = understand("Morgen um 15 Uhr 20 Liegestütze", said, Language.GERMAN)
        fun reminder(time: String) = draft.withHalf(0, java.time.LocalTime.parse(time)).let {
            Reminder(1, "Morgen um 15 Uhr 20 Liegestütze", said, "1.wav", heard = times).planned(it.title, it.schedule!!, java.time.Instant.EPOCH)
        }
        assertEquals(listOf(1.54..3.35), pieces(reminder("15:00")))
        assertEquals(listOf(1.94..3.35), pieces(reminder("15:20")))
    }

    @Test
    fun keepsTheTimesOfTheWords() {
        val transcript = Transcript(lead = 0.5)
        transcript.add("""[{"type":"commit","words":[{"text":"Zahnarzt","start":0.62,"end":1.1},{"text":"morgen.","start":1.3,"end":1.74}]}]""")
        assertEquals("Zahnarzt morgen.", transcript.text)
        assertEquals("0.12-0.60 0.80-1.24", transcript.times)
        transcript.add("""[{"type":"partial","open":[{"text":"um"}]}]""")
        assertNull(transcript.times)
        assertNull(Transcript().times)
    }

    @Test
    fun theBellSaysOnlyThePieces() {
        val file = File.createTempFile("ringabell", ".wav")
        try {
            val bell = bellStrokes(44_100)
            WavFile(file, rate).use { it.add(tone(0.1f, 6.0)) }
            val rings = ringing(44_100, file, listOf(1.0..2.0, 4.0..4.5))
            assertEquals(1.0 + 0.125 + 0.5 + 0.7, (rings.size - bell.size) / 44_100.0, 0.55)
            // The cut is where it is quiet: a word between two pauses comes whole, though the times are a little off.
            WavFile(file, rate).use { it.add(tone(0.1f, 1.0) + FloatArray(rate / 10) + tone(0.1f, 1.0) + FloatArray(rate / 10) + tone(0.1f, 1.0)) }
            val word = ringing(44_100, file, listOf(1.02..2.2))
            val said = word.copyOfRange(bell.size, word.size - 44_100 * 7 / 10)
            assertEquals(1.1, said.size / 44_100.0, 0.06)
            assertTrue(abs(said[said.size / 2].toInt()) + abs(said[said.size / 2 + 11].toInt()) > 1000)
            // Pieces outside the recording: all of it.
            assertEquals(3.2 + 0.7, (ringing(44_100, file, listOf(9.0..10.0)).size - bell.size) / 44_100.0, 0.25)
        } finally {
            file.delete()
        }
    }
}
