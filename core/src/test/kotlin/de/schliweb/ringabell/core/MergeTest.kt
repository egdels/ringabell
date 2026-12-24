// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MergeTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val said = LocalDateTime.of(2026, 12, 24, 9, 0)
    private val start: Instant = said.atZone(zone).toInstant()
    private fun minute(n: Int) = start + Duration.ofMinutes(n.toLong())
    private val today = LocalDate.of(2026, 12, 24)
    private val once = Schedule(Days.Once(today), listOf(LocalTime.of(15, 0)))
    private val daily = Schedule(Days.Daily(1, today), listOf(LocalTime.of(15, 0)))
    private fun tea(schedule: Schedule = once) =
        Reminder(1, "Tee", said, "1.wav", uid = "tea", edited = start).planned("Tee", schedule, start)

    /** What the other device makes of [theirs]. */
    private fun Reminder.with(theirs: Reminder) = merged(listOf(this), listOf(theirs)).single()

    @Test
    fun newOnesGetTheirOwnId() {
        val all = merged(listOf(tea().copy(id = 7)), listOf(tea().copy(id = 7, uid = "other")))
        assertEquals(listOf(7, 8), all.map { it.id })
        assertNull(all[1].recording)
    }

    @Test
    fun doneSilencesTheOtherDevice() {
        val ringing = tea().rang(minute(360))
        val done = tea().rang(minute(360)).finished(minute(361), zone)
        val merged = ringing.with(done)
        assertFalse(merged.waiting)
        assertNotNull(merged.done)
        assertNull(merged.wake(minute(362), zone))
        assertEquals("1.wav", merged.recording)
    }

    @Test
    fun ringingIsNoAnswer() {
        val done = tea().finished(minute(361), zone)
        assertEquals(done, done.with(tea().rang(minute(500))))
        // And what the other device does not know yet does not stop the ringing here.
        val ringing = tea().rang(minute(360))
        assertEquals(ringing, ringing.with(tea()))
    }

    @Test
    fun doneBeatsLaterWhateverCameFirst() {
        val done = tea(daily).finished(minute(361), zone)
        val later = tea(daily).putOff(minute(370), Duration.ofHours(1))
        assertEquals(LocalDateTime.of(2026, 12, 25, 15, 0), later.with(done).due)
        assertNull(later.with(done).later)
        assertEquals(done, done.with(later))
    }

    @Test
    fun laterSilencesAndRingsOnBoth() {
        val later = tea().rang(minute(360)).putOff(minute(361), Duration.ofMinutes(10))
        val merged = tea().rang(minute(360)).with(later)
        assertFalse(merged.waiting)
        assertEquals(minute(371), merged.wake(minute(362), zone))
        // It rings here again: the other device's old state does not start it anew.
        val ringing = merged.rang(minute(371))
        assertEquals(ringing, ringing.with(later))
    }

    @Test
    fun removedStaysRemoved() {
        val removed = tea().removed(minute(5))
        val planned = tea().planned("Kaffee", daily, minute(10))
        assertTrue(planned.with(removed).removed)
        assertEquals(removed, removed.with(planned))
        assertEquals("", planned.with(removed).title)
        assertNull(removed.wake(start, zone))
    }

    @Test
    fun laterEditWinsAlsoWithAWrongClock() {
        val here = tea().planned("Kaffee", daily, minute(10))
        assertEquals("Kaffee", tea().with(here).title)
        // This device's clock is an hour slow, but its change came after it knew the other one.
        val corrected = tea().with(here).planned("Kakao", daily, minute(-60))
        assertEquals("Kakao", here.with(corrected).title)
    }

    @Test
    fun correctedTitleDoesNotUndoDone() {
        val done = tea().finished(minute(361), zone)
        val renamed = tea().corrected("Kräutertee", once, minute(400), zone)
        for (merged in listOf(done.with(renamed), renamed.with(done))) {
            assertEquals("Kräutertee", merged.title)
            assertNotNull(merged.done)
        }
    }

    @Test
    fun anotherTimeStartsAnew() {
        val moved = tea().rang(minute(360)).corrected("Tee", daily, minute(361), zone)
        assertEquals(LocalDateTime.of(2026, 12, 25, 15, 0), moved.due)
        assertFalse(moved.waiting)
        // Only the title: it goes on ringing.
        assertTrue(tea().rang(minute(360)).corrected("Kakao", once, minute(361), zone).waiting)
    }

    @Test
    fun correctedWordsAreLearned() {
        val heard = Reminder(1, "Holler Bach am 27. Januar um 15 Uhr.", said, uid = "a")
        assertEquals(emptyList(), correctedWords(listOf(heard.planned("Holler Bach", once, start))))
        val corrected = heard.planned("Holler Bach", once, start).corrected("Hollerbach", once, minute(1), zone)
        assertEquals(listOf("Hollerbach"), correctedWords(listOf(corrected, corrected.copy(id = 2, uid = "b"))))
        assertEquals(emptyList(), correctedWords(listOf(corrected.removed(minute(2)))))
        // Typed because nothing was understood: nothing to compare with.
        assertEquals(emptyList(), correctedWords(listOf(corrected.copy(sentence = ""))))
    }

    @Test
    fun shortNounsAreLearnedToo() {
        val heard = Reminder(1, "O in einer Stunde.", said, uid = "a").planned("O", once, start)
        assertEquals(listOf("Tee"), likelyWords(listOf(heard), Language.GERMAN))
        assertEquals(listOf("tea"), likelyWords(listOf(heard), Language.ENGLISH))
        assertEquals(listOf("Oma", "Tee"), likelyWords(listOf(heard.corrected("Oma auf dem Hof", once, minute(1), zone)), Language.GERMAN).minus("Hof"))
        assertEquals(listOf("Tee"), likelyWords(listOf(heard.corrected("Tee", once, minute(1), zone)), Language.GERMAN))
        assertEquals(emptyList(), correctedWords(listOf(heard.corrected("mit den an", once, minute(1), zone))))
    }

    @Test
    fun exportHasNothingOfOneDevice() {
        val text = export(listOf(tea().rang(minute(360)), tea().copy(id = 2, uid = "a")))
        assertFalse("wav" in text || "waiting" in text || "again" in text, text)
        assertEquals(text, export(listOf(tea().copy(id = 9, uid = "a"), tea())))
    }

    @Test
    fun damagedFilesAreNoticed() {
        assertEquals(emptyList(), imported(export(emptyList())))
        val text = export(listOf(tea().copy(title = "Müll")))
        assertEquals("Müll", imported(text).single().title)
        // From before there was a check, and from a newer version that adds something.
        assertEquals("Müll", imported(Notebook(reminders = listOf(tea().copy(title = "Müll"))).encode()).single().title)
        for (i in text.indices step 7) for (damaged in listOf(text.take(i), text.replaceRange(i, i + 1, "\uFFFD"))) {
            // Only where the check itself was, nothing may be noticed; but then all else is right.
            val read = try { imported(damaged) } catch (_: IllegalArgumentException) { continue }
            assertEquals(imported(text), read, "at $i")
        }
        assertEquals(null, runCatching { imported(text.replace("15:00", "16:00")) }.getOrNull())
    }

    /** Devices that act at random, and a folder that delivers late, twice or old files again. */
    @Test
    fun allDevicesEndUpEqual() {
        repeat(300) { seed ->
            val random = Random(seed)
            val devices = MutableList(3) { emptyList<Reminder>() }
            val files = MutableList(3) { mutableListOf(export(emptyList())) }
            var now = start
            repeat(60) { step ->
                now += Duration.ofMinutes(random.nextLong(60))
                val i = random.nextInt(3)
                val mine = devices[i]
                val some = mine.filter { !it.removed }.randomOrNull(random)
                devices[i] = when (random.nextInt(8)) {
                    0 -> mine + tea(if (random.nextBoolean()) once else daily)
                        .copy(id = (mine.maxOfOrNull { it.id } ?: 0) + 1, uid = "$step", edited = now)
                    1 -> merged(mine, imported(files.random(random).random(random)))
                    2 -> merged(mine, imported(files.random(random).last()))
                    3 -> mine.also { files[i] += export(it) }
                    else -> mine.map {
                        if (it != some) it else when (random.nextInt(7)) {
                            5 -> it.corrected("anders $step", it.schedule ?: daily, now, zone)
                            6 -> it.corrected(it.title, listOf(once, daily).random(random), now, zone)
                            0 -> it.rang(now)
                            1 -> it.finished(now, zone)
                            2 -> it.putOff(now, Duration.ofMinutes(10))
                            3 -> it.planned("neu $step", daily, now)
                            else -> it.removed(now)
                        }
                    }
                }
                assertEquals(devices[i].size, devices[i].map { it.id }.toSet().size)
            }
            // In the end every device reads every file, in any order.
            val last = devices.map { imported(export(it)) }
            val end = devices.map { mine -> last.shuffled(random).fold(mine, ::merged) }
            assertEquals(1, end.map(::export).toSet().size, "seed $seed")
        }
    }

    /** A sentence stays what it was said in, also past a device whose RingABell does not know languages yet. */
    @Test
    fun remindersKeepTheirLanguage() {
        val english = Reminder(1, "Dentist tomorrow at 3 pm", said, uid = "a", language = "en")
        assertEquals("Dentist", imported(export(listOf(english))).single().understood().title)
        val old = english.copy(language = Reminder(sentence = "", said = said).language)
        assertEquals("en", merged(listOf(old), listOf(english)).single().language)
        assertEquals("en", merged(listOf(english), listOf(old)).single().language)
        // And nothing changes for files written before there were any.
        assertEquals(false, "language" in export(listOf(old)))
    }
}
