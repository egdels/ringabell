// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    private fun round(pieces: List<ClosedFloatingPointRange<Double>>?) =
        pieces?.map { Math.round(it.start * 100) / 100.0..Math.round(it.endInclusive * 100) / 100.0 }

    private fun cuts(reminder: Reminder) = reminder.titleCuts().map { round(it)!! }

    private fun heard(sentence: String, times: String?) =
        understand(sentence, said, Language.GERMAN).let { draft ->
            Reminder(1, sentence, said, "1.wav", heard = times).planned(draft.title, draft.schedule!!, java.time.Instant.EPOCH)
        }

    @Test
    fun theTitleCanBeCutInSeveralWays() {
        // erinnere mich morgen um 15 uhr an den zahnarzt
        val times = "0.50-0.90 1.00-1.20 1.40-1.80 1.90-2.00 2.10-2.50 2.60-2.80 3.00-3.10 3.20-3.30 3.40-4.00"
        val dentist = heard("Erinnere mich morgen um 15 Uhr an den Zahnarzt", times)
        assertEquals("Zahnarzt", dentist.title)
        assertEquals("Zahnarzt", dentist.titleSpoken())
        // "den" runs into it: a little earlier and a little later; nothing follows, so the end is sure.
        assertEquals(listOf(listOf(3.34..4.45), listOf(3.28..4.45), listOf(3.4..4.45), listOf(3.22..4.45)), cuts(dentist))
        // Until one of them was heard as the title, the whole sentence says it.
        assertNull(dentist.titleSaid())
        assertEquals(listOf(3.28..4.45), round(dentist.withCut(listOf(3.28..4.45)).titleSaid()))
        assertNull(dentist.withCut(listOf(3.28..4.45)).withCut(null).titleSaid())
        // Two pieces around the time, each with a silence beside it: one way.
        val call = heard("Oma morgen um 15 Uhr anrufen", "0.10-0.40 0.80-1.20 1.30-1.40 1.50-1.90 2.00-2.20 2.60-3.20")
        assertEquals("Oma anrufen", call.title)
        assertEquals("Oma anrufen", call.titleSpoken())
        assertEquals(listOf(listOf(0.0..0.85, 2.4..3.65)), cuts(call))
        // Said without a pause: the likeliest first, and not more than the recogniser has time for.
        val fast = heard("Oma in vier Minuten anrufen", "0.90-1.22 1.22-1.38 1.38-1.70 1.70-2.18 2.18-2.54")
        assertEquals(listOf(0.7..1.22, 2.12..2.99), cuts(fast).first())
        assertTrue(listOf(0.7..1.18, 2.06..2.99) in cuts(fast))
        assertEquals(8, cuts(fast).size)
        // What the recogniser hears in a cut is the title or it is not.
        assertTrue(fast.saysTitle("Oma anrufen."))
        assertTrue(fast.saysTitle("oma an rufen"))
        assertFalse(fast.saysTitle("O mal rufen."))
        assertFalse(fast.saysTitle("Oma in anrufen"))
        assertFalse(fast.saysTitle(""))
        // Words that follow each other are one piece, and a short word may be said alone if it is understood.
        val bin = heard("Morgen um 15 Uhr den Müll rausbringen", "0.1-0.5 0.6-0.7 0.8-1.2 1.3-1.5 1.6-1.7 1.8-2.1 2.2-2.9")
        assertEquals(listOf(1.74..3.35), cuts(bin).first())
        assertEquals("Müll rausbringen", bin.titleSpoken())
        assertEquals(listOf(1.54..2.2), cuts(heard("Morgen um 15 Uhr Tee", "0.1-0.5 0.6-0.7 0.8-1.2 1.3-1.5 1.6-1.75")).first())
        // A corrected word is still the same sound; a typed sentence is not in the recording.
        assertEquals(listOf(3.34..4.45), cuts(dentist.copy(title = "Zahnärztin")).first())
        val typed = dentist.withCut(listOf(3.28..4.45)).said("Zahnarzt morgen um 15 Uhr", Language.GERMAN, java.time.Instant.EPOCH)
        assertNull(typed.titleSaid())
        assertTrue(typed.titleCuts().isEmpty())
        // Not known, or not fitting the sentence: no way.
        assertTrue(heard("Erinnere mich morgen um 15 Uhr an den Zahnarzt", null).titleCuts().isEmpty())
        assertTrue(heard("Erinnere mich morgen um 15 Uhr an den Zahnarzt", "0.5-0.9 1.0-1.2").titleCuts().isEmpty())
        assertTrue(heard("Erinnere mich morgen um 15 Uhr an den Zahnarzt", "nonsense").titleCuts().isEmpty())
        assertNull(dentist.copy(cut = "nonsense").titleSaid())
        // Other devices do not get it.
        val cut = dentist.withCut(listOf(3.28..4.45))
        assertTrue("heard" !in export(listOf(cut)) && "cut" !in export(listOf(cut)))
        val back = merged(listOf(cut), imported(export(listOf(cut.copy(title = "x", named = java.time.Instant.now()))))).single()
        assertEquals(times, back.heard)
        assertEquals("3.28-4.45", back.cut)
    }

    @Test
    fun theNumberThatMayBeMinutes() {
        val times = "0.1-0.5 0.6-0.7 0.8-1.2 1.3-1.5 1.6-1.9 2.0-2.9"
        val draft = understand("Morgen um 15 Uhr 20 Liegestütze", said, Language.GERMAN)
        fun reminder(time: String) = draft.withHalf(0, java.time.LocalTime.parse(time)).let {
            Reminder(1, "Morgen um 15 Uhr 20 Liegestütze", said, "1.wav", heard = times).planned(it.title, it.schedule!!, java.time.Instant.EPOCH)
        }
        assertEquals(listOf(1.54..3.35), cuts(reminder("15:00")).first())
        assertEquals("20 Liegestütze", reminder("15:00").titleSpoken())
        assertEquals(listOf(1.94..3.35), cuts(reminder("15:20")).first())
        assertEquals("Liegestütze", reminder("15:20").titleSpoken())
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
            assertEquals(1.0 + 0.125 + 0.5 + 0.7, (rings.size - bell.size) / 44_100.0, 0.15)
            // The recogniser is the judge: the first cut that it hears as the title, in what would be played.
            val fast = heard("Oma in vier Minuten anrufen", "0.90-1.22 1.22-1.38 1.38-1.70 1.70-2.18 2.18-2.54")
            val tried = mutableListOf<Double>()
            fun listen(from: Int, samples: FloatArray): String {
                assertEquals(rate, from)
                tried += samples.size / from.toDouble()
                return if (tried.size == 3) "Oma anrufen." else "O mal rufen."
            }
            assertEquals(fast.titleCuts()[2], titleCut(fast, file, ::listen))
            assertEquals(3, tried.size)
            assertEquals(0.52 + 0.125 + 0.87, tried[0], 0.12)
            tried.clear()
            assertNull(titleCut(fast, file) { _, _ -> "O mal rufen." })
            assertNull(titleCut(fast.copy(heard = null), file) { _, _ -> "Oma anrufen." })
            // Pieces outside the recording: all of it.
            assertEquals(6.0 + 0.7, (ringing(44_100, file, listOf(9.0..10.0)).size - bell.size) / 44_100.0, 0.25)
        } finally {
            file.delete()
        }
    }
}
