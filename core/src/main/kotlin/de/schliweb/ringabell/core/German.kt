// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.DayOfWeek

// German words for numbers, days and months, in lower case, and the pieces of
// patterns made of them. No inline flags such as (?u): Android does not know them.

/** Not inside a word; \b is ASCII only on some Java versions. */
internal const val START = "(?<![\\p{L}\\d])"
internal const val END = "(?![\\p{L}\\d])"

private val ONES = listOf("null", "ein", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun")
private val TEENS = listOf(
    "zehn", "elf", "zwölf", "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn", "neunzehn",
)
private val TENS = listOf("", "", "zwanzig", "dreißig", "vierzig", "fünfzig")

private fun word(n: Int): String = when {
    n < 10 -> ONES[n]
    n < 20 -> TEENS[n - 10]
    n % 10 == 0 -> TENS[n / 10]
    else -> ONES[n % 10] + "und" + TENS[n / 10]
}

private val NUMBERS: Map<String, Int> = buildMap {
    for (n in 0..59) put(word(n), n)
    for (one in listOf("eins", "eine", "einer", "einem", "einen")) put(one, 1)
    put("zwo", 2)
}

private val ORDINALS: Map<String, Int> = buildMap {
    for (n in 1..31) {
        val stem = when (n) {
            1 -> "erst"
            3 -> "dritt"
            7 -> "siebt"
            8 -> "acht"
            in 1..19 -> word(n) + "t"
            else -> word(n) + "st"
        }
        for (ending in listOf("e", "en", "er")) put(stem + ending, n)
    }
}

private fun oneOf(words: Collection<String>) = words.sortedByDescending { it.length }.joinToString("|", "(?:", ")")

internal val NUMBER = "(?:\\d{1,3}|${oneOf(NUMBERS.keys)})"
internal val NUMBER_WORD = oneOf(NUMBERS.keys - "ein")
internal val ORDINAL = "(?:\\d{1,2}\\.|${oneOf(ORDINALS.keys)})"

internal fun number(text: String): Int = text.toIntOrNull() ?: NUMBERS.getValue(text)
internal fun isNumber(word: String) = word in NUMBERS
internal fun ordinal(text: String): Int = text.removeSuffix(".").toIntOrNull() ?: ORDINALS.getValue(text)

private val WEEKDAYS = mapOf(
    "montag" to DayOfWeek.MONDAY, "dienstag" to DayOfWeek.TUESDAY, "mittwoch" to DayOfWeek.WEDNESDAY,
    "donnerstag" to DayOfWeek.THURSDAY, "freitag" to DayOfWeek.FRIDAY, "samstag" to DayOfWeek.SATURDAY,
    "sonnabend" to DayOfWeek.SATURDAY, "sonntag" to DayOfWeek.SUNDAY,
)
internal val WEEKDAY = oneOf(WEEKDAYS.keys)
internal fun weekdays(text: String): List<DayOfWeek> =
    Regex(WEEKDAY).findAll(text).map { WEEKDAYS.getValue(it.value) }.toList()

private val MONTHS = listOf(
    "januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november",
    "dezember",
)
internal val MONTH = oneOf(MONTHS + listOf("jänner", "juno", "julei"))
internal fun month(text: String): Int = when (text) {
    "jänner" -> 1
    "juno" -> 6
    "julei" -> 7
    else -> MONTHS.indexOf(text) + 1
}

internal const val PART = "(?:morgen|vormittag|mittag|nachmittag|abend|nacht)"
internal fun part(text: String): Part = when (text.removeSuffix("s")) {
    "früh", "morgen" -> Part.MORNING
    "vormittag" -> Part.FORENOON
    "mittag" -> Part.NOON
    "nachmittag" -> Part.AFTERNOON
    "abend" -> Part.EVENING
    else -> Part.NIGHT
}
