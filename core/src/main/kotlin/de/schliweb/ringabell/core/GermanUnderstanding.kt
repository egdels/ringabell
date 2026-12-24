// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

internal class GermanUnderstanding(sentence: String, now: LocalDateTime) : Understanding(unglue(sentence.replace(Regex("\\s+"), " ")), now) {
    override val leading = Regex(
        "^(?:(?:bitte )?erinner[en]? mich|(?:neue )?erinnerung|bitte|daran|dass|an|am|um|und|den|die|das|der|dem)(?=[ ,.:]|$)",
        RegexOption.IGNORE_CASE,
    )
    override val trailing = Regex("(?:^| )(?:und|am|um|bitte|immer)$", RegexOption.IGNORE_CASE)

    override fun read() {
        durations()
        repeats()
        dates()
        clock()
        partsOfDay()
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

        take("(?:jeden monat|monatlich) am ($ORDINAL)") { addMonthly(ordinal(it[1])) }
        take("(?:an )?jeden ($ORDINAL) (?:des monats|im monat)") { addMonthly(ordinal(it[1])) }
        take("am ($ORDINAL) (?:jeden|eines jeden) monats") { addMonthly(ordinal(it[1])) }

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
            offer(WEEKEND.map(::coming))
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

    private fun partIn(text: String) =
        Regex("$WEEKDAY($PART)").findAll(text).forEach { parts += part(it.groupValues[1]) }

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
                offer(listOf(date, date.plusWeeks(1)))
            Regex("(?:nächste|kommende)[nr]?$").containsMatchIn(before) -> days += Days.Once(date)
            // Said on that very day.
            day == today.dayOfWeek -> if (Regex("^heute|heute$").containsMatchIn(before)) days += Days.Once(today) else offer(listOf(today, date))
            else -> days += Days.Once(date)
        }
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
            addDayOfMonth(ordinal(it[1]))
        }
        if (yearly && days.none { it is Days.Yearly }) dayUnclear = true

        // The day of it was misheard: any other day would be wrong.
        if (days.isEmpty() && has(MONTH)) dayUnclear = true

        // "morgen" is tomorrow, except in "heute Morgen", "am Morgen", "Freitag Morgen", "jeden Morgen".
        take("am morgen") { parts += Part.MORNING }
        take("übermorgen") { days += Days.Once(today.plusDays(2)) }
        take("heute") { days += Days.Once(today) }
        take("(?<=$BLOT )morgen") { parts += Part.MORNING }
        take("morgen") { days += Days.Once(today.plusDays(1)) }
    }

    private fun clock() {
        val lead = "(?:so |ab |punkt |genau )?(?:um |gegen |ab |bis |von )?(?:punkt |genau |circa |etwa )?"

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
            else spoken.dropLast(1).map(::clockTime) + clockTime(number(spoken.last().substringBefore(':')), minutes)
        }
        collect("$lead(\\d{1,2}:\\d{2})") { listOf(clockTime(it[1])) }
        collect("(?:um )?mitternacht") { listOf(listOf(MIDNIGHT)) }
        collect("(?:um |gegen )($NUMBER)(?! (?:tage|wochen|stunden|minuten|euro|prozent)$END)") {
            listOf(clockTime(number(it[1]), 0))
        }

        connect("und|sowie")
    }

    private fun shift(by: String, way: String): Int =
        (if (by == "viertel") 15 else number(by)) * (if (way == "vor") -1 else 1)

    private fun clockTime(text: String): List<Int>? {
        val pieces = text.split(':', '.')
        return clockTime(number(pieces[0]), pieces.getOrNull(1)?.toInt() ?: 0)
    }

    /** [shift] only with "vor", "nach" and "halb": those never mean the hour from midnight on alone. */
    private fun clockTime(hour: Int, minute: Int, shift: Int? = null): List<Int>? {
        val minutes = hour * 60 + minute + (shift ?: 0)
        if (hour !in 0..24 || minute !in 0..59 || minutes !in 0..MIDNIGHT) return null
        return meanings(minutes, spoken = shift != null)
    }

    private fun partsOfDay() {
        take("(früh|frühs|morgens|vormittags|mittags|nachmittags|abends|nachts)") { parts += part(it[1]) }
        take("(?:am |in der |gegen |(?<=$BLOT ))($PART)") { parts += part(it[1]) }
    }

    private companion object {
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
