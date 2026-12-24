// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.DayOfWeek

/** English words for numbers, days and months, in lower case, and the pieces of patterns made of them. */
internal object English {
    private val ONES = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")
    private val TEENS = listOf(
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty")
    private val ORDINAL_ONES = listOf("", "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth")

    private fun word(n: Int, link: String = "-"): String = when {
        n < 10 -> ONES[n]
        n < 20 -> TEENS[n - 10]
        n % 10 == 0 -> TENS[n / 10]
        else -> TENS[n / 10] + link + ONES[n % 10]
    }

    private fun ordinalWord(n: Int, link: String): String = when {
        n < 10 -> ORDINAL_ONES[n]
        n == 12 -> "twelfth"
        n < 20 -> word(n) + "th"
        n % 10 == 0 -> word(n).dropLast(1) + "ieth"
        else -> TENS[n / 10] + link + ORDINAL_ONES[n % 10]
    }

    private val NUMBERS = buildMap { for (n in 0..59) for (link in listOf("-", " ")) put(word(n, link), n) }
    private val ORDINALS = buildMap { for (n in 1..31) for (link in listOf("-", " ")) put(ordinalWord(n, link), n) }

    val NUMBER = "(?:\\d{1,3}|${oneOf(NUMBERS.keys)})"
    val ORDINAL = "(?:\\d{1,2}(?:st|nd|rd|th)|${oneOf(ORDINALS.keys)})"
    val HOUR_WORD = oneOf(NUMBERS.filterValues { it in 1..12 }.keys)
    /** After an hour: "seven fifteen", "seven oh five". */
    val MINUTE_WORD = "(?:${oneOf(NUMBERS.filterValues { it >= 10 }.keys)}|(?:oh|o) ${oneOf(ONES.drop(1))})"

    fun number(text: String): Int = text.toIntOrNull() ?: NUMBERS.getValue(text.removePrefix("oh ").removePrefix("o "))
    fun isNumber(text: String) = text.toIntOrNull() != null || text in NUMBERS
    fun ordinal(text: String): Int = if (text[0].isDigit()) text.dropLast(2).toInt() else ORDINALS.getValue(text)

    private val DAY_NAMES = DayOfWeek.entries.associateBy { it.name.lowercase() } + mapOf(
        "mon" to DayOfWeek.MONDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY,
        "wed" to DayOfWeek.WEDNESDAY, "thu" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY, "fri" to DayOfWeek.FRIDAY,
    )
    val WEEKDAY = oneOf(DAY_NAMES.keys)
    fun weekdays(text: String): List<DayOfWeek> =
        Regex("$START($WEEKDAY)(?=s?$END)").findAll(text).map { DAY_NAMES.getValue(it.groupValues[1]) }.toList()

    private val MONTHS = listOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november",
        "december",
    )
    val MONTH = oneOf(MONTHS + MONTHS.map { it.take(3) } + "sept")
    fun month(text: String): Int = MONTHS.indexOfFirst { it.startsWith(text.take(3)) } + 1

    const val PART = "(?:morning|lunch ?time|afternoon|evening|night)"
    fun part(text: String): Part = when (text) {
        "morning" -> Part.MORNING
        "afternoon" -> Part.AFTERNOON
        "evening" -> Part.EVENING
        "night" -> Part.NIGHT
        else -> Part.NOON
    }
}
