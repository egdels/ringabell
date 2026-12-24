// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.format.DateTimeFormatter
import java.util.Locale

/** What RingABell speaks and understands, one at a time. */
enum class Language(
    /** For tinyasr and in files. */
    val code: String,
    val locale: Locale,
    /** The file with tinyasr's model for it. */
    val model: String,
) {
    GERMAN("de", Locale.GERMAN, "fr-de.tzf"),
    ENGLISH("en", Locale.ENGLISH, "en-es-it-pt.tzf");

    companion object {
        /** English for everybody whose language is missing. */
        fun of(code: String): Language = entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

/** How days and times are written; [twelve]: with am and pm instead of 24 hours, which only English knows. */
class Formats(val language: Language, twelve: Boolean) {
    val twelve = twelve && language == Language.ENGLISH
    private val date = if (language == Language.GERMAN) "d. MMMM" else "d MMMM"
    val timePattern = if (this.twelve) "h:mm a" else "HH:mm"
    /** For fields that somebody types into. */
    val dayFieldPattern = "EEE, $date yyyy"
    val time = of(timePattern)
    val day = of("EEEE, $date yyyy")
    val dayWithoutYear = of("EEEE, $date")
    val shortDay = of("EE $date yyyy")

    private fun of(pattern: String): DateTimeFormatter = DateTimeFormatter.ofPattern(pattern, language.locale)
}
