// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

/** Short ones only as nouns or names: "den" or "auf" would be heard everywhere. */
private val WORD = Regex("(?<![\\p{L}'-])(?:\\p{L}[\\p{L}'-]{3,}|\\p{Lu}\\p{L}{2}(?![\\p{L}'-]))")

/** Heard as a letter otherwise: "T in einer Stunde". */
private val TEA = mapOf(Language.GERMAN to "Tee", Language.ENGLISH to "tea")

/** What the recogniser is told to expect. */
fun likelyWords(reminders: List<Reminder>, language: Language): List<String> =
    (correctedWords(reminders) + TEA.getValue(language)).distinct()

/**
 * Words that were corrected by hand, so that they are recognised next time: they
 * are in the title, but were not heard. The latest first and only a few, as
 * the recogniser prefers them to others.
 */
fun correctedWords(reminders: List<Reminder>): List<String> =
    reminders.filter { !it.removed && it.sentence.isNotBlank() }
        .sortedByDescending { it.named }
        .flatMap { reminder ->
            val heard = WORD.findAll(reminder.sentence).map { it.value.lowercase() }.toSet()
            WORD.findAll(reminder.title).map { it.value }.filter { it.lowercase() !in heard }
        }
        .distinctBy { it.lowercase() }
        .take(20)
