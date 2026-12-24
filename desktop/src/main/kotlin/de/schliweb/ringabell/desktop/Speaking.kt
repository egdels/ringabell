// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Formats
import de.schliweb.ringabell.core.Language
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale
import javax.swing.JComponent

/** What the system speaks, before the program chooses for itself. */
private val SYSTEM: Locale = Locale.getDefault()

/** Whether people there say 3 pm for 15:00. */
private val TWELVE: Boolean =
    'a' in DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, IsoChronology.INSTANCE, SYSTEM)

@Volatile
var formats = Formats(Language.of(SYSTEM.language), TWELVE)
    private set

val language get() = formats.language

/** Null: like the system. Windows that are open keep their language. */
fun speak(chosen: Language?) {
    formats = Formats(chosen ?: Language.of(SYSTEM.language), TWELVE)
    // For Java's own texts, as in the window that chooses a folder.
    val locale = if (language.code == SYSTEM.language) SYSTEM else language.locale
    Locale.setDefault(locale)
    JComponent.setDefaultLocale(locale)
}

/** One text in both languages, side by side, so that none is forgotten. */
fun say(german: String, english: String) = if (language == Language.GERMAN) german else english
