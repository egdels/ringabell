// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Puts tinyasr's events together: final words are added, open ones replaced. */
class Transcript {
    private var final = listOf<String>()
    private var open = listOf<String>()
    val text get() = (final + open).joinToString(" ")

    /** Returns whether the text may have changed. */
    fun add(json: String): Boolean {
        val events = JSON.decodeFromString<List<Event>>(json)
        for (event in events) {
            when (event.type) {
                "commit" -> {
                    final = final + event.words.map { it.text }
                    open = emptyList()
                }
                "replace" -> {
                    final = event.words.map { it.text }
                    open = emptyList()
                }
                "partial" -> open = (event.open + event.tail).map { it.text }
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
    private class Word(val text: String)

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
