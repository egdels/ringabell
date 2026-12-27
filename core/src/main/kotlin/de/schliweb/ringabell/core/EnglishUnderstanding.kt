// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import de.schliweb.ringabell.core.English.HOUR_WORD
import de.schliweb.ringabell.core.English.MINUTE_WORD
import de.schliweb.ringabell.core.English.MONTH
import de.schliweb.ringabell.core.English.NUMBER
import de.schliweb.ringabell.core.English.ORDINAL
import de.schliweb.ringabell.core.English.PART
import de.schliweb.ringabell.core.English.WEEKDAY
import de.schliweb.ringabell.core.English.month
import de.schliweb.ringabell.core.English.number
import de.schliweb.ringabell.core.English.ordinal
import de.schliweb.ringabell.core.English.part
import de.schliweb.ringabell.core.English.weekdays
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

/** British and American; where they differ, it asks. */
internal class EnglishUnderstanding(sentence: String, now: LocalDateTime) : Understanding(sentence.replace('’', '\''), now) {
    override val leading = Regex(
        "^(?:(?:please |can you |could you )*remind me|(?:please )?(?:set|create|add|make) (?:me )?(?:a |an )?(?:new )?reminder|" +
            "(?:a )?(?:new )?reminder|(?:don't|do not) (?:let me )?forget|please|to|that|about|of|and|on|at|for|the|an?)(?=[ ,.:]|$)",
        RegexOption.IGNORE_CASE,
    )
    override val article = Regex("^(?:the|an?)(?= )", RegexOption.IGNORE_CASE)
    override val trailing = Regex("(?:^| )(?:and|at|by|for|the|please)$", RegexOption.IGNORE_CASE)

    override val night = 3 to 6
    override val midnightEndsTheDay = false

    /** "am" or "pm" was said. */
    private var am = false
    private var pm = false
    private var noon = false

    override fun read() {
        durations()
        repeats()
        dates()
        clock()
        partsOfDay()
        val beforeNoon = Part.MORNING in parts
        val afterNoon = Part.AFTERNOON in parts || Part.EVENING in parts
        if (am && afterNoon || pm && beforeNoon || noon && Part.NIGHT in parts) timeUnclear = true
        // "every" with something unknown: once would be wrong.
        if (days.isEmpty() && has("(?:every|each)")) dayUnclear = true
    }

    // "in twenty minutes", "in an hour and a half", "in two weeks' time", "three days from now"
    private fun durations() {
        val amount = "(\\d{1,3}\\.5|$NUMBER and a half|half an?|half|(?:an? |one )?quarter(?: of)? an|three[ -]quarters? of an|an?|$NUMBER)"
        val unit = "(minutes?|mins?|hours?|hrs?|days?|weeks?|fortnight|months?|years?)"
        val more = "(?: and (a half|a quarter)| (?:and )?($NUMBER) (?:minutes?|mins?))?"
        val about = "(?:about |around |roughly |approximately |exactly )?"
        fun use(groups: List<String>) {
            val (_, amountText, unitText, part, minutes) = groups
            val value = amount(amountText) + when (part) {
                "a half" -> 0.5
                "a quarter" -> 0.25
                else -> 0.0
            }
            val extra = minutes.takeIf(String::isNotEmpty)?.let(::number) ?: 0
            val count = value.toLong()
            when {
                exact != null || value <= 0 -> timeUnclear = true
                unitText.startsWith("min") -> if (extra > 0) timeUnclear = true else exact = now.plusSeconds((value * 60).toLong())
                unitText.startsWith("h") -> exact = now.plusSeconds((value * 3600).toLong() + extra * 60)
                value != count.toDouble() || extra != 0 -> dayUnclear = true
                unitText.startsWith("day") -> days += Days.Once(today.plusDays(count))
                unitText.startsWith("week") -> days += Days.Once(today.plusWeeks(count))
                unitText.startsWith("fortnight") -> days += Days.Once(today.plusWeeks(2 * count))
                unitText.startsWith("month") -> days += Days.Once(today.plusMonths(count))
                else -> days += Days.Once(today.plusYears(count))
            }
        }
        take("in $about$amount[ -]?$unit$more(?:'s? time)?(?: from (?:now|today))?", ::use)
        take("$amount $unit$more from (?:now|today)", ::use)
        take("(?:an?|one) week from tomorrow") { days += Days.Once(today.plusDays(8)) }
    }

