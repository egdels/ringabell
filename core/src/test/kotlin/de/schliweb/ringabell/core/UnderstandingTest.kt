// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UnderstandingTest {
    /** A Thursday. */
    private val now = LocalDateTime.of(2026, 12, 24, 9, 0)

    /** Clear at once: title and next ringing. */
    private fun clear(sentence: String, title: String, next: String, at: LocalDateTime = now): Schedule {
        val draft = understand(sentence, at, Language.GERMAN)
        assertEquals(emptyList(), draft.questions, sentence)
        assertEquals(title, draft.title, sentence)
        assertEquals(LocalDateTime.parse(next), draft.schedule!!.next(at), sentence)
        return draft.schedule
    }

    private fun asks(sentence: String, title: String, vararg questions: Question, at: LocalDateTime = now): Draft {
        val draft = understand(sentence, at, Language.GERMAN)
        assertEquals(title, draft.title, sentence)
        assertEquals(questions.toList(), draft.questions, sentence)
        assertNull(draft.schedule, sentence)
        return draft
    }

    private fun half(time: String, index: Int = 0) =
        LocalTime.parse(time).let { Question.Half(index, listOf(it, it.plusHours(12))) }

    private val noTime = Question.Time(null)

    @Test
    fun clearSentences() {
        clear("Erinnere mich heute um 18 Uhr an die Wäsche.", "Wäsche", "2026-12-24T18:00")
        clear("Am Freitag um 14:30 Uhr Paket abholen.", "Paket abholen", "2026-12-25T14:30")
        clear("Paket abholen am Freitag um vierzehn Uhr dreißig.", "Paket abholen", "2026-12-25T14:30")
        clear("Morgen früh um 6:15 Uhr Koffer packen.", "Koffer packen", "2026-12-25T06:15")
        clear("Zahnarzt am 27. Januar um 15 Uhr.", "Zahnarzt", "2027-01-27T15:00")
        clear("Zahnarzt am siebenundzwanzigsten Januar um 15 Uhr.", "Zahnarzt", "2027-01-27T15:00")
        clear("Oma anrufen, heute um 21 Uhr.", "Oma anrufen", "2026-12-24T21:00")
        clear("Heute um sieben Uhr nachmittags Müll rausbringen.", "Müll rausbringen", "2026-12-24T19:00")
        clear("Heute Nachmittag um drei Schlüssel zurückgeben.", "Schlüssel zurückgeben", "2026-12-24T15:00")
        clear("Freitagabend um acht Kino", "Kino", "2026-12-25T20:00")
        clear("Am Samstag Morgen um neun Brötchen holen", "Brötchen holen", "2026-12-26T09:00")
        clear("Morgen um 12 Uhr Essen kochen", "Essen kochen", "2026-12-25T12:00")
        clear("Am 27.05. um 16 Uhr Reifen wechseln", "Reifen wechseln", "2027-05-27T16:00")
        clear("Von 14 bis 16 Uhr Handwerker", "Handwerker", "2026-12-24T14:00")
    }

    @Test
    fun durations() {
        clear("In 20 Minuten die Pizza aus dem Ofen holen.", "Pizza aus dem Ofen holen", "2026-12-24T09:20")
        clear("In einer Stunde Backofen ausschalten.", "Backofen ausschalten", "2026-12-24T10:00")
        clear("In anderthalb Stunden Oma anrufen", "Oma anrufen", "2026-12-24T10:30")
        clear("In einer halben Stunde Tee", "Tee", "2026-12-24T09:30")
        clear("In einer Dreiviertelstunde Tee", "Tee", "2026-12-24T09:45")
        clear("In zwei Stunden und 15 Minuten Tee", "Tee", "2026-12-24T11:15")
        clear("In 20 Minuten Pizza", "Pizza", "2026-12-25T00:10", LocalDateTime.of(2026, 12, 24, 23, 50))
        asks("In drei Tagen Auto zur Werkstatt bringen.", "Auto zur Werkstatt bringen", noTime)
            .withTime(LocalTime.of(8, 0)).also { assertEquals(LocalDateTime.parse("2026-12-27T08:00"), it.schedule!!.next(now)) }
    }

    @Test
    fun repeats() {
        clear("Jeden Tag um 20 Uhr Medikamente nehmen.", "Medikamente nehmen", "2026-12-24T20:00")
        clear("Jeden Morgen um 7 Uhr Tabletten", "Tabletten", "2026-12-25T07:00")
        clear("Jeden Abend um zehn Uhr Tür abschließen", "Tür abschließen", "2026-12-24T22:00")
        clear("Jeden zweiten Freitag morgens um 8 Uhr aufräumen.", "Aufräumen", "2026-12-25T08:00").also {
            assertEquals(LocalDateTime.parse("2027-01-08T08:00"), it.next(LocalDateTime.parse("2026-12-25T08:00")))
        }
        clear("Morgens. Dienstags und Donnerstag um 9 Uhr früh Daily.", "Daily", "2026-12-29T09:00").also {
            assertEquals(LocalDateTime.parse("2026-12-31T09:00"), it.next(LocalDateTime.parse("2026-12-29T09:00")))
        }
        clear("Montag bis Freitag um 13 Uhr spazieren", "Spazieren", "2026-12-24T13:00")
        clear("Werktags um 17 Uhr Feierabend", "Feierabend", "2026-12-24T17:00")
        clear("Alle zwei Wochen am Mittwoch um 18 Uhr gelbe Tonne", "Gelbe Tonne", "2026-12-30T18:00").also {
            assertEquals(LocalDateTime.parse("2027-01-13T18:00"), it.next(LocalDateTime.parse("2026-12-30T18:00")))
        }
        clear("Jeden Monat am 31. um 18 Uhr Miete", "Miete", "2026-12-31T18:00").also {
            assertEquals(LocalDateTime.parse("2027-02-28T18:00"), it.next(LocalDateTime.parse("2027-01-31T18:00")))
        }
        clear("Jedes Jahr am 3. März um 18 Uhr Hochzeitstag", "Hochzeitstag", "2027-03-03T18:00")
    }

    @Test
    fun severalTimes() {
        val schedule = clear("Müll am 27.05. um 15, 17, 18 und 19 Uhr.", "Müll", "2027-05-27T15:00")
        assertEquals(listOf(15, 17, 18, 19).map { LocalTime.of(it, 0) }, schedule.times)
        assertEquals(LocalDateTime.parse("2027-05-27T18:00"), schedule.next(LocalDateTime.parse("2027-05-27T17:00")))
        assertNull(schedule.next(LocalDateTime.parse("2027-05-27T19:00")))
        clear("Heute um 14:30 Uhr und um 16 Uhr lüften", "Lüften", "2026-12-24T14:30")
    }

    @Test
    fun asksForTheTime() {
        asks("Blumen am kommenden Freitag.", "Blumen", noTime)
        asks("Kommenden Montag arbeiten.", "Arbeiten", noTime)
        asks("Heute Abend Blumen gießen.", "Blumen gießen", Question.Time(Part.EVENING))
        asks("Jeden zweiten Freitag morgens aufräumen.", "Aufräumen", Question.Time(Part.MORNING))
        asks("Am 3. Januar Miete überweisen.", "Miete überweisen", noTime)
        asks("Milch kaufen.", "Milch kaufen", Question.Day(emptyList()), noTime)
        asks("Morgen um 25 Uhr Tee", "Tee", noTime)
        asks("Alle zwei Stunden trinken", "Alle zwei Stunden trinken", Question.Day(emptyList()), noTime)
        // Misheard "fünf vor halb drei"
        asks("Morgen um fünf Uhr, halb drei Besprechung.", "Besprechung", noTime)
    }

    @Test
    fun asksForTheHalfOfTheDay() {
        val draft = asks("Morgen um halb acht Müll rausbringen.", "Müll rausbringen", half("07:30"))
        assertEquals(LocalDateTime.parse("2026-12-25T19:30"), draft.withHalf(0, LocalTime.of(19, 30)).schedule!!.next(now))
        asks("Jeden Freitag um 10 Uhr den Müll rausbringen.", "Müll rausbringen", half("10:00"))
        asks("Jeden Montag um sieben Uhr Tabletten nehmen.", "Tabletten nehmen", half("07:00"))
        asks("Übermorgen um Viertel nach Neunzahnarzt anrufen.", "Zahnarzt anrufen", half("09:15"))
        asks("Übermorgen um Viertel nach neun Zahnarzt anrufen.", "Zahnarzt anrufen", half("09:15"))
        asks("Morgen um fünf vor halb drei Besprechung", "Besprechung", half("02:25"))
        asks("Morgen um 9 und 15 Uhr lüften", "Lüften", half("09:00"))
        asks("Um drei Kinder abholen", "Kinder abholen", half("03:00"))
        // Neither is only the hour after midnight.
        asks("Morgen um halb eins Mittagessen", "Mittagessen", half("00:30"))
        asks("Morgen um Viertel vor eins Mittagessen", "Mittagessen", half("00:45"))
        clear("Morgen Mittag um halb eins Essen", "Essen", "2026-12-25T12:30")
        clear("Morgen um 0:30 Uhr Tee", "Tee", "2026-12-25T00:30")
        // Seven in the morning is over today.
        clear("Heute um sieben Uhr Müll", "Müll", "2026-12-24T19:00")
    }

    @Test
    fun asksForTheDay() {
        val none = Question.Day(emptyList())
        asks("Am 31. Februar um 15 Uhr Tee", "Tee", none)
        asks("Heute um 8 Uhr morgens Tee", "Tee", none)
        asks("Am 24.12.2025 um 15 Uhr Tee", "Tee", none)
        asks("Am siebenzwanzig Januar um 15 Uhr Zahnarzt", "Siebenzwanzig Januar Zahnarzt", none)
        asks("Nächste Woche um 15 Uhr Tee", "Tee", none)
        // The 27th of January 2027 is a Wednesday.
        asks("Freitag, den 27. Januar um 15 Uhr Tee", "Tee", none)
        clear("Mittwoch, den 30. Dezember um 15 Uhr Tee", "Tee", "2026-12-30T15:00")
        val thursday = LocalDate.of(2026, 12, 24)
        asks("Am Donnerstag um 15 Uhr Tee", "Tee", Question.Day(listOf(thursday, thursday.plusWeeks(1))))
            .withDays(Days.Once(thursday)).also { assertEquals(thursday.atTime(15, 0), it.schedule!!.next(now)) }
        asks("Nächsten Freitag um 15 Uhr Tee", "Tee", Question.Day(listOf(thursday.plusDays(1), thursday.plusDays(8))))
        clear("Nächsten Dienstag um 15 Uhr Tee", "Tee", "2026-12-29T15:00")
        clear("Nächste Woche Freitag um 15 Uhr Tee", "Tee", "2027-01-01T15:00")
        asks("Am ersten Montag im Monat um 15 Uhr Tee", "Tee", none)
    }

    @Test
    fun onlyATimeIsTheNextOne() {
        clear("Um 18 Uhr Wäsche", "Wäsche", "2026-12-24T18:00")
        clear("Um 18 Uhr Wäsche", "Wäsche", "2026-12-25T18:00", now.withHour(20))
    }

    @Test
    fun midnight() {
        clear("Heute um Mitternacht anstoßen", "Anstoßen", "2026-12-25T00:00")
        clear("Heute um 24 Uhr anstoßen", "Anstoßen", "2026-12-25T00:00")
        clear("Heute Nacht um zwei Wecker prüfen", "Wecker prüfen", "2026-12-25T02:00")
        clear("Jeden Tag um Mitternacht Tee", "Tee", "2026-12-25T00:00")
        val friday = LocalDate.of(2026, 12, 25)
        asks("Freitagnacht um zwei Uhr Tee", "Tee", Question.Day(listOf(friday, friday.plusDays(1))))
        clear("Morgen um 0 Uhr anstoßen", "Anstoßen", "2026-12-25T00:00")
        clear("Morgen um 12 Uhr nachts anstoßen", "Anstoßen", "2026-12-26T00:00")
    }

    @Test
    fun asksWhatFor() {
        asks("Morgen um 15 Uhr", "", Question.What)
        asks("", "", Question.What, Question.Day(emptyList()), noTime)
    }

    @Test
    fun wordsInsideOtherWordsStay() {
        clear("Morgen um 15 Uhr Mittagessen mit Frau Sonntagsmaler", "Mittagessen mit Frau Sonntagsmaler", "2026-12-25T15:00")
        clear("Um 15 Uhr 3 Pakete abholen", "3 Pakete abholen", "2026-12-24T15:00")
    }

    @Test
    fun weeklyCountsWholeWeeks() {
        val monday = LocalDate.of(2026, 12, 28)
        val days = Days.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), 2, monday)
        assertEquals(
            listOf(0L, 4L, 14L, 18L),
            (0L..20L).filter { days.includes(monday.plusDays(it)) },
        )
    }

    private fun day(date: String) = Question.Day(listOf(LocalDate.parse(date)))
    private val noDay = Question.Day(emptyList())
    private fun either(vararg times: String) = Question.Half(0, times.map(LocalTime::parse))

    @Test
    fun minutesAreSaidOnce() {
        asks("Morgen um 8.30 Uhr zwei Tabletten nehmen", "Zwei Tabletten nehmen", half("08:30"))
        clear("Morgen früh um 8.30 Uhr zwei Tabletten nehmen", "Zwei Tabletten nehmen", "2026-12-25T08:30")
        clear("Morgen um 15.30 Uhr 20 Liegestütze", "20 Liegestütze", "2026-12-25T15:30")
        clear("Morgen um 15:30 Uhr 20 Liegestütze", "20 Liegestütze", "2026-12-25T15:30")
        clear("Um 13 und 15.30 Uhr zehn Minuten lüften", "Zehn Minuten lüften", "2026-12-24T13:00")
        clear("Um 15.30 Tee", "Tee", "2026-12-24T15:30")
        clear("Am 27.05. um 15.30 Uhr Reifen wechseln", "Reifen wechseln", "2027-05-27T15:30")
    }

    @Test
    fun aCountBehindTheHourIsNotItsMinutes() {
        clear("Jeden Tag um 20 Uhr eine Tablette nehmen", "Eine Tablette nehmen", "2026-12-24T20:00")
        clear("Morgen um 15 Uhr einen Brief schreiben", "Einen Brief schreiben", "2026-12-25T15:00")
        clear("Morgen um 13 Uhr zwei Tabletten nehmen", "Zwei Tabletten nehmen", "2026-12-25T13:00")
        clear("Um 15 Uhr 20 Euro abheben", "20 Euro abheben", "2026-12-24T15:00")
        clear("Um 15 Uhr zehn Minuten dehnen", "Zehn Minuten dehnen", "2026-12-24T15:00")
        clear("Um 15 Uhr 3 Pakete abholen", "3 Pakete abholen", "2026-12-24T15:00")
        // Said as a time.
        clear("Zahnarzt morgen um 15 Uhr 30", "Zahnarzt", "2026-12-25T15:30")
        clear("Zahnarzt morgen um 15 Uhr 30.", "Zahnarzt", "2026-12-25T15:30")
        clear("Morgen um 15 Uhr 30 mit Anna essen", "Mit Anna essen", "2026-12-25T15:30")
        clear("Morgen um 15 Uhr dreißig nachmittags Tee", "Tee", "2026-12-25T15:30")
        clear("Um 15 Uhr fünf und um 17 Uhr lüften", "Lüften", "2026-12-24T15:05")
    }

    @Test
    fun minutesOrACountIsAsked() {
        val draft = asks("Morgen um 15 Uhr 20 Liegestütze", "20 Liegestütze", either("15:00", "15:20"))
        draft.withHalf(0, LocalTime.of(15, 0)).let {
            assertEquals("20 Liegestütze", it.title)
            assertEquals(LocalDateTime.parse("2026-12-25T15:00"), it.schedule!!.next(now))
        }
        draft.withHalf(0, LocalTime.of(15, 20)).let {
            assertEquals("Liegestütze", it.title)
            assertEquals(LocalDateTime.parse("2026-12-25T15:20"), it.schedule!!.next(now))
        }
        // A title that was typed stays.
        assertEquals("Sport", draft.withTitle("Sport").withHalf(0, LocalTime.of(15, 20)).title)

        asks("Am Freitag um vierzehn Uhr dreißig Paket abholen.", "Dreißig Paket abholen", either("14:00", "14:30"))
            .withHalf(0, LocalTime.of(14, 30)).let { assertEquals("Paket abholen", it.title) }
        asks("Morgen um 13 Uhr fünf Tabletten nehmen", "Fünf Tabletten nehmen", either("13:00", "13:05"))
        asks("Morgen um fünfzehn dreißig Zahnarzt", "Dreißig Zahnarzt", either("15:00", "15:30"))
            .withHalf(0, LocalTime.of(15, 30)).let { assertEquals("Zahnarzt", it.title) }
        asks("Morgen um acht dreißig", "", Question.What, either("08:30", "20:30"))
        asks("Morgen um 8 Uhr 20 Liegestütze", "20 Liegestütze", either("08:00", "08:20", "20:00", "20:20"))
    }

    @Test
    fun unknownRepeatsAreAsked() {
        asks("Jeden Monat um 15 Uhr Miete", "Miete", noDay)
        asks("Monatlich um 15 Uhr Miete", "Miete", noDay)
        asks("Zweimal die Woche um 15 Uhr Tee", "Zweimal die Woche Tee", noDay)
        asks("Jedes Quartal um 15 Uhr Zähler ablesen", "Jedes Quartal Zähler ablesen", noDay)
        asks("Am ersten Weihnachtstag um 15 Uhr Gans in den Ofen", "Ersten Weihnachtstag Gans in den Ofen", day("2027-01-01"))
        asks("Am zweiten Advent um 15 Uhr Kerze anzünden", "Zweiten Advent Kerze anzünden", day("2027-01-02"))
    }

    @Test
    fun moreRepeats() {
        clear("Jede Nacht um 23 Uhr Tabletten", "Tabletten", "2026-12-24T23:00").also { assertEquals(Days.Daily(1, now.toLocalDate()), it.days) }
        clear("Jeden 15. um 15 Uhr Miete", "Miete", "2027-01-15T15:00").also { assertEquals(Days.Monthly(15), it.days) }
        clear("Jeden ersten um 15 Uhr Miete", "Miete", "2027-01-01T15:00").also { assertEquals(Days.Monthly(1), it.days) }
        clear("Immer am ersten um 15 Uhr Miete", "Miete", "2027-01-01T15:00").also { assertEquals(Days.Monthly(1), it.days) }
        clear("Jeden Arbeitstag um 15 Uhr Tee", "Tee", "2026-12-24T15:00")
        clear("Sonntagabends um 8 Tatort", "Tatort", "2026-12-27T20:00").also {
            assertEquals(setOf(DayOfWeek.SUNDAY), (it.days as Days.Weekly).on)
        }
        clear("Freitagabend um acht Kino", "Kino", "2026-12-25T20:00").also { assertEquals(Days.Once(LocalDate.of(2026, 12, 25)), it.days) }
    }

    @Test
    fun spokenDates() {
        clear("Am zwölften fünften um 15 Uhr Zahnarzt", "Zahnarzt", "2027-05-12T15:00")
        clear("Am dritten zweiten um 15 Uhr Zahnarzt", "Zahnarzt", "2027-02-03T15:00")
        clear("Am ersten um 15 Uhr Miete", "Miete", "2027-01-01T15:00")
        clear("Am 15. Zahnarzt um 10 Uhr vormittags", "Zahnarzt", "2027-01-15T10:00")
    }

    @Test
    fun daysThatAreNotClearAreAsked() {
        asks("In der nächsten Woche um 15 Uhr Tee", "Tee", noDay)
        asks("Anfang nächster Woche um 15 Uhr Tee", "Tee", noDay)
        asks("Ende des Monats um 15 Uhr Tee", "Tee", noDay)
        asks("Nächstes Jahr um 15 Uhr Tee", "Tee", noDay)
        asks("Gestern um 15 Uhr Tee", "Tee", noDay)
        asks("Letzten Montag um 15 Uhr Tee", "Tee", noDay)
        asks("Um 15 Uhr Geschenk für Sonntag kaufen", "Geschenk für Sonntag kaufen", day("2026-12-27"))
        clear("Erinnerung für Sonntag um 15 Uhr Kuchen backen", "Kuchen backen", "2026-12-27T15:00")
        clear("Für Sonntag um 15 Uhr Kuchen backen", "Kuchen backen", "2026-12-27T15:00")
        // Said on a Sunday: tomorrow, or a week later.
        val sunday = LocalDateTime.of(2026, 12, 27, 9, 0)
        asks("Nächsten Montag um 15 Uhr Tee", "Tee", Question.Day(listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 4))), at = sunday)
    }

    @Test
    fun afterMidnight() {
        clear("Heute Nacht um 12:30 Uhr Tee", "Tee", "2026-12-25T00:30")
        clear("Um 12 Uhr 30 nachts Tee", "Tee", "2026-12-25T00:30")
        asks("Morgen um 12 Uhr 30 nachts Tee", "Tee", Question.Day(listOf(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 26))))
        clear("Morgen um 12 Uhr nachts anstoßen", "Anstoßen", "2026-12-26T00:00")
        // One of the two was misheard.
        asks("Morgen um 15 Uhr nachts Tee", "Tee", Question.Time(Part.NIGHT))
        asks("Morgen um 22 Uhr vormittags Tee", "Tee", Question.Time(Part.FORENOON))
    }

    @Test
    fun durationsWithMinutes() {
        clear("In 2 Stunden 30 Minuten Tee", "Tee", "2026-12-24T11:30")
        clear("In zwei Stunden und dreißig Minuten Tee", "Tee", "2026-12-24T11:30")
        clear("In anderthalb Stunden Tee", "Tee", "2026-12-24T10:30")
    }

    @Test
    fun someTimesAreOverToday() {
        val at = LocalDateTime.of(2026, 12, 24, 16, 0)
        val draft = asks("Um 15 und 17 Uhr Tee", "Tee", Question.Day(listOf(at.toLocalDate(), at.toLocalDate().plusDays(1))), at = at)
        assertEquals(LocalDateTime.parse("2026-12-24T17:00"), draft.withDays(Days.Once(at.toLocalDate())).schedule!!.next(at))
        assertEquals(LocalDateTime.parse("2026-12-25T15:00"), draft.withDays(Days.Once(at.toLocalDate().plusDays(1))).schedule!!.next(at))
        clear("Um 15 und 17 Uhr Tee", "Tee", "2026-12-24T15:00")
        clear("Um 15 und 17 Uhr Tee", "Tee", "2026-12-25T15:00", at = LocalDateTime.of(2026, 12, 24, 18, 0))
    }

    @Test
    fun noSentenceStopsTheApp() {
        val long = "Um " + (1..3000).joinToString(", ") { "${it % 24}" } + " Uhr Tee"
        for (language in Language.entries) {
            for (sentence in listOf(long, "in 99999999999999999999,5 Stunden Tee", "tea in 99999999999999999999.5 hours", "x".repeat(100_000))) {
                val draft = understand(sentence, now, language)
                assertNull(draft.schedule, sentence.take(40))
            }
        }
    }

    @Test
    fun theFirstWordBelongsToTheTitle() {
        clear("Die Ärzte hören morgen um 15 Uhr", "Die Ärzte hören", "2026-12-25T15:00")
        clear("An- und Verkauf morgen um 15 Uhr", "An- und Verkauf", "2026-12-25T15:00")
        clear("An und Verkauf morgen um 15 Uhr", "An und Verkauf", "2026-12-25T15:00")
        // Left over from what was understood, or from asking to be reminded.
        clear("Morgen um 15 Uhr den Müll rausbringen", "Müll rausbringen", "2026-12-25T15:00")
        clear("Erinnere mich morgen um 15 Uhr an den Zahnarzt", "Zahnarzt", "2026-12-25T15:00")
    }
}
