// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** The day or days a reminder is for. */
sealed interface Days {
    fun includes(date: LocalDate): Boolean

    data class Once(val date: LocalDate) : Days {
        override fun includes(date: LocalDate) = date == this.date
    }

    /** Every [every]th day, counted from [from]. */
    data class Daily(val every: Int, val from: LocalDate) : Days {
        override fun includes(date: LocalDate) =
            date >= from && ChronoUnit.DAYS.between(from, date) % every == 0L
    }

    /** On [on] in every [every]th week, counted from the week of [from]. */
    data class Weekly(val on: Set<DayOfWeek>, val every: Int, val from: LocalDate) : Days {
        override fun includes(date: LocalDate): Boolean {
            val weeks = ChronoUnit.WEEKS.between(from.monday(), date.monday())
            return date >= from && date.dayOfWeek in on && weeks % every == 0L
        }
    }

    /** On the [day]th, in shorter months on the last day. */
    data class Monthly(val day: Int) : Days {
        override fun includes(date: LocalDate) = date.dayOfMonth == minOf(day, date.lengthOfMonth())
    }

    /** Every year; 29 February is 28 February in other years. */
    data class Yearly(val month: Int, val day: Int) : Days {
        override fun includes(date: LocalDate) =
            date.monthValue == month && date.dayOfMonth == minOf(day, YearMonth.from(date).lengthOfMonth())
    }
}

internal fun LocalDate.monday(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** When a reminder rings, in the time of the clock on the wall. */
data class Schedule(val days: Days, val times: List<LocalTime>) {
    /** The first ringing after [after], or null if there is none left. */
    fun next(after: LocalDateTime): LocalDateTime? {
        val first = if (days is Days.Once) days.date else after.toLocalDate()
        // Nothing repeats more rarely than every 99 weeks.
        val last = if (days is Days.Once) days.date else first.plusDays(100 * 7)
        return generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }
            .filter(days::includes)
            .flatMap { date -> times.sorted().asSequence().map(date::atTime) }
            .firstOrNull { it > after }
    }
}
