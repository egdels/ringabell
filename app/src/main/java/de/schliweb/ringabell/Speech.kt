// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.content.res.AssetManager
import de.schliweb.ringabell.core.Language
import de.schliweb.ringabell.core.Transcript
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** What was understood, and how long the work took beside the speaking. */
data class Heard(val text: String, val workMillis: Long, /** [de.schliweb.ringabell.core.Transcript.times] */ val times: String? = null)

/** Speech to text on the device. The models of one language are loaded once and stay. */
object Speech {
    const val RATE = 16_000

    // tinyasr's objects are not thread-safe, and the thread is pinned to the fast cores.
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "speech") }.asCoroutineDispatcher()
    private var models = 0L
    private var loaded: Language? = null

    init {
        System.loadLibrary("ringabell")
    }

    suspend fun prepare(assets: AssetManager, language: Language) = withContext(thread) { ensureLoaded(assets, language) }

    /** Listens until [audio] ends, [words] are likely to occur; [onText] gets the text so far, on the speech thread. */
    suspend fun listen(
        assets: AssetManager,
        audio: Flow<FloatArray>,
        language: Language,
        words: List<String> = emptyList(),
        onText: (String) -> Unit,
    ): Heard =
        withContext(thread) {
            ensureLoaded(assets, language)
            val session = open(models, language.code, words.joinToString(" ").toByteArray())
            try {
                val transcript = Transcript(lead = 0.5)
                var work = 0L
                fun step(events: () -> ByteArray?) {
                    val start = System.nanoTime()
                    val json = events()
                    work += System.nanoTime() - start
                    if (json != null && transcript.add(String(json, Charsets.UTF_8))) onText(transcript.text)
                }
                // Without quiet at the edges the voice detection misses short sentences.
                val quiet = FloatArray(RATE / 2)
                step { push(session, quiet) }
                audio.collect { step { push(session, it) } }
                step { push(session, quiet) }
                step { finish(session) }
                Heard(transcript.text, work / 1_000_000, transcript.times)
            } finally {
                close(session)
            }
        }

    private fun ensureLoaded(assets: AssetManager, language: Language) {
        if (language == loaded) return
        if (models != 0L) free(models)
        models = 0L
        loaded = null
        models = load(assets, language.model, "silero_vad.onnx")
        loaded = language
    }

    private external fun load(assets: AssetManager, asr: String, vad: String): Long
    private external fun free(models: Long)
    private external fun open(models: Long, language: String, words: ByteArray): Long
    private external fun push(session: Long, pcm: FloatArray): ByteArray?
    private external fun finish(session: Long): ByteArray?
    private external fun close(session: Long)
}
