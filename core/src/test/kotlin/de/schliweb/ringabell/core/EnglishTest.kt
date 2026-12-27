// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EnglishTest {
    /** A Thursday. */
    private val now = LocalDateTime.of(2026, 12, 24, 9, 0)
    private val wrong = mutableListOf<String>()

    /** All that is wrong at once, not only the first. */
    private fun check(expected: Any?, actual: Any?, sentence: String) {
        if (expected != actual) wrong += "$sentence\n    expected $expected\n    was      $actual"
    }

    private fun clear(sentence: String, title: String, next: String, at: LocalDateTime = now): Schedule? {
        val draft = understand(sentence, at, Language.ENGLISH)
        check("$title $next []", "${draft.title} ${draft.schedule?.next(at)} ${draft.questions}", sentence)
        return draft.schedule
    }

    private fun asks(sentence: String, title: String, vararg questions: Question): Draft {
        val draft = understand(sentence, now, Language.ENGLISH)
        check("$title ${questions.toList()}", "${draft.title} ${draft.questions}", sentence)
        assertNull(draft.schedule, sentence)
        return draft
    }

    private fun times(vararg times: String) = Question.Half(0, times.map(LocalTime::parse))
    private fun days(vararg days: String) = Question.Day(days.map(LocalDate::parse))
    private val noDay = Question.Day(emptyList())
    private val noTime = Question.Time(null)

    @kotlin.test.AfterTest
    fun nothingWrong() = assertEquals("", wrong.joinToString("\n"))

    @Test
    fun clearSentences() {
        clear("Remind me to call mum tomorrow at 3 p.m.", "Call mum", "2026-12-25T15:00")
        clear("Remind me tomorrow at 3 PM to take out the trash.", "Take out the trash", "2026-12-25T15:00")
        clear("Dentist tomorrow at 3pm", "Dentist", "2026-12-25T15:00")
        clear("Set a reminder for the dentist on January 27th at 3 p.m.", "Dentist", "2027-01-27T15:00")
        clear("Dentist on the 27th of January at quarter past nine in the morning.", "Dentist", "2027-01-27T09:15")
        clear("Dentist on January twenty-seventh, 2027 at 10 a.m.", "Dentist", "2027-01-27T10:00")
        clear("Dentist 27 Jan 15:00", "Dentist", "2027-01-27T15:00")
        clear("On Friday at 2:30 p.m. pick up the parcel.", "Pick up the parcel", "2026-12-25T14:30")
        clear("Pack my suitcase tomorrow morning at 6:15.", "Pack my suitcase", "2026-12-25T06:15")
        clear("Call grandma tonight at nine.", "Call grandma", "2026-12-24T21:00")
        clear("This afternoon at three return the keys", "Return the keys", "2026-12-24T15:00")
        clear("Cinema on Friday evening at eight o'clock", "Cinema", "2026-12-25T20:00")
        clear("Lunch with Tom tomorrow at noon", "Lunch with Tom", "2026-12-25T12:00")
        clear("Turn the heating on at seven thirty p.m.", "Turn the heating on", "2026-12-24T19:30")
        clear("Tomorrow at ten to eight in the evening leave", "Leave", "2026-12-25T19:50")
        clear("Bake bread the day after tomorrow at 5 in the afternoon", "Bake bread", "2026-12-26T17:00")
        clear("Handyman tomorrow from 2 to 4 p.m.", "Handyman", "2026-12-25T14:00")
        clear("Don't let me forget to water the plants at 18:00", "Water the plants", "2026-12-24T18:00")
        clear("Please remind me about the meeting today at 4 pm", "Meeting", "2026-12-24T16:00")
        clear("Prepare tomorrow's meeting at 4 pm", "Prepare tomorrow's meeting", "2026-12-24T16:00")
        clear("Meet Anna at 1530 hours", "Meet Anna", "2026-12-24T15:30")
    }

    @Test
    fun durations() {
        clear("In 20 minutes take the pizza out of the oven.", "Take the pizza out of the oven", "2026-12-24T09:20")
        clear("Tea in an hour", "Tea", "2026-12-24T10:00")
        clear("Tea in half an hour", "Tea", "2026-12-24T09:30")
        clear("Tea in an hour and a half", "Tea", "2026-12-24T10:30")
        clear("Tea in one and a half hours", "Tea", "2026-12-24T10:30")
        clear("Tea in 1.5 hours", "Tea", "2026-12-24T10:30")
        clear("Tea in three quarters of an hour", "Tea", "2026-12-24T09:45")
        clear("Tea in a quarter of an hour", "Tea", "2026-12-24T09:15")
        clear("Tea in two hours and 15 minutes", "Tea", "2026-12-24T11:15")
        clear("Tea 25 minutes from now", "Tea", "2026-12-24T09:25")
        clear("Tea in twenty-five minutes", "Tea", "2026-12-24T09:25")
        clear("Tea in three days at 3 pm", "Tea", "2026-12-27T15:00")
        clear("Tea in two weeks' time at 3 pm", "Tea", "2027-01-07T15:00")
        asks("Take the car to the garage in a week.", "Take the car to the garage", noTime)
    }

    @Test
    fun repeats() {
        fun then(schedule: Schedule?, after: String, next: String) =
            check(LocalDateTime.parse(next), schedule?.next(LocalDateTime.parse(after)), "after $after")
        clear("Take my pills every day at 8 pm.", "Take my pills", "2026-12-24T20:00")
        clear("Every morning at 7 pills", "Pills", "2026-12-25T07:00")
        clear("Lock the door every night at ten o'clock", "Lock the door", "2026-12-24T22:00")
        then(clear("Every other Friday at 8 a.m. clean up", "Clean up", "2026-12-25T08:00"), "2026-12-25T08:00", "2027-01-08T08:00")
        then(clear("Tuesdays and Thursdays at 9:30 a.m. stand-up", "Stand-up", "2026-12-24T09:30"), "2026-12-24T09:30", "2026-12-29T09:30")
        then(clear("Walk Monday to Friday at 1 pm", "Walk", "2026-12-24T13:00"), "2026-12-25T13:00", "2026-12-28T13:00")
        clear("Weekdays at 5 pm go home", "Go home", "2026-12-24T17:00")
        then(clear("Recycling every two weeks on Wednesday at 6 pm", "Recycling", "2026-12-30T18:00"), "2026-12-30T18:00", "2027-01-13T18:00")
        then(clear("Pay rent on the 31st of every month at 6 pm", "Pay rent", "2026-12-31T18:00"), "2027-01-31T18:00", "2027-02-28T18:00")
        clear("Pay rent every month on the 3rd at 6 pm", "Pay rent", "2027-01-03T18:00")
        clear("Every year on March 3rd at 6 pm wedding day", "Wedding day", "2027-03-03T18:00")
        clear("Every Monday morning at 7 bins", "Bins", "2026-12-28T07:00")
        clear("Vitamins every other day at 7 pm", "Vitamins", "2026-12-24T19:00")
    }

    @Test
    fun severalTimes() {
        val schedule = clear("Eye drops tomorrow at 1 p.m., 5 p.m. and 9 p.m.", "Eye drops", "2026-12-25T13:00")
        check(listOf(13, 17, 21).map { LocalTime.of(it, 0) }, schedule?.times, "several")
        asks("Air the room at 9 and 15:30", "Air the room", Question.Day(emptyList()).let { times("09:00", "21:00") })
        val two = understand("Pills at 8 and 9 pm", now, Language.ENGLISH)
        check(listOf(times("08:00", "20:00")), two.questions, "only the second says pm")
    }

    @Test
    fun asksForTheTime() {
        asks("Flowers this coming Friday.", "Flowers", noTime)
        asks("Water the flowers tonight.", "Water the flowers", Question.Time(Part.NIGHT))
        asks("Call Tom tomorrow morning", "Call Tom", Question.Time(Part.MORNING))
        asks("Buy milk.", "Buy milk", noDay, noTime)
        asks("Tea tomorrow at 25:00", "Tea", noTime)
        asks("Drink something every two hours", "Drink something every two hours", noDay, noTime)
        // From ten to eight, or at 19:50?
        asks("Tomorrow ten to eight pm tea", "Tea", noTime)
        // Contradictions
        asks("Tea tomorrow evening at 8 am", "Tea", Question.Time(Part.EVENING))
        asks("Tea tomorrow at five, half past two", "Tea", noTime)
    }

    @Test
    fun asksForTheHalfOfTheDay() {
        asks("Take out the trash tomorrow at half past seven.", "Take out the trash", times("07:30", "19:30"))
        asks("Every Friday at 10 take out the trash", "Take out the trash", times("10:00", "22:00"))
        asks("Call the dentist tomorrow at quarter past nine", "Call the dentist", times("09:15", "21:15"))
        asks("Tea tomorrow at twenty-five past two", "Tea", times("02:25", "14:25"))
        asks("Tea tomorrow at seven fifteen", "Tea", times("07:15", "19:15"))
        asks("Tea tomorrow at quarter to one", "Tea", times("00:45", "12:45"))
        asks("Handyman tomorrow from 9 to 5", "Handyman", times("09:00", "21:00"))
        asks("Handyman tomorrow from 9 to 5 pm", "Handyman", times("09:00", "21:00"))
        // Half past seven in Britain, half past six to a German ear.
        asks("Tea tomorrow at half seven", "Tea", times("06:30", "07:30", "18:30", "19:30"))
        asks("Tea tomorrow at half seven in the evening", "Tea", times("18:30", "19:30"))
        // Seven in the morning is over today.
        clear("Bins today at seven", "Bins", "2026-12-24T19:00")
    }

    @Test
    fun asksForTheDay() {
        // The 4th of March or the 3rd of April
        asks("Tea on 3/4 at 3 pm", "Tea", days("2027-03-04", "2027-04-03"))
        clear("Tea on 1/27 at 3 pm", "Tea", "2027-01-27T15:00")
        clear("Tea on 27/1/2027 at 3 pm", "Tea", "2027-01-27T15:00")
        asks("Tea on February 31st at 3 pm", "Tea", noDay)
        asks("Tea today at 8 am", "Tea", noDay)
        asks("Tea next week at 3 pm", "Tea", noDay)
        asks("Tea on Friday, January 27th at 3 pm", "Tea", noDay)
        clear("Tea on Wednesday, December 30th at 3 pm", "Tea", "2026-12-30T15:00")
        asks("Tea on Thursday at 3 pm", "Tea", days("2026-12-24", "2026-12-31"))
        asks("Tea next Friday at 3 pm", "Tea", days("2026-12-25", "2027-01-01"))
        clear("Tea next Tuesday at 3 pm", "Tea", "2026-12-29T15:00")
        clear("Tea on Friday next week at 3 pm", "Tea", "2027-01-01T15:00")
        clear("Tea a week from Friday at 3 pm", "Tea", "2027-01-01T15:00")
        asks("Tea on the first Monday of the month at 3 pm", "Tea", noDay)
        asks("Pills twice a day at 8 pm", "Pills twice a day", noDay)
        asks("Tea this weekend at 3 pm", "Tea", days("2026-12-26", "2026-12-27"))
        clear("Pay taxes on the 3rd at 5 pm", "Pay taxes", "2027-01-03T17:00")
        asks("On the 3rd pay taxes at 5 pm", "3rd pay taxes", days("2027-01-03"))
    }

    @Test
    fun midnight() {
        clear("Say cheers tonight at midnight", "Say cheers", "2026-12-25T00:00")
        clear("Say cheers at 12 a.m.", "Say cheers", "2026-12-25T00:00")
        // At the beginning of Friday or at its end?
        asks("Say cheers on Friday at midnight", "Say cheers", days("2026-12-25", "2026-12-26"))
        asks("Say cheers tomorrow at 12 a.m.", "Say cheers", days("2026-12-25", "2026-12-26"))
        clear("Tea tomorrow at 12 p.m.", "Tea", "2026-12-25T12:00")
        clear("Tea tomorrow at 12:30 am", "Tea", "2026-12-25T00:30")
        clear("Check the alarm tonight at two", "Check the alarm", "2026-12-25T02:00")
        clear("Backup every day at midnight", "Backup", "2026-12-25T00:00")
    }

    @Test
    fun asksWhatFor() {
        asks("Tomorrow at 3 pm", "", Question.What)
        asks("", "", Question.What, noDay, noTime)
    }

    @Test
    fun wordsOfTheTitleStay() {
        clear("Pick up 3 parcels at 4 pm", "Pick up 3 parcels", "2026-12-24T16:00")
        clear("Night cream at 9 pm", "Night cream", "2026-12-24T21:00")
        clear("Buy half a pound of butter at 4 pm", "Buy half a pound of butter", "2026-12-24T16:00")
        clear("Cook for 3 people at 6 pm", "Cook for 3 people", "2026-12-24T18:00")
        clear("Mayor's march at 4 pm", "Mayor's march", "2026-12-24T16:00")
        clear("Clean Monday's dishes at 4 pm", "Clean Monday's dishes", "2026-12-24T16:00")
    }

    /** What tinyasr made of voices in tests. */
    @Test
    fun misheard() {
        clear("Dentist on January twenty-seventh the quarter passed nine in the morning.", "Dentist", "2027-01-27T09:15")
        clear("Dentist on January twenty-seven the quarter past nine in the morning.", "Dentist", "2027-01-27T09:15")
        asks("Dentists on the twenty-sventh of January at quarter past nine in the morning.", "Dentists on the twenty-sventh of January", noDay)
        clear("Lunch with Tom the day after to tomorrow at noon.", "Lunch with Tom", "2026-12-26T12:00")
        clear("Pick up the parcel on Friday at 2.30pm.", "Pick up the parcel", "2026-12-25T14:30")
        clear("Every other Friday at 8 a.m. Cleanup.", "Cleanup", "2026-12-25T08:00")
    }

    @Test
    fun aNumberAloneIsNotATime() {
        asks("take 2 tomorrow morning", "Take 2", Question.Time(Part.MORNING))
        asks("feed the two tonight", "Feed the two", Question.Time(Part.NIGHT))
        clear("take 2 tomorrow at 9 in the morning", "Take 2", "2026-12-25T09:00")
        clear("dentist tomorrow at 3 in the afternoon", "Dentist", "2026-12-25T15:00")
    }

    @Test
    fun rangesWithADash() {
        clear("meeting 2-4 pm tomorrow", "Meeting", "2026-12-25T14:00")
        clear("meeting 10-11 am tomorrow", "Meeting", "2026-12-25T10:00")
    }

    @Test
    fun daysThatAreNotClearAreAsked() {
        asks("tea next year at 3 pm", "Tea", noDay)
        asks("tea at the end of the month at 3 pm", "Tea", noDay)
        asks("tea yesterday at 3 pm", "Tea", noDay)
        asks("tea last monday at 3 pm", "Tea", noDay)
        asks("tea two weeks from monday at 3 pm", "Tea", noDay)
    }

    @Test
    fun afterMidnight() {
        clear("tea tonight at 12:30", "Tea", "2026-12-25T00:30")
        asks("tea tomorrow at 12:30 at night", "Tea", days("2026-12-25", "2026-12-26"))
        asks("tea tomorrow evening at 12", "Tea", Question.Time(Part.EVENING))
        asks("tea tomorrow at 3 pm in the morning", "Tea", Question.Time(Part.MORNING))
    }

    @Test
    fun someTimesAreOverToday() {
        asks("pills at 8 am and 8 pm", "Pills", days("2026-12-24", "2026-12-25"))
        clear("pills today at 8 am and 8 pm", "Pills", "2026-12-24T20:00")
        clear("pills at 10 am and 8 pm", "Pills", "2026-12-24T10:00")
    }

    @Test
    fun theFirstWordBelongsToTheTitle() {
        clear("The Who on the radio tomorrow at 3 pm", "The Who on the radio", "2026-12-25T15:00")
        clear("Tomorrow at 3 pm the dentist", "Dentist", "2026-12-25T15:00")
        clear("Remind me about the dentist tomorrow at 3 pm", "Dentist", "2026-12-25T15:00")
    }
}
