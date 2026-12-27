// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Takes a sentence apart: what, on which day, at what time. What is not clear becomes a question. */
fun understand(sentence: String, now: LocalDateTime, language: Language): Draft = try {
    // What is longer was not said in one breath.
    val said = sentence.take(LONGEST)
    when (language) {
        Language.GERMAN -> GermanUnderstanding(said, now)
        Language.ENGLISH -> EnglishUnderstanding(said, now)
    }.draft()
} catch (_: RuntimeException) {
    nothing(sentence, now)
} catch (_: StackOverflowError) {
    nothing(sentence, now)
}

private const val LONGEST = 1000

/** No sentence may stop the app, as it is read again at every start: then nothing is understood, and all is asked. */
private fun nothing(sentence: String, now: LocalDateTime) = Draft(sentence.replace(Regex("\\s+"), " ").trim().take(LONGEST), now)

/** Not inside a word; \b is ASCII only on some Java versions. */
internal const val START = "(?<![\\p{L}\\d])"
internal const val END = "(?![\\p{L}\\d])"

/** One of [words], the longest that fits. */
internal fun oneOf(words: Collection<String>) = words.sortedByDescending { it.length }.joinToString("|", "(?:", ")")

/** Put in the place of what is understood. */
internal const val BLOT = '\u0001'

/** The end of the day, in minutes. */
internal const val MIDNIGHT = 24 * 60

internal val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

/** What all languages have in common; each has its own patterns in [read]. */
internal abstract class Understanding(sentence: String, protected val now: LocalDateTime) {
    protected val today: LocalDate = now.toLocalDate()

    private val original = sentence.replace(Regex("\\s+"), " ").trim()

    /** Lower case and of the same length; what is understood is blotted out. */
    protected var rest = original.map { it.lowercaseChar() }.joinToString("")
        private set

    protected val days = mutableSetOf<Days>()
    private var dayOptions = listOf<LocalDate>()
    protected var dayUnclear = false
    private val found = mutableListOf<Pair<IntRange, List<List<Int>>>>()
    protected var timeUnclear = false
    protected val parts = mutableSetOf<Part>()
    protected var exact: LocalDateTime? = null

    /** Where a number stands behind an hour that may be its minutes or the first word of the title, and the number. */
    protected var counted: Pair<IntRange, Int>? = null

    /** Words around the title that do not belong to it. */
    protected abstract val leading: Regex
    
    /** At the very beginning of a sentence these are not left over from anything. */
    protected abstract val article: Regex
    protected abstract val trailing: Regex

    /** At night, hours up to the first are early, from the second on late, and others are neither. */
    protected open val night = 5 to 8

    /** Whether midnight on a day can only be the one at its end. */
    protected open val midnightEndsTheDay = true

    protected abstract fun read()

    fun draft(): Draft {
        read()
        return result()
    }

    protected fun take(pattern: String, use: (List<String>) -> Unit) = takeMatches(pattern) { use(it.groupValues) }

    protected fun takeMatches(pattern: String, use: (MatchResult) -> Unit) {
        for (match in Regex(START + pattern + END).findAll(rest).toList()) {
            use(match)
            blot(match.range)
        }
    }

    private fun blot(range: IntRange) {
        rest = rest.replaceRange(range, BLOT.toString().repeat(range.count()))
    }

    protected fun has(pattern: String) = Regex(START + pattern + END).containsMatchIn(rest)

    protected fun addMonthly(day: Int) {
        if (day in 1..31) days += Days.Monthly(day) else dayUnclear = true
    }

    protected fun addEvery(every: Int, make: (Int) -> Days) {
        if (every in 1..99) days += make(every) else dayUnclear = true
    }

    protected fun addWeekly(on: Collection<DayOfWeek>, every: Int) = addEvery(every) {
        // The count starts with the week of the first day it rings on.
        Days.Weekly(on.toSet(), it, on.minOf { day -> comingOrToday(day) })
    }

    protected fun coming(day: DayOfWeek): LocalDate = today.with(TemporalAdjusters.next(day))
    private fun comingOrToday(day: DayOfWeek): LocalDate = today.with(TemporalAdjusters.nextOrSame(day))

    /** Asks for the day; these are the likely ones. */
    protected fun offer(options: List<LocalDate>) {
        dayUnclear = true
        dayOptions = options
    }

