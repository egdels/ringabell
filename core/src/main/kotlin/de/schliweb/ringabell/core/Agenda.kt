// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.LocalDateTime
import java.time.ZoneId

/** In the order in which they are shown. */
enum class Section { NOW, ASKS, TODAY, TOMORROW, LATER, DONE }

/**
 * A reminder in a [Section]. [time] is null without a schedule. A repeating one
 * has more entries for the rest of today and for tomorrow; only one is [next].
 */
data class Entry(val reminder: Reminder, val time: LocalDateTime?, val next: Boolean = true)

/** What is open, what is still to come and what is done; every section is there, if only empty. */
fun agenda(reminders: List<Reminder>, now: LocalDateTime, zone: ZoneId): Map<Section, List<Entry>> {
    val sections = Section.entries.associateWith { mutableListOf<Entry>() }
    val tomorrow = now.toLocalDate().plusDays(1)
    fun section(time: LocalDateTime) = when {
        time.toLocalDate() < tomorrow -> Section.TODAY
        time.toLocalDate() == tomorrow -> Section.TOMORROW
        else -> Section.LATER
    }
    for (reminder in reminders) {
        val schedule = reminder.schedule
        val due = reminder.due
        when {
            reminder.removed -> {}
            reminder.done != null -> sections.getValue(Section.DONE) += Entry(reminder, reminder.done)
            schedule == null || due == null -> sections.getValue(Section.ASKS) += Entry(reminder, null)
            else -> {
                val rings = reminder.later?.let { LocalDateTime.ofInstant(it, zone) } ?: due
                val isNow = reminder.waiting || rings <= now
                sections.getValue(if (isNow) Section.NOW else section(rings)) += Entry(reminder, rings)
                // What passes until it is done is done with it, see Reminder.finished.
                generateSequence(schedule.next(maxOf(now, due, rings))) { schedule.next(it) }
                    .takeWhile { it.toLocalDate() <= tomorrow }
                    .forEach { sections.getValue(section(it)) += Entry(reminder, it, next = false) }
            }
        }
    }
    sections.getValue(Section.ASKS).sortByDescending { it.reminder.id }
    for (section in listOf(Section.NOW, Section.TODAY, Section.TOMORROW, Section.LATER)) {
        sections.getValue(section).sortBy { it.time }
    }
    sections.getValue(Section.DONE).sortByDescending { it.time }
    return sections
}
