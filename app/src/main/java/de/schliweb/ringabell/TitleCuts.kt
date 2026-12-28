// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.content.Context
import android.util.Log
import de.schliweb.ringabell.core.Language
import de.schliweb.ringabell.core.Reminder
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

    /**
     * For all reminders in [language] that have none yet, the newest first: the one that was just
     * said, and those left over because somebody spoke again or the app ended.
     */
    @Synchronized
    fun find(context: Context, language: Language) {
        val app = context.applicationContext
        if (job?.isActive == true) return
        job = scope.launch {
            val recordings = File(app.filesDir, "recordings")
            val tried = mutableSetOf<Int>()
            while (true) {
                val all = app.store.reminders.value
                val reminder = all.filter { it.wantsCut(language) && it.id !in tried }.maxByOrNull { it.said } ?: return@launch
                tried += reminder.id
                try {
                    val found = find(app, reminder, File(recordings, reminder.recording ?: continue), language, likelyWords(all, language))
                    // Only if the sentence is still the one that was cut.
                    app.store.update(reminder.id) { if (it.heard == reminder.heard && it.sentence == reminder.sentence) it.withCut(found) else it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("RingABell", "no title cut: ${e.javaClass.name}")
                }
            }
        }
    }

    private suspend fun find(
        app: Context, reminder: Reminder, recording: File, language: Language, words: List<String>,
    ): List<ClosedFloatingPointRange<Double>>? {
        for ((number, pieces) in titleCuts(reminder, recording).withIndex()) {
            val (rate, samples) = voice(recording, pieces) ?: continue
            if (rate != Speech.RATE) return null
            val audio = FloatArray(samples.size) { samples[it] / 32768f }.toList().chunked(Speech.RATE / 10).map { it.toFloatArray() }
            val heard = Speech.listen(app.assets, audio.asFlow(), language, words) {}
            val right = reminder.saysTitle(heard.text)
            // Without what was heard: it is a part of a reminder.
            Log.i("RingABell", "title cut ${number + 1} of ${reminder.id}: ${heard.workMillis} ms, ${if (right) "the title" else "not the title"}")
            if (right) return pieces
        }
        return null
    }

    /** Somebody speaks: the recogniser is needed for that now. */
    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
    }
}