    private fun amount(text: String): Double = when {
        text.endsWith(" and a half") -> number(text.removeSuffix(" and a half")) + 0.5
        text.startsWith("half") -> 0.5
        text.startsWith("three") && "quarter" in text -> 0.75
        "quarter" in text -> 0.25
        text == "a" || text == "an" -> 1.0
        "." in text -> text.toDouble()
        else -> number(text).toDouble()
    }

    private fun repeats() {
        // Over, or not a day: any day to come would be wrong.
        take("(?:on |in |during )?(?:the )?last (?:$WEEKDAY|week|month|year|night)") { dayUnclear = true }
        take("(?:the day before )?yesterday") { dayUnclear = true }
        take("(?:at |by |before |in )?(?:the )?(?:beginning|start|middle|end) of (?:the |this |next )?(?:week|month|year)") { dayUnclear = true }
        take("(?:in |by )?(?:the )?(?:next|coming|following) year") { dayUnclear = true }
        take("$NUMBER weeks? (?:from|after)(?= (?:this |next )?$WEEKDAY)") { dayUnclear = true }

        // Not supported: better a question than a wrong day.
        take("(?:on )?(?:the |every )?(?:$ORDINAL|last) $WEEKDAY (?:of|in) (?:the|every|each|this|next) month") { dayUnclear = true }
        if (has("(?:this|next) month") || has("(?:bi-?weekly|bi-?monthly|every $NUMBER (?:months|years)|every other (?:month|year))")) dayUnclear = true
        if (has("(?:once|twice|$NUMBER times) (?:an?|per|every|each) (?:day|week|month|year)")) dayUnclear = true
        if (has("(?:every|each) (?:$NUMBER |half |other )?(?:hours?|minutes?)") || has("hourly")) timeUnclear = true

        take("(?:(?:every|each) month|monthly) on the ($ORDINAL)") { addMonthly(ordinal(it[1])) }
        take("(?:on )?the ($ORDINAL) (?:day )?(?:of )?(?:every|each) month") { addMonthly(ordinal(it[1])) }
        if (has("(?:every month|each month|monthly)")) dayUnclear = true

        take("(?:every|each)(?= $PART$END)") { days += Days.Daily(1, today) }
        take("(?:(?:every|each)(?: single)? day|everyday|daily)") { days += Days.Daily(1, today) }
        take("every (?:(other)|($ORDINAL)) day") {
            addEvery(if (it[1].isNotEmpty()) 2 else ordinal(it[2])) { n -> Days.Daily(n, today) }
        }
        take("every ($NUMBER) days") { addEvery(number(it[1])) { n -> Days.Daily(n, today) } }
        take("(?:on )?(?:(?:every |each )?(?:weekday|workday|working day)|weekdays|workdays)") {
            days += Days.Weekly(DayOfWeek.entries.toSet() - WEEKEND, 1, today)
        }
        take("(?:(?:every|each) weekend|(?:on |at )?weekends)") { days += Days.Weekly(WEEKEND, 1, today) }
        take("(?:on |over |at )?(?:this|next|the)(?: coming)? weekend") { offer(WEEKEND.map(::coming)) }

        var weeks = 0
        take("(?:every week|each week|weekly)") { weeks = 1 }
        take("(?:every other week|every fortnight|fortnightly)") { weeks = 2 }
        take("every (?:($ORDINAL) week|($NUMBER) weeks)") { weeks = if (it[1].isNotEmpty()) ordinal(it[1]) else number(it[2]) }
        // Not "Monday's meeting": that is what the reminder is about.
        val day = "$WEEKDAY(?!'s)"
        take("(?:from |every )?($day)s? (?:to|through|thru|till|until) ($day)s?") { (_, from, to) ->
            val first = weekdays(from).single()
            val count = Math.floorMod(weekdays(to).single().value - first.value, 7)
            addWeekly((0..count).map { first.plus(it.toLong()) }, 1)
        }
        val one = "${day}s?(?: ${PART}s?)?"
        val list = "$one(?:(?:,? and |, ?| & )(?:on |every )?$one){0,$MOST}"
        take("(?:on )?(?:every|each) (?:(?:(other)|($ORDINAL)) )?($list)") {
            partIn(it[3])
            val every = if (it[1].isNotEmpty()) 2 else if (it[2].isNotEmpty()) ordinal(it[2]) else maxOf(weeks, 1)
            addWeekly(weekdays(it[3]), every)
            weeks = 0
        }
        takeMatches("(?:on |for |by )?(?:(this|this coming|the coming|coming|next) )?($list)( after next)?") {
            val (which, text, afterNext) = it.destructured
            partIn(text)
            val named = weekdays(text)
            if (weeks > 0 || Regex("${WEEKDAY}s$END").containsMatchIn(text)) {
                addWeekly(named, maxOf(weeks, 1))
                weeks = 0
            } else if (named.size > 1 || afterNext.isNotEmpty()) {
                dayUnclear = true
            } else {
                singleDay(it.range, named.single(), which == "next")
            }
        }
        if (weeks > 0) dayUnclear = true
    }

