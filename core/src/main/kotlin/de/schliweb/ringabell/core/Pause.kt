// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.LocalDateTime

/**
 * Tells when somebody has finished speaking: the text stands still. While
 * something is missing they may be thinking, and that takes much longer than
 * the pauses within a sentence.
 */
class Pause(private val said: LocalDateTime, private val language: Language) {
    private var text = ""
    private var changed = 0L
    private var patience = NOTHING_HEARD

    /** The text so far; [millis] is the time in the recording, not on the clock: understanding may lag behind. */
    fun heard(text: String, millis: Long) {
        if (text == this.text) return
        this.text = text
        changed = millis
        patience = when {
            text.isBlank() -> NOTHING_HEARD
            understand(text, said, language).schedule == null -> SOMETHING_MISSING
            else -> ALL_SAID
        }
    }

    /** Also if the text never stands still, as with a radio in the room. */
    fun over(millis: Long): Boolean = millis - changed >= patience || millis >= LONGEST

    private companion object {
        const val ALL_SAID = 4_000L
        const val SOMETHING_MISSING = 10_000L
        const val NOTHING_HEARD = 30_000L
        const val LONGEST = 120_000L
    }
}
