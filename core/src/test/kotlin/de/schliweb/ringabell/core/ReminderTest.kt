// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ReminderTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val said = LocalDateTime.of(2026, 12, 24, 9, 0)
    private fun at(text: String) = LocalDateTime.parse(text)
    private fun instant(text: String) = at(text).atZone(berlin).toInstant()

    private fun reminder(days: Days, vararg times: String) =
        Reminder(1, "", said).planned("Tee", Schedule(days, times.map(LocalTime::parse)), instant("2026-12-24T09:00"))

    @Test
    fun ringsAgainUntilAnswered() {
        val start = instant("2026-12-24T15:00")
        var tea = reminder(Days.Once(said.toLocalDate()), "15:00")
        assertEquals(start, tea.wake(instant("2026-12-24T09:00"), berlin))
        repeat(3) {
            val now = tea.wake(start, berlin)!!
            tea = tea.rang(now)
            assertEquals(now + Duration.ofMinutes(5), tea.wake(now, berlin))
        }
        tea = tea.finished(instant("2026-12-24T15:12"), berlin)
        assertNull(tea.wake(start, berlin))
        assertEquals(at("2026-12-24T15:12"), tea.done)
    }

    @Test
    fun laterIsNotDone() {
        val now = instant("2026-12-24T15:00")
        val tea = reminder(Days.Once(said.toLocalDate()), "15:00").rang(now).putOff(now, Duration.ofHours(1))
        assertEquals(instant("2026-12-24T16:00"), tea.wake(now, berlin))
        assertEquals(at("2026-12-24T15:00"), tea.due)
    }

    @Test
    fun repeatingGoesOnWithTheNextTime() {
        val tea = reminder(Days.Daily(1, said.toLocalDate()), "15:00", "17:00")
        assertEquals(at("2026-12-24T17:00"), tea.finished(instant("2026-12-24T15:01"), berlin).due)
        // Answered only in the evening: both are done.
        assertEquals(at("2026-12-25T15:00"), tea.finished(instant("2026-12-24T18:00"), berlin).due)
        // Done before it rang: not again for the same time.
        assertEquals(at("2026-12-24T17:00"), tea.finished(instant("2026-12-24T14:00"), berlin).due)
    }

    @Test
    fun clockChanges() {
        val now = instant("2026-12-24T15:00")
        val rang = reminder(Days.Once(said.toLocalDate()), "15:00").rang(now)
        val back = now - Duration.ofHours(3)
        assertEquals(back + Duration.ofMinutes(5), rang.wake(back, berlin))
        // The same time on the wall in another country.
        val tea = reminder(Days.Once(said.toLocalDate()), "15:00")
        assertEquals(now + Duration.ofHours(1), tea.wake(back, ZoneId.of("Europe/London")))
        // 02:30 does not exist on this day: it rings all the same.
        val skipped = reminder(Days.Once(LocalDate.of(2027, 3, 28)), "02:30")
        assertEquals(instant("2027-03-28T03:30"), skipped.wake(now, berlin))
    }

    @Test
    fun fileKeepsEverything() {
        val date = LocalDate.of(2026, 12, 28)
        val all = listOf(
            Days.Once(date), Days.Daily(2, date), Days.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), 2, date),
            Days.Monthly(31), Days.Yearly(2, 29),
        ).map { reminder(it, "09:00", "15:30:20").rang(instant("2026-12-28T09:00")) } +
            Reminder(2, "Müll „bald“\n", said, "1.wav") + reminder(Days.Once(date), "09:00").finished(instant("2026-12-28T10:00"), berlin)
        assertEquals(all, Notebook.decode(Notebook(reminders = all).encode()).reminders)
    }

    @Test
    fun brokenFileIsNoticed() {
        for (text in listOf("", "{", "[]", """{"reminders":[{"id":1,"sentence":"","said":"gestern"}]}""")) {
            assertFailsWith<IllegalArgumentException>(text) { Notebook.decode(text) }
        }
    }
}