    private fun partIn(text: String) =
        Regex("$WEEKDAY ($PART)").findAll(text).forEach { parts += part(it.groupValues[1]) }

    private fun singleDay(range: IntRange, day: DayOfWeek, next: Boolean) {
        val before = rest.substring(0, range.first).trimEnd()
        val after = rest.substring(range.last + 1).trimStart()
        val date = coming(day)
        when {
            Regex("next week$").containsMatchIn(before) || Regex("^(?:of |in )?next week").containsMatchIn(after) ->
                days += Days.Once(today.monday().plusWeeks(1).with(TemporalAdjusters.nextOrSame(day)))
            Regex("(?:^| )(?:an?|one) week(?: from)?$").containsMatchIn(before) || Regex("^week$END").containsMatchIn(after) ->
                days += Days.Once(date.plusWeeks(1))
            // Very soon, or in the week after that: people mean both.
            next && (date.monday() == today.monday() || date == today.plusDays(1)) -> offer(listOf(date, date.plusWeeks(1)))
            next -> days += Days.Once(date)
            // Said on that very day.
            day == today.dayOfWeek ->
                if (Regex("today,?$").containsMatchIn(before)) days += Days.Once(today) else offer(listOf(today, date))
            else -> days += Days.Once(date)
        }
    }

    private fun dates() {
        if (days.isEmpty() && !dayUnclear && has("(?:this|next|the coming|coming) week")) dayUnclear = true
        take("(?:in |of )?(?:this|next|the coming|coming) week") {}
        take("(?:an?|one) week(?: from)?(?= ?$BLOT)") {}
        take("(?<=$BLOT )week") {}

        val year = "(?:every year|each year|yearly|annually)"
        val yearly = has(year)
        take(year) {}
        val lead = "(?:on |for |by |from )?(?:the )?"
        val notATime = "(?! ?(?:[ap]\\.? ?m$END|o'? ?clock|:\\d))"
        val said = "(?:,? (\\d{4})(?! ?(?:hours|hrs)))?"
        val number = "($ORDINAL|$NUMBER)"
        take("$lead$number(?: of)? ($MONTH)\\.?$END$said") { addDate(day(it[1]), month(it[2]), it[3], yearly) }
        take("$lead($MONTH)\\.? (?:the )?$number$END$notATime$said") { addDate(day(it[2]), month(it[1]), it[3], yearly) }
        take("$lead(\\d{4})-(\\d{2})-(\\d{2})") { addDate(it[3].toInt(), it[2].toInt(), it[1], yearly) }
        // April 3rd in America is 3/4 elsewhere, and the other way round.
        take("$lead(?!24/7)(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}|\\d{2}))?(?!/)") { (_, one, two, inYear) ->
            val dates = listOfNotNull(date(one.toInt(), two.toInt(), inYear), date(two.toInt(), one.toInt(), inYear)).distinct()
            when {
                dates.size != 1 -> offer(dates.sorted())
                yearly -> days += Days.Yearly(dates[0].monthValue, dates[0].dayOfMonth)
                else -> days += Days.Once(dates[0])
            }
        }
        take("(?:on|by|for) the ($ORDINAL)(?= ?(?:$|[,.$BLOT]|at |to ))") { addDayOfMonth(ordinal(it[1])) }
        // "on the 3rd submit taxes", but also "on the 3rd floor"
        Regex("${START}on the ($ORDINAL)$END").find(rest)?.let { if (days.isEmpty()) offer(listOfNotNull(dayOfMonth(ordinal(it.groupValues[1])))) }
        if (yearly && days.none { it is Days.Yearly }) dayUnclear = true

        // The day of it was misheard: any other day would be wrong. "may" and "march" are other words as well.
        if (days.isEmpty() && (has("(?!may|mar)$MONTH") || has("of $MONTH"))) dayUnclear = true

        val about = "(?:on |for |by )?"
        take("(?:$about|in )(?:(?:the|a) )?day after (?:to )?tomorrow") { days += Days.Once(today.plusDays(2)) }
        take("${about}tomorrow(?!'s)") { days += Days.Once(today.plusDays(1)) }
        take("${about}today(?!'s)") { days += Days.Once(today) }
        take("${about}tonight(?!'s)") {
            days += Days.Once(today)
            parts += Part.NIGHT
        }
        take("${about}this ($PART)(?!'s)") {
            days += Days.Once(today)
            parts += part(it[1])
        }
    }

