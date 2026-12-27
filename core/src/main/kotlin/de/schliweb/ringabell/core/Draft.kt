// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Something the app has to ask before it can remind. It never guesses. */
sealed interface Question {
    /** Nothing says what the reminder is for. */
    data object What : Question

    /** No day, or none that makes sense; [options] are the likely ones, maybe none. */
    data class Day(val options: List<LocalDate>) : Question

    /** No time of day; [part] is what was said instead ("abends"). */
    data class Time(val part: Part?) : Question

    /** The time at [index] can be before or after noon. */
    data class Half(val index: Int, val options: List<LocalTime>) : Question
}

/** With this [minute] chosen, the number that was said behind the hour is no longer in the [title]. */
data class Minutes(val minute: Int, val title: String, val words: List<Int>? = null)

enum class Part { MORNING, FORENOON, NOON, AFTERNOON, EVENING, NIGHT }

/**
 * What was understood of a sentence said at [now]. Answers give a new draft;
 * once there are no [questions] left, [schedule] says when it rings.
 */
data class Draft(
    val title: String,
    val now: LocalDateTime,
    /** Null: no day was said, or not one that is clear. */
    val days: Days? = null,
    val dayOptions: List<LocalDate> = emptyList(),
    /** A day was said, but it is not clear which. */
    val dayUnclear: Boolean = false,
    /** For every time that was said what it can mean, one or two times of day. */
    val times: List<List<LocalTime>> = emptyList(),
    val part: Part? = null,
    /** Which words of the sentence, counted from 0 as blanks divide it, the understood [title] is made of; null if not known. */
    val words: List<Int>? = null,
    /** "15 Uhr 20 Liegestütze": twenty past, or twenty of them. The times hold both. */
    val minutes: Minutes? = null,
) {
    private val today: LocalDate = now.toLocalDate()

    /** The times that are still possible: what is over today was not meant. */
    private val possible: List<List<LocalTime>> =
        if (days != Days.Once(today)) times
        else times.map { options -> options.filter { today.atTime(it) > now }.ifEmpty { options } }

    private val clearTimes: List<LocalTime>? =
        if (possible.isNotEmpty() && possible.all { it.size == 1 }) possible.map { it.single() }.distinct().sorted()
        else null

    /** Several times, some of them over today: the rest of today, or all of them tomorrow? */
    private val split: Boolean = days == null && !dayUnclear && clearTimes != null &&
        today.atTime(clearTimes.first()) <= now && today.atTime(clearTimes.last()) > now

    /** Only a time: the next time the clock shows it. */
    private val effectiveDays: Days? = when {
        days != null -> days
        dayUnclear || clearTimes == null || split -> null
        else -> Days.Once(if (today.atTime(clearTimes.first()) > now) today else today.plusDays(1))
    }

    private val over: Boolean =
        days is Days.Once && (days.date < today || clearTimes != null && days.date.atTime(clearTimes.last()) <= now)

    val questions: List<Question> = buildList {
        if (title.isBlank()) add(Question.What)
        when {
            over -> add(Question.Day(emptyList()))
            split -> add(Question.Day(listOf(today, today.plusDays(1))))
            days == null && (dayUnclear || times.isEmpty()) -> add(Question.Day(dayOptions))
        }
        if (times.isEmpty()) add(Question.Time(part))
        possible.forEachIndexed { index, options -> if (options.size > 1) add(Question.Half(index, options)) }
    }

    val schedule: Schedule? =
        if (questions.isEmpty() && effectiveDays != null && clearTimes != null) Schedule(effectiveDays, clearTimes) else null

    fun withTitle(title: String) = copy(title = title.trim(), minutes = null)
    fun withDays(days: Days) = copy(days = days, dayUnclear = false, dayOptions = emptyList())
    fun withTime(time: LocalTime) = copy(times = listOf(listOf(time)), minutes = null)
    fun withHalf(index: Int, time: LocalTime): Draft {
        // Only the time with the number behind it has meanings with and without those minutes.
        val counted = minutes?.takeIf { times[index].map(LocalTime::getMinute).distinct().size > 1 }
        return copy(
            times = times.mapIndexed { i, options -> if (i == index) listOf(time) else options },
            title = counted?.takeIf { time.minute == it.minute }?.title ?: title,
            words = counted?.takeIf { time.minute == it.minute }?.words ?: words,
            minutes = if (counted == null) minutes else null,
        )
    }
}
