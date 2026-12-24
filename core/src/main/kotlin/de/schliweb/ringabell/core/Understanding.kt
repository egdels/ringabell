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
import java.util.Locale

/** Takes a German sentence apart: what, on which day, at what time. What is not clear becomes a question. */
fun understand(sentence: String, now: LocalDateTime): Draft = Understanding(sentence, now).draft()

private class Understanding(sentence: String, private val now: LocalDateTime) {
    private val today = now.toLocalDate()

    private val original = StringBuilder(unglue(sentence.replace(Regex("\\s+"), " ").trim()))

    /** Lower case and of the same length; what is understood is blotted out. */
    private var rest = original.toString().map { it.lowercaseChar() }.joinToString("")

    private val days = mutableSetOf<Days>()
    private var dayOptions = listOf<LocalDate>()
    private var dayUnclear = false
    private val times = mutableListOf<List<Int>>() // minutes of the day, 1440: midnight at its end
    private var timeUnclear = false
    private val parts = mutableSetOf<Part>()
    private var exact: LocalDateTime? = null

    private fun take(pattern: String, use: (List<String>) -> Unit) = takeMatches(pattern) { use(it.groupValues) }

    private fun takeMatches(pattern: String, use: (MatchResult) -> Unit) {
        for (match in Regex(START + pattern + END).findAll(rest).toList()) {
            use(match)
            rest = rest.replaceRange(match.range, BLOT.toString().repeat(match.value.length))
        }
    }

    private fun has(pattern: String) = Regex(START + pattern + END).containsMatchIn(rest)

    fun draft(): Draft {
        durations()
        repeats()
        dates()
        clock()
        partsOfDay()
        return result()
    }

    // "in zwanzig Minuten", "in anderthalb Stunden", "in drei Tagen"
    private fun durations() {
        val amount = "(\\d+,5|(?:ein|zwei|drei|vier)einhalb|anderthalb|(?:einer )?(?:halben|dreiviertel|viertel)|$NUMBER)"
        val unit = "(minuten?|stunden?|viertelstunde|dreiviertelstunde|tag(?:en)?|wochen?|monat(?:en)?|jahr(?:en)?)"
        take("in (?:etwa |ungefähr |circa )?$amount ?$unit(?: und $NUMBER minuten?)?") { (all, amountText, unitText) ->
            val value = amount(amountText)
            val minutes = when {
                unitText.startsWith("minute") -> value
                unitText == "viertelstunde" -> value * 15
                unitText == "dreiviertelstunde" -> value * 45
                unitText.startsWith("stunde") -> value * 60
                else -> null
            }
            val more = Regex("und ($NUMBER) minuten?$").find(all)?.let { number(it.groupValues[1]) } ?: 0
            val count = value.toLong()
            when {
                exact != null || value <= 0 -> timeUnclear = true
                minutes != null -> exact = now.plusSeconds(((minutes + more) * 60).toLong())
                value != count.toDouble() || more != 0 -> dayUnclear = true
                unitText.startsWith("tag") -> days += Days.Once(today.plusDays(count))
                unitText.startsWith("woche") -> days += Days.Once(today.plusWeeks(count))
                unitText.startsWith("monat") -> days += Days.Once(today.plusMonths(count))
                else -> days += Days.Once(today.plusYears(count))
            }
        }
    }

    private fun amount(text: String): Double = when {
        text.endsWith(",5") -> text.removeSuffix(",5").toDouble() + 0.5
        text == "anderthalb" -> 1.5
        text.endsWith("einhalb") -> number(text.removeSuffix("einhalb")) + 0.5
        text.endsWith("halben") -> 0.5
        text.endsWith("dreiviertel") -> 0.75
        text.endsWith("viertel") -> 0.25
        else -> number(text).toDouble()
    }

