// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.content.res.AssetManager
import de.schliweb.ringabell.core.Transcript
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** What was understood, and how long the work took beside the speaking. */
data class Heard(val text: String, val workMillis: Long)

/** German speech to text on the device. The models are loaded once and stay. */
object Speech {
    const val RATE = 16_000

    // tinyasr's objects are not thread-safe, and the thread is pinned to the fast cores.
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "speech") }.asCoroutineDispatcher()
    private var models = 0L

    init {
        System.loadLibrary("ringabell")
    }

    suspend fun prepare(assets: AssetManager) = withContext(thread) { ensureLoaded(assets) }

    /** Listens until [audio] ends, [words] are likely to occur; [onText] gets the text so far, on the speech thread. */
    suspend fun listen(
        assets: AssetManager,
        audio: Flow<FloatArray>,
        words: List<String> = emptyList(),
        onText: (String) -> Unit,
    ): Heard =
        withContext(thread) {
            ensureLoaded(assets)
            val session = open(models, words.joinToString(" ").toByteArray())
            try {
                val transcript = Transcript()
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
                Heard(transcript.text, work / 1_000_000)
            } finally {
                close(session)
            }
        }

    private fun ensureLoaded(assets: AssetManager) {
        if (models == 0L) models = load(assets, "fr-de.tzf", "silero_vad.onnx")
    }

    private external fun load(assets: AssetManager, asr: String, vad: String): Long
    private external fun open(models: Long, words: ByteArray): Long
    private external fun push(session: Long, pcm: FloatArray): ByteArray?
    private external fun finish(session: Long): ByteArray?
    private external fun close(session: Long)
}