    private fun day(text: String): Int = if (English.isNumber(text)) number(text) else ordinal(text)

    private fun clock() {
        val half = "(?: ?([ap])\\.? ?m\\.?)"
        val oClock = "(?: ?o'? ?clock)"
        val hour = "(?:\\d{1,2}|$HOUR_WORD)"
        val time = "(?:\\d{1,2}[:.]\\d{2}|$HOUR_WORD $MINUTE_WORD|$hour)"
        val lead = "(?:(?:at|around|about|by|from|until|before|after|for) )?(?:exactly |about |around |approximately |roughly )?"

        // Rings at the beginning.
        collect("(?:from |between )($time)$oClock?$half?$oClock? ?(?:to|until|till|and|-|–) ?($time)$oClock?$half?") { (_, from, own, to, last) ->
            listOf(begin(from, own, to, last))
        }
        collect("($time)$half ?(?:to|until|till|-|–) ?$time$oClock?$half?") { (_, from, own) -> listOf(clockTime(from, own)) }
        // "2-4 pm"
        collect("($time) ?[-–] ?($time)$oClock?$half") { (_, from, to, last) -> listOf(begin(from, "", to, last)) }

        // "half past seven", "quarter to nine", "at ten to eight"
        fun relative(groups: List<String>): List<List<Int>?> {
            val (_, by, way, to, meridiem) = groups
            val minutes = if (by == "half") 30 else if (by.endsWith("quarter")) 15 else number(by)
            return listOf(clockTime(to, meridiem, if (way in setOf("past", "passed", "after")) minutes else -minutes))
        }
        collect("$lead(half) (past|passed) ($hour)$oClock?$half?", ::relative)
        collect("$lead((?:a |the )?quarter) (past|passed|after|to|before|till|til) ($hour)$oClock?$half?", ::relative)
        collect("$lead($NUMBER)(?: minutes?)? (past|passed) ($hour)$oClock?$half?", ::relative)
        collect("(?:at|around|about|by|from|until|before|after) ($NUMBER)(?: minutes?)? (after|to|before|till|til) ($hour)$oClock?$half?", ::relative)
        // "ten to eight pm" may also last from ten to eight.
        collect("$time (?:to|till|until|-|–) $time(?:$half|$oClock)") { listOf(null) }

        // Half past seven in Britain, but it sounds like half past six to a German.
        fun half(hour: String, meridiem: String) = listOf(
            clockTime(hour, meridiem, 30)?.let { british -> (british + british.map { Math.floorMod(it - 60, MIDNIGHT) }).sorted() },
        )
        collect("(?:at|around|about|by|until|before|after) half ($hour)$oClock?$half?") { half(it[1], it[2]) }
        collect("half ($hour)$oClock?$half") { half(it[1], it[2]) }

        collect("$lead(?:12 |twelve )?(?:noon|midday)") {
            noon = true
            listOf(listOf(12 * 60))
        }
        collect("$lead(?:12 |twelve )?midnight") { listOf(listOf(MIDNIGHT)) }
        collect("(?:at )?([01]\\d|2[0-3])([0-5]\\d) ?(?:hours|hrs)") { listOf(listOf(it[1].toInt() * 60 + it[2].toInt())) }

        // "3, 5 and 7 pm", "at 9 and 15:30", "at seven thirty"
        // Not a number alone before a day: "take 2 tomorrow morning".
        val clear = "(?:$time$oClock?$half|$time$oClock|\\d{1,2}[:.]\\d{2}|$hour(?= (?:in the |at night)))"
        val any = "(?:$clear|$time)"
        val and = "(?:,? and |, ?| & )(?:at )?"
        val item = Regex("$START($time)$oClock?$half?$oClock?$END")
        fun items(text: String) = item.findAll(text).map { clockTime(it.groupValues[1], it.groupValues[2]) }.toList()
        val notATime = "(?! ?(?:days?|weeks?|hours?|minutes?|percent|%|dollars?|euros?|pounds?|degrees|people)$END)"
        collect("at (?:exactly |about |around |approximately |roughly )?($any(?:$and$any){0,$MOST})$notATime") { items(it[1]) }
        collect("$lead((?:$any$and){0,$MOST}$clear)") { items(it[1]) }

        // What is left of "quarter past" makes the hour behind it wrong.
        if (has("(?:half|quarter) (?:past|passed|to)")) timeUnclear = true
        connect("and|&")
    }

