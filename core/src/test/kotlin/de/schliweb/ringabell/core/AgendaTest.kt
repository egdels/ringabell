// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class AgendaTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 24)
    private val nine = today.atTime(9, 0)
    private fun LocalDateTime.instant() = atZone(zone).toInstant()

    private fun reminder(title: String, days: Days, vararg times: String) =
        Reminder(title.hashCode(), title, nine)
            .planned(title, Schedule(days, times.map(LocalTime::parse)), nine.instant())

    private fun show(now: LocalDateTime, vararg reminders: Reminder) = agenda(reminders.toList(), now, zone)
        .filterValues { it.isNotEmpty() }
        .mapValues { (_, entries) ->
            entries.map { "${it.reminder.title} ${it.time?.toLocalTime()}${if (it.next) "" else " again"}" }
        }

    @Test
    fun sortsByDay() {
        val shown = show(
            nine,
            reminder("Zug", Days.Once(today.plusDays(2)), "07:00"),
            reminder("Arzt", Days.Once(today.plusDays(1)), "15:00"),
            reminder("Tee", Days.Once(today), "23:59"),
            reminder("Oma", Days.Once(today), "10:00"),
            Reminder(5, "Hm", nine),
        )
        assertEquals(
            mapOf(
                Section.ASKS to listOf(" null"),
                Section.TODAY to listOf("Oma 10:00", "Tee 23:59"),
                Section.TOMORROW to listOf("Arzt 15:00"),
                Section.LATER to listOf("Zug 07:00"),
            ),
            shown,
        )
    }

    @Test
    fun repeatingIsThereTomorrowToo() {
        val pills = reminder("Tabletten", Days.Daily(1, today), "08:00", "20:00")
        assertEquals(
            mapOf(
                Section.TODAY to listOf("Tabletten 20:00"),
                Section.TOMORROW to listOf("Tabletten 08:00 again", "Tabletten 20:00 again"),
            ),
            show(nine, pills),
        )
        // Every second day: not tomorrow.
        assertEquals(setOf(Section.TODAY), show(nine, reminder("Gast", Days.Daily(2, today), "20:00")).keys)
    }

    @Test
    fun ringingIsNowUntilAnswered() {
        val now = today.atTime(10, 2)
        val pills = reminder("Tabletten", Days.Daily(1, today), "10:00").rang(today.atTime(10, 0).instant())
        assertEquals(
            mapOf(Section.NOW to listOf("Tabletten 10:00"), Section.TOMORROW to listOf("Tabletten 10:00 again")),
            show(now, pills),
        )
        val later = pills.putOff(now.instant(), Duration.ofHours(1))
        assertEquals(listOf("Tabletten 11:02"), show(now, later)[Section.TODAY])
        val done = reminder("Oma", Days.Once(today), "10:00").finished(now.instant(), zone)
        assertEquals(mapOf(Section.DONE to listOf("Oma 10:02")), show(now, done))
        assertEquals(emptyMap(), show(now, done.removed(now.instant())))
    }

    @Test
    fun missedDaysAreNotListed() {
        val pills = reminder("Tabletten", Days.Daily(1, today), "10:00").rang(today.atTime(10, 0).instant())
        assertEquals(
            mapOf(
                Section.NOW to listOf("Tabletten 10:00"),
                Section.TODAY to listOf("Tabletten 10:00 again"),
                Section.TOMORROW to listOf("Tabletten 10:00 again"),
            ),
            show(today.plusDays(3).atTime(9, 0), pills),
        )
    }
}