    private fun repeats() {
        // Not supported: better a question than a wrong day.
        take("(?:am |jeden |an jedem )?(?:$ORDINAL|letzten) $WEEKDAY (?:im|des|jeden) monats?") { dayUnclear = true }
        if (has("im monat") || has("(?:nächsten|kommenden) monat")) dayUnclear = true
        if (has("alle $NUMBER (?:stunden|minuten)") || has("stündlich")) timeUnclear = true

        take("(?:jeden monat|monatlich) am ($ORDINAL)") { addMonthly(it[1]) }
        take("(?:an )?jeden ($ORDINAL) (?:des monats|im monat)") { addMonthly(it[1]) }
        take("am ($ORDINAL) (?:jeden|eines jeden) monats") { addMonthly(it[1]) }

        take("(?:jeden tag|täglich|jeden)(?= $PART$END)") { days += Days.Daily(1, today) }
        take("(?:jeden tag|täglich)") { days += Days.Daily(1, today) }
        take("(?:jeden ($ORDINAL) tag|alle ($NUMBER) tage)") {
            addEvery(if (it[1].isNotEmpty()) ordinal(it[1]) else number(it[2])) { n -> Days.Daily(n, today) }
        }
        take("(?:an )?(?:werktags|wochentags|unter der woche|jeden werktag)") {
            days += Days.Weekly(DayOfWeek.entries.toSet() - WEEKEND, 1, today)
        }
        take("jedes wochenende") { days += Days.Weekly(WEEKEND, 1, today) }
        take("(?:am|dieses|nächstes|kommendes) wochenende") {
            dayUnclear = true
            dayOptions = WEEKEND.map(::coming)
        }

        var weeks = 0
        take("(?:jede woche|wöchentlich)") { weeks = 1 }
        take("(?:jede ($ORDINAL|zweite|dritte|vierte) woche|alle ($NUMBER) wochen)") {
            weeks = if (it[1].isNotEmpty()) ordinal(it[1]) else number(it[2])
        }
        take("(?:von )?($WEEKDAY)s? bis ($WEEKDAY)s?") { (_, from, to) ->
            val first = weekdays(from).single()
            val count = Math.floorMod(weekdays(to).single().value - first.value, 7)
            addWeekly((0..count).map { first.plus(it.toLong()) }, 1)
        }
        val list = "$WEEKDAY(?:s|$PART?s?)?(?:(?:,| und|, und) (?:am |jeden )?$WEEKDAY(?:s|$PART?s?)?)*"
        take("(?:an )?jeden (?:($ORDINAL) )?($list)") {
            partIn(it[2])
            addWeekly(weekdays(it[2]), if (it[1].isEmpty()) maxOf(weeks, 1) else ordinal(it[1]))
            weeks = 0
        }
        takeMatches("(?:am |immer |immer am )?(${list})") {
            val text = it.groupValues[1]
            val repeated = weeks > 0 || it.value.startsWith("immer") || Regex("${WEEKDAY}s$END").containsMatchIn(text)
            if (repeated) {
                partIn(text)
                addWeekly(weekdays(text), maxOf(weeks, 1))
                weeks = 0
            } else {
                singleDay(it, text)
            }
        }
        if (weeks > 0) dayUnclear = true
    }

    private fun addMonthly(text: String) = when (val day = ordinal(text)) {
        in 1..31 -> days += Days.Monthly(day)
        else -> dayUnclear = true
    }

    private fun addEvery(every: Int, make: (Int) -> Days) {
        if (every in 1..99) days += make(every) else dayUnclear = true
    }

    private fun addWeekly(on: List<DayOfWeek>, every: Int) = addEvery(every) {
        // The count starts with the week of the first day it rings on.
        Days.Weekly(on.toSet(), it, on.minOf { day -> comingOrToday(day) })
    }

    private fun partIn(text: String) =
        Regex("$WEEKDAY($PART)").findAll(text).forEach { parts += part(it.groupValues[1]) }

    private fun coming(day: DayOfWeek): LocalDate = today.with(TemporalAdjusters.next(day))
    private fun comingOrToday(day: DayOfWeek): LocalDate = today.with(TemporalAdjusters.nextOrSame(day))

