// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Library, bridge and model on a device, with recordings from the test's assets (raw 16 kHz float). */
@RunWith(AndroidJUnit4::class)
class SpeechTest {
    @Test
    fun understandsRecordedSentences() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val expected = mapOf(
            "01_Anna.f32" to "Morgen um halb acht Müll rausbringen.",
            "05_Anna.f32" to "Am Freitag um 14:30 Uhr Paket abholen.",
            "12_Anna.f32" to "Morgen früh um 6:15 Uhr Koffer packen.",
            "14_Anna.f32" to "Jeden Tag um 20 Uhr Medikamente nehmen.",
        )
        val present = instrumentation.context.assets.list("").orEmpty().toSet()
        assumeTrue("no recordings in the assets", present.containsAll(expected.keys))
        val start = System.nanoTime()
        Speech.prepare(instrumentation.targetContext.assets)
        Log.i("SpeechTest", "models loaded in ${(System.nanoTime() - start) / 1_000_000} ms")
        for ((name, sentence) in expected) {
            val data = instrumentation.context.assets.open(name).use { it.readBytes() }
            val pcm = FloatArray(data.size / 4)
            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(pcm)
            val pieces = pcm.toList().chunked(Speech.RATE / 10) { it.toFloatArray() }
            val heard = Speech.listen(instrumentation.targetContext.assets, pieces.asFlow(), listOf("Hollerbach")) {}
            Log.i("SpeechTest", "$name ${pcm.size * 1000L / Speech.RATE} ms audio, ${heard.workMillis} ms work: ${heard.text}")
            assertEquals(sentence, heard.text)
        }
    }
}