    /** The next one, without a year; null if there is no such day or it is over. */
    protected fun date(day: Int, month: Int, year: String): LocalDate? {
        val said = year.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
        // Eight years, so that 29 February is found.
        val years = if (said != null) said..said else today.year..today.year + 8
        return years.firstNotNullOfOrNull {
            try {
                LocalDate.of(it, month, day).takeIf { date -> said != null || date >= today }
            } catch (_: DateTimeException) {
                null
            }
        }
    }

    protected fun addDate(day: Int, month: Int, year: String, yearly: Boolean) {
        val date = date(day, month, year)
        when {
            date == null -> dayUnclear = true
            yearly -> days += Days.Yearly(month, day)
            else -> days += Days.Once(date)
        }
    }

    protected fun dayOfMonth(day: Int): LocalDate? =
        (0L..12L).map { n -> today.withDayOfMonth(1).plusMonths(n) }
            .filter { month -> day in 1..month.lengthOfMonth() }.map { month -> month.withDayOfMonth(day) }
            .firstOrNull { date -> date >= today }

    protected fun addDayOfMonth(day: Int) {
        val date = dayOfMonth(day)
        if (date == null) dayUnclear = true else days += Days.Once(date)
    }

    /** Times that [read] finds in a match: for each what it can mean, in minutes of the day; null is no time. */
    protected fun collect(pattern: String, read: (List<String>) -> List<List<Int>?>) = collectMatches(pattern) { read(it.groupValues) }

    protected fun collectMatches(pattern: String, read: (MatchResult) -> List<List<Int>?>) = takeMatches(pattern) {
        val times = read(it)
        if (times.any { time -> time == null }) timeUnclear = true
        else found += it.range to times.filterNotNull()
    }

    /** Two times that none of the words [and] connects: one of them was misheard. */
    protected fun connect(and: String) {
        found.sortBy { it.first.first }
        for ((one, two) in found.zipWithNext()) {
            val gap = one.first.last + 1 until two.first.first
            if (Regex("[ ,]*(?:$and)[ ]*").matches(rest.substring(gap.first, two.first.first))) blot(gap) else timeUnclear = true
        }
    }

    /** From one o'clock in the afternoon on there is no doubt, nor after noon or midnight, unless it was [spoken] like "ten to one". */
    protected fun meanings(minutes: Int, spoken: Boolean = false): List<Int> =
        if (minutes in (if (spoken) 0 else 60) until 12 * 60) listOf(minutes, minutes + 12 * 60) else listOf(minutes)

    /** What is left of the meanings when a part of the day was said; all of them if it does not fit. */
    private fun narrow(options: List<Int>, part: Part): List<Int> {
        if (options.size == 1) {
            val only = options.single()
            val hour = only / 60
            return when {
                // Twelve at night is the end of the day, and half past twelve the beginning of the next.
                part == Part.NIGHT && hour == 12 -> listOf(if (only % 60 == 0) MIDNIGHT else only % 60)
                contradicts(hour, part) -> emptyList()
                else -> options
            }
        }
        val hour = options.first() / 60
        val late = when (part) {
            Part.MORNING, Part.FORENOON -> false
            Part.NOON -> if (hour in 0..3) true else if (hour >= 10) false else return options
            Part.AFTERNOON -> if (hour <= 7) true else return options
            Part.EVENING -> if (hour >= 4) true else return options
            Part.NIGHT -> if (hour >= night.second) true else if (hour <= night.first) false else return options
        }
        return listOf(if (late) options.last() else options.first())
    }

    /** "15 Uhr nachts": one of the two was misheard. */
    private fun contradicts(hour: Int, part: Part) = when (part) {
        Part.MORNING, Part.FORENOON -> hour in 13..23
        Part.NOON -> hour in 16..24 || hour == 0
        Part.AFTERNOON -> hour in 20..24 || hour == 0
        Part.EVENING -> hour in 12..15
        Part.NIGHT -> hour in 6..17
    }