    /** "Freitag", "am kommenden Freitag", "nächste Woche Freitag" and the like. */
    private fun singleDay(match: MatchResult, text: String) {
        partIn(text)
        val named = weekdays(text)
        val day = named.first()
        val before = rest.substring(0, match.range.first).trimEnd()
        val after = rest.substring(match.range.last + 1).trimStart()
        val nextWeek = Regex("(?:nächste|kommende) woche$").containsMatchIn(before) ||
            Regex("^(?:nächste|kommende|nächster|kommender) woche").containsMatchIn(after)
        val date = coming(day)
        when {
            named.size > 1 -> dayUnclear = true
            nextWeek -> days += Days.Once(today.monday().plusWeeks(1).with(TemporalAdjusters.nextOrSame(day)))
            Regex("übernächste[nr]?$").containsMatchIn(before) -> days += Days.Once(date.plusWeeks(1))
            // Later this week or in the next one: people mean both.
            Regex("nächste[nr]?$").containsMatchIn(before) && date.monday() == today.monday() ->
                offer(date, date.plusWeeks(1))
            Regex("(?:nächste|kommende)[nr]?$").containsMatchIn(before) -> days += Days.Once(date)
            // Said on that very day.
            day == today.dayOfWeek -> if (Regex("^heute|heute$").containsMatchIn(before)) days += Days.Once(today) else offer(today, date)
            else -> days += Days.Once(date)
        }
    }

    private fun offer(vararg options: LocalDate) {
        dayUnclear = true
        dayOptions = options.toList()
    }

    private fun dates() {
        val hadWeekday = days.isNotEmpty() || dayUnclear
        if (!hadWeekday && has("(?:nächste|kommende|diese) woche")) dayUnclear = true
        take("(?:am |in der )?(?:nächste|kommende|diese|übernächste)[nrs]? ?(?:woche)?(?= ?$BLOT)") {}
        take("(?:nächste[nr]?|kommende[nr]?) woche") {}

        val yearly = has("(?:jedes jahr|jährlich)")
        take("(?:jedes jahr|jährlich)") {}
        val lead = "(?:am |den |der |dem |zum |vom )*"
        take("$lead($ORDINAL) ($MONTH)(?: (\\d{4}))?") { addDate(ordinal(it[1]), month(it[2]), it[3], yearly) }
        take("$lead(\\d{1,2})\\. ?(\\d{1,2})\\.(\\d{4}|\\d{2})?(?! ?uhr)") {
            addDate(it[1].toInt(), it[2].toInt(), it[3], yearly)
        }
        take("(?:am |den )(\\d{1,2})\\.(\\d{1,2})(?! ?uhr)") { addDate(it[1].toInt(), it[2].toInt(), "", yearly) }
        take("am ($ORDINAL)") {
            val day = ordinal(it[1])
            val date = (0L..12L).map { n -> today.withDayOfMonth(1).plusMonths(n) }
                .filter { month -> day in 1..month.lengthOfMonth() }.map { month -> month.withDayOfMonth(day) }
                .firstOrNull { date -> date >= today }
            if (date == null) dayUnclear = true else days += Days.Once(date)
        }
        if (yearly && days.none { it is Days.Yearly }) dayUnclear = true

        // "morgen" is tomorrow, except in "heute Morgen", "am Morgen", "Freitag Morgen", "jeden Morgen".
        take("am morgen") { parts += Part.MORNING }
        take("übermorgen") { days += Days.Once(today.plusDays(2)) }
        take("heute") { days += Days.Once(today) }
        take("(?<=$BLOT )morgen") { parts += Part.MORNING }
        take("morgen") { days += Days.Once(today.plusDays(1)) }
    }

    private fun addDate(day: Int, month: Int, year: String, yearly: Boolean) {
        val said = year.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
        // Eight years, so that 29 February is found.
        val years = if (said != null) said..said else today.year..today.year + 8
        val date = years.firstNotNullOfOrNull {
            try {
                LocalDate.of(it, month, day).takeIf { date -> said != null || date >= today }
            } catch (_: DateTimeException) {
                null
            }
        }
        when {
            date == null -> dayUnclear = true
            yearly -> days += Days.Yearly(month, day)
            else -> days += Days.Once(date)
        }
    }

