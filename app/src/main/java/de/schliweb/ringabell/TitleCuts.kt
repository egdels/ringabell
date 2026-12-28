// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.content.Context
import android.util.Log
import de.schliweb.ringabell.core.Language
import de.schliweb.ringabell.core.likelyWords
import de.schliweb.ringabell.core.titleCuts
import de.schliweb.ringabell.core.voice
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.launch

/**
 * Finds the pieces of a recording that say only what the reminder is about: cuts it in several
 * ways and lets the recogniser listen to each, until it hears the title and nothing else. That is
 * what the bell then says. Without one the whole sentence stays.
 */
object TitleCuts {
    // Not the screen's: the search goes on when the screen is left.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    /** For the reminder [id] that was just said into [recording]. */
    @Synchronized
    fun find(context: Context, id: Int, recording: File, language: Language) {
        val app = context.applicationContext
        job?.cancel()
        job = scope.launch {
            try {
                val all = app.store.reminders.value
                val reminder = all.firstOrNull { it.id == id } ?: return@launch
                val words = likelyWords(all, language)
                for ((number, pieces) in titleCuts(reminder, recording).withIndex()) {
                    val (rate, samples) = voice(recording, pieces) ?: continue
                    if (rate != Speech.RATE) return@launch
                    val audio = FloatArray(samples.size) { samples[it] / 32768f }.toList().chunked(Speech.RATE / 10).map { it.toFloatArray() }
                    val heard = Speech.listen(app.assets, audio.asFlow(), language, words) {}
                    val right = reminder.saysTitle(heard.text)
                    // Without what was heard: it is a part of a reminder.
                    Log.i("RingABell", "title cut ${number + 1}: ${heard.workMillis} ms, ${if (right) "the title" else "not the title"}")
                    if (right) {
                        // Only if the sentence is still the one that was cut.
                        app.store.update(id) { if (it.heard == reminder.heard && it.sentence == reminder.sentence) it.withCut(pieces) else it }
                        return@launch
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("RingABell", "no title cut: ${e.javaClass.name}")
            }
        }
    }

    /** Somebody speaks: the recogniser is needed for that now. */
    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
    }
}