    private fun result(): Draft {
        val title = title()
        exact?.let {
            // "in zwanzig Minuten" says everything; a day or a time beside it contradicts.
            if (found.isEmpty() && !timeUnclear && days.isEmpty() && !dayUnclear) {
                return Draft(
                    title, now, Days.Once(it.toLocalDate()), times = listOf(listOf(it.toLocalTime().truncatedTo(ChronoUnit.SECONDS))),
                    words = words(title),
                )
            }
            timeUnclear = true
        }
        val part = parts.singleOrNull()
        // "Freitag, den 27. Januar" is one day, said twice, only if both agree.
        var day = if (days.size > 1 || dayUnclear) null else days.singleOrNull()
        // One time may have meanings in several hours ("half seven"); each keeps its own half of the day.
        var narrowed = if (timeUnclear) emptyList() else found.flatMap { it.second }.map { all ->
            if (part == null) all else all.groupBy { it % (12 * 60) }.values.flatMap { narrow(it, part) }.sorted()
        }
        if (narrowed.any { it.isEmpty() }) narrowed = emptyList()

        val once = (day as? Days.Once)?.date
        fun dayOrNext() {
            offer(listOf(once!!, once.plusDays(1)))
            day = null
        }
        if (narrowed.any { MIDNIGHT in it }) {
            // The end of a day is the beginning of the next.
            when {
                narrowed.size > 1 || dayUnclear -> narrowed = emptyList()
                day == null || day == Days.Daily(1, today) -> Unit
                once == null -> narrowed = emptyList()
                midnightEndsTheDay || once == today -> day = Days.Once(once.plusDays(1))
                else -> dayOrNext()
            }
        } else if (part == Part.NIGHT && once != null && narrowed.isNotEmpty() &&
            narrowed.all { it.size == 1 && it.single() < 6 * 60 }
        ) {
            // "Freitagnacht um zwei": the night begins on Friday, but two o'clock is on Saturday.
            if (once != today) dayOrNext()
            // "heute Nacht um zwei", said in the evening
            else if (narrowed.all { today.atTime(time(it.single())) <= now }) day = Days.Once(today.plusDays(1))
        }
        return Draft(
            title, now, day, dayOptions,
            dayUnclear = day == null && (dayUnclear || days.isNotEmpty()),
            times = narrowed.map { it.map(::time) },
            part = part,
            words = words(title),
            minutes = counted?.takeIf { narrowed.isNotEmpty() }?.let { (place, minute) ->
                title(place).let { Minutes(minute, it, words(it, place)) }
            },
        )
    }

    private fun time(minutes: Int): LocalTime = LocalTime.of(minutes / 60 % 24, minutes % 60)

    /**
     * Which words of the sentence, as blanks divide it, [title] is made of: the ones that are left, without
     * those that were taken from its beginning and end. Null if the title cannot be found in them.
     */
    private fun words(title: String, without: IntRange = IntRange.EMPTY): List<Int>? {
        fun plain(text: String) = text.filter { it.isLetterOrDigit() }.lowercase()
        val wanted = title.split(' ').map(::plain).filter { it.isNotEmpty() }
        if (wanted.isEmpty()) return null
        var at = 0
        val left = original.split(' ').mapIndexedNotNull { index, word ->
            val kept = word.indices.filter { rest[at + it] != BLOT && at + it !in without }.map { word[it] }.joinToString("")
            at += word.length + 1
            plain(kept).takeIf { it.isNotEmpty() }?.let { index to it }
        }
        val first = (0..left.size - wanted.size).firstOrNull { from -> wanted.indices.all { left[from + it].second == wanted[it] } }
        return first?.let { from -> wanted.indices.map { left[from + it].first } }
    }

    /** What is left of the sentence, also without what stands at [without]. */
    private fun title(without: IntRange = IntRange.EMPTY): String {
        val kept = original.indices.joinToString("") { if (rest[it] == BLOT || it in without) " " else original[it].toString() }
        var text = kept.replace(Regex("\\s+"), " ").replace(Regex(" (?=[,.!?])"), "")
        // "Die Ärzte hören", "An- und Verkauf": said first, it belongs to what is to be done.
        val own = article.find(original)?.let { rest.startsWith(it.value.lowercase()) } == true
        while (true) {
            val trimmed = text.trim(' ', ',', '.', '!', '?', ':', ';', '-')
            val shorter = (if (own) trimmed else trimmed.replace(leading, "")).replace(trailing, "")
            if (shorter == text) break
            text = shorter
        }
        return text.replace(Regex("([,.])[,.]+"), "$1").replaceFirstChar { it.titlecaseChar() }
    }
}