    /** "from 2 to 4 pm" begins at two in the afternoon, but "from 9 to 5 pm" says nothing about nine. */
    private fun begin(from: String, own: String, to: String, last: String): List<Int>? {
        if (own.isNotEmpty() || last.isEmpty()) return clockTime(from, own)
        val start = clockTime(from, last) ?: return clockTime(from, own)
        val end = clockTime(to, last) ?: return null
        if (start.single() < end.single()) return start
        am = false
        pm = false
        return clockTime(from, own)
    }

    private fun clockTime(text: String, meridiem: String, shift: Int? = null): List<Int>? {
        val digits = Regex("(\\d{1,2})(?:[:.](\\d{2}))?").matchEntire(text)
        val hour = if (digits != null) digits.groupValues[1].toInt() else number(text.substringBefore(' '))
        val minute =
            if (digits != null) digits.groupValues[2].toIntOrNull() ?: 0
            else text.substringAfter(' ', "").takeIf(String::isNotEmpty)?.let(::number) ?: 0
        if (hour !in 0..24 || minute !in 0..59 || shift != null && shift !in -59..59) return null
        val minutes = hour * 60 + minute + (shift ?: 0)
        when (meridiem) {
            "a" -> {
                if (hour !in 1..12 || hour == 12 && minutes < 12 * 60) return null
                am = true
                // At the beginning of a day or at its end: like midnight.
                if (minutes == 12 * 60) return listOf(MIDNIGHT)
                return listOf(minutes % (12 * 60))
            }
            "p" -> {
                if (hour == 0 || hour == 24) return null
                pm = true
                if (minutes in 12 * 60 until 13 * 60) noon = true
                return listOf(if (hour >= 12) minutes else minutes + 12 * 60)
            }
        }
        return if (minutes in 0..MIDNIGHT) meanings(minutes, spoken = shift != null) else null
    }

    private fun partsOfDay() {
        take("(?:early |late )?(?:in the |at |during the |(?<=$BLOT ?))(?:early |late )?($PART)") { parts += part(it[1]) }
    }

    private companion object {
        /** In one list; more of them are not said, and too many are too much for the patterns. */
        const val MOST = 20
    }
}
