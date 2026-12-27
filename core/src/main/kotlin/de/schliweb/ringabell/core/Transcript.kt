// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Puts tinyasr's events together: final words are added, open ones replaced. */
class Transcript(
    /** Seconds of quiet that the recogniser got before the recording began. */
    private val lead: Double = 0.0,
) {
    private var final = listOf<Word>()
    private var open = listOf<Word>()
    val text get() = (final + open).joinToString(" ") { it.text }

    /**
     * When each word of [text] was said, in seconds into what was heard, as "0.52-0.90 1.04-1.30". Null if
     * that is not known for every word, or the words are not the ones a blank divides [text] into.
     */
    val times: String?
        get() {
            val words = final + open
            if (words.isEmpty() || words.any { it.start == null || it.end == null || it.text.isEmpty() || it.text.any(Char::isWhitespace) }) return null
            return words.joinToString(" ") { "%.2f-%.2f".format(java.util.Locale.ROOT, maxOf(it.start!! - lead, 0.0), maxOf(it.end!! - lead, 0.0)) }
        }

    /** Returns whether the text may have changed. */
    fun add(json: String): Boolean {
        val events = JSON.decodeFromString<List<Event>>(json)
        for (event in events) {
            when (event.type) {
                "commit" -> {
                    final = final + event.words
                    open = emptyList()
                }
                "replace" -> {
                    final = event.words
                    open = emptyList()
                }
                "partial" -> open = event.open + event.tail
            }
        }
        return events.isNotEmpty()
    }

    @Serializable
    private class Event(
        val type: String,
        val words: List<Word> = emptyList(),
        val open: List<Word> = emptyList(),
        val tail: List<Word> = emptyList(),
    )

    @Serializable
    private class Word(val text: String, val start: Double? = null, val end: Double? = null)

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