    private fun clock() {
        val found = mutableListOf<Pair<IntRange, List<List<Int>>>>()
        val lead = "(?:so |ab |punkt |genau )?(?:um |gegen |ab |bis |von )?(?:punkt |genau |circa |etwa )?"
        val source = rest
        fun collect(pattern: String, read: (List<String>) -> List<Int?>) = takeMatches(pattern) {
            val minutes = read(it.groupValues)
            if (minutes.any { m -> m == null }) timeUnclear = true
            else found += it.range to minutes.filterNotNull().map(::meanings)
        }

        // "fünf vor halb drei", "Viertel nach neun", "um zehn vor acht"
        collect("$lead(viertel|$NUMBER)(?: minuten?)? (vor|nach) halb ($NUMBER)(?: uhr)?") { (_, by, way, hour) ->
            listOf(clockTime(number(hour) - 1, 30, shift(by, way)))
        }
        collect("$lead(viertel) (vor|nach) ($NUMBER)(?: uhr)?") { (_, by, way, hour) ->
            listOf(clockTime(number(hour), 0, shift(by, way)))
        }
        collect("(?:um |gegen |ab )($NUMBER)(?: minuten?)? (vor|nach) ($NUMBER)(?: uhr)?") { (_, by, way, hour) ->
            listOf(clockTime(number(hour), 0, shift(by, way)))
        }
        collect("$lead(halb|dreiviertel) ($NUMBER)(?: uhr)?") { (_, by, hour) ->
            listOf(clockTime(number(hour) - 1, if (by == "halb") 30 else 45, 0))
        }
        collect("(?:um |gegen )viertel ($NUMBER)(?: uhr)?") { (_, hour) -> listOf(clockTime(number(hour) - 1, 15, 0)) }

        // "15, 17, 18 und 19 Uhr", "14:30 Uhr", "von 9 bis 10 Uhr" (rings at the beginning)
        val single = "$NUMBER(?:[:.]\\d{2})?"
        collect("(?:von )?($single)(?: uhr)? bis $single uhr") { listOf(clockTime(it[1])) }
        collect("$lead($single(?:(?:,| und|, und) (?:um )?$single)*) uhr(?: (\\d{2}|$NUMBER_WORD)$END(?! uhr))?") {
            val spoken = Regex("$START$single").findAll(it[1]).map { time -> time.value }.toList()
            val minutes = it[2].takeIf(String::isNotEmpty)?.let(::number) ?: 0
            if (minutes == 0) spoken.map(::clockTime)
            else spoken.dropLast(1).map(::clockTime) + clockTime(number(spoken.last().substringBefore(':')), minutes, 0)
        }
        collect("$lead(\\d{1,2}:\\d{2})") { listOf(clockTime(it[1])) }
        collect("(?:um )?mitternacht") { listOf(24 * 60) }
        collect("(?:um |gegen )($NUMBER)(?! (?:tage|wochen|stunden|minuten|euro|prozent)$END)") {
            listOf(clockTime(number(it[1]), 0, 0))
        }

        found.sortBy { it.first.first }
        times += found.flatMap { it.second }
        // Two times that nothing connects: one of them was misheard.
        for ((one, two) in found.zipWithNext()) {
            val between = source.substring(one.first.last + 1, two.first.first)
            if (Regex("[ ,]*(?:und|sowie)[ ]*").matches(between)) {
                val gap = one.first.last + 1 until two.first.first
                rest = rest.replaceRange(gap, BLOT.toString().repeat(gap.count()))
            } else {
                timeUnclear = true
            }
        }
    }

    private fun shift(by: String, way: String): Int =
        (if (by == "viertel") 15 else number(by)) * (if (way == "vor") -1 else 1)

    private fun clockTime(text: String): Int? {
        val pieces = text.split(':', '.')
        return clockTime(number(pieces[0]), pieces.getOrNull(1)?.toInt() ?: 0, 0)
    }

    private fun clockTime(hour: Int, minute: Int, shift: Int): Int? {
        val minutes = hour * 60 + minute + shift
        return if (hour in 0..24 && minute in 0..59 && minutes <= 24 * 60) Math.floorMod(minutes, 24 * 60 + 1) else null
    }

    /** Before one o'clock at noon and from 13:00 on there is no doubt. */
    private fun meanings(minutes: Int): List<Int> =
        if (minutes in 60 until 12 * 60) listOf(minutes, minutes + 12 * 60) else listOf(minutes)

    private fun partsOfDay() {
        take("(früh|frühs|morgens|vormittags|mittags|nachmittags|abends|nachts)") { parts += part(it[1]) }
        take("(?:am |in der |gegen |(?<=$BLOT ))($PART)") { parts += part(it[1]) }
    }

    /** What is left of the meanings when a part of the day was said; all of them if it does not fit. */
    private fun narrow(options: List<Int>, part: Part): List<Int> {
        if (options.size == 1) {
            val only = options.single()
            // "zwölf Uhr nachts" is the end of the day.
            return if (part == Part.NIGHT && only / 60 == 12) listOf(24 * 60 + only % 60).filter { it <= 24 * 60 }.ifEmpty { options } else options
        }
        val hour = options.first() / 60
        val late = when (part) {
            Part.MORNING, Part.FORENOON -> false
            Part.NOON -> if (hour in 1..3) true else if (hour >= 10) false else return options
            Part.AFTERNOON -> if (hour <= 7) true else return options
            Part.EVENING -> if (hour >= 4) true else return options
            Part.NIGHT -> if (hour >= 8) true else if (hour <= 5) false else return options
        }
        return listOf(if (late) options.last() else options.first())
    }

    private fun result(): Draft {
        val title = title()
        exact?.let {
            // "in zwanzig Minuten" says everything; a day or a time beside it contradicts.
            if (times.isEmpty() && !timeUnclear && days.isEmpty() && !dayUnclear) {
                return Draft(title, now, Days.Once(it.toLocalDate()), times = listOf(listOf(it.toLocalTime().truncatedTo(ChronoUnit.SECONDS))))
            }
            timeUnclear = true
        }
        val part = parts.singleOrNull()
        var day = days.singleOrNull()
        // "Freitag, den 27. Januar" is one day, said twice, only if both agree.
        if (days.size > 1 || dayUnclear) day = null
        var narrowed = if (timeUnclear) emptyList() else times.map { if (part == null) it else narrow(it, part) }

        if (narrowed.any { 24 * 60 in it }) {
            // The end of a day is the beginning of the next.
            val once = day as? Days.Once
            when {
                narrowed.size > 1 || day != null && once == null || dayUnclear -> narrowed = emptyList()
                once != null -> day = Days.Once(once.date.plusDays(1))
            }
        } else if (part == Part.NIGHT && day == Days.Once(today) && narrowed.isNotEmpty() &&
            narrowed.all { it.size == 1 && it.single() < 6 * 60 && today.atTime(time(it.single())) <= now }
        ) {
            // "heute Nacht um zwei", said in the evening
            day = Days.Once(today.plusDays(1))
        }
        return Draft(
            title, now, day, dayOptions,
            dayUnclear = day == null && (dayUnclear || days.isNotEmpty()),
            times = narrowed.map { it.map(::time) },
            part = part,
        )
    }

    private fun time(minutes: Int): LocalTime = LocalTime.of(minutes / 60 % 24, minutes % 60)

    private fun title(): String {
        val kept = original.indices.joinToString("") { if (rest[it] == BLOT) " " else original[it].toString() }
        var text = kept.replace(Regex("\\s+"), " ").replace(Regex(" (?=[,.!?])"), "")
        while (true) {
            val shorter = text.trim(' ', ',', '.', '!', '?', ':', ';', '-').replace(LEADING, "").replace(TRAILING, "")
            if (shorter == text) break
            text = shorter
        }
        return text.replace(Regex("([,.])[,.]+"), "$1").replaceFirstChar { it.titlecase(Locale.GERMAN) }
    }

    private companion object {
        const val BLOT = '\u0001'
        val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        val LEADING = Regex(
            "^(?:(?:bitte )?erinner[en]? mich|(?:neue )?erinnerung|bitte|daran|dass|an|am|um|und|den|die|das|der|dem)(?=[ ,.:]|$)",
            RegexOption.IGNORE_CASE,
        )
        val TRAILING = Regex("(?:^| )(?:und|am|um|bitte|immer)$", RegexOption.IGNORE_CASE)

        /** "Viertel nach Neunzahnarzt": the recogniser glues the hour to the next word. */
        fun unglue(text: String): String =
            Regex("(?<![\\p{L}\\d])((?:viertel (?:vor|nach)|halb) )($NUMBER_WORD)(\\p{L}{4,})", RegexOption.IGNORE_CASE)
                .replace(text) {
                    val (lead, hour, word) = it.destructured
                    if (isNumber((hour + word).lowercase(Locale.GERMAN))) it.value
                    else "$lead$hour ${word.replaceFirstChar { c -> c.titlecase(Locale.GERMAN) }}"
                }
    }
}
