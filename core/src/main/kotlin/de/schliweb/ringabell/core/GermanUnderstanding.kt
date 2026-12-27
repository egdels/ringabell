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
    override val article = Regex("^(?:an|den|die|das|der|dem)(?=[ -])", RegexOption.IGNORE_CASE)
    override val trailing = Regex("(?:^| )(?:und|am|um|bitte|immer)$", RegexOption.IGNORE_CASE)

    override fun read() {
        durations()
        repeats()
        dates()
        clock()
        partsOfDay()
        // "jeden" with something unknown, "zweimal die Woche": once would be wrong.
        val often = "(?:$NUMBER ?mal|mehrmals) (?:am|im|pro|die|in der|jede[nrs]?) (?:tag|woche|monat|jahr)"
        if (days.isEmpty() && (has("jede[nrsm]?") || has("(?:monatlich|wöchentlich|jährlich)") || has(often))) dayUnclear = true
    }

    // "in zwanzig Minuten", "in anderthalb Stunden", "in drei Tagen"
    private fun durations() {
        val amount = "(\\d{1,3},5|(?:ein|zwei|drei|vier)einhalb|anderthalb|(?:einer )?(?:halben|dreiviertel|viertel)|$NUMBER)"
        val unit = "(minuten?|stunden?|viertelstunde|dreiviertelstunde|tag(?:en)?|wochen?|monat(?:en)?|jahr(?:en)?)"
        // "in zwei Stunden dreißig Minuten"; with days it would be a count: "in zwei Tagen zehn Minuten Yoga"
        take("in (?:etwa |ungefähr |circa )?$amount ?stunden? ($NUMBER) minuten?") { (_, amountText, more) ->
            val value = amount(amountText)
            if (exact != null || value <= 0) timeUnclear = true
            else exact = now.plusSeconds(((value * 60 + number(more)) * 60).toLong())
        }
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
        // Over: any day to come would be wrong.
        take("(?:am |an |im |in der )?(?:letzte[nrsm]?|vergangene[nrsm]?|vorige[nrsm]?) (?:$WEEKDAY|woche|monat|jahr|nacht)") { dayUnclear = true }
        take("(?:vor)?gestern") { dayUnclear = true }

        // Not supported: better a question than a wrong day.
        take("(?:am |jeden |an jedem )?(?:$ORDINAL|letzten) $WEEKDAY (?:im|des|jeden) monats?") { dayUnclear = true }
        if (has("im monat") || has("(?:nächsten|kommenden) monat")) dayUnclear = true
        if (has("alle $NUMBER (?:stunden|minuten)") || has("stündlich")) timeUnclear = true

        take("(?:jeden monat|monatlich) am ($ORDINAL)") { addMonthly(ordinal(it[1])) }
        take("(?:an )?jeden ($ORDINAL) (?:des monats|im monat)") { addMonthly(ordinal(it[1])) }
        take("am ($ORDINAL) (?:jeden|eines jeden) monats") { addMonthly(ordinal(it[1])) }
        take("(?:immer am|(?:an )?jede[nm]) ($ORDINAL)$ALONE") { addMonthly(ordinal(it[1])) }
        take("(?:jeden monat|monatlich)") { dayUnclear = true }

        take("(?:jeden tag|täglich|jeden?)(?= $PART$END)") { days += Days.Daily(1, today) }
        take("(?:jeden tag|täglich)") { days += Days.Daily(1, today) }
        take("(?:jeden ($ORDINAL) tag|alle ($NUMBER) tage)") {
            addEvery(if (it[1].isNotEmpty()) ordinal(it[1]) else number(it[2])) { n -> Days.Daily(n, today) }
        }
        take("(?:an )?(?:werktags|wochentags|arbeitstags|unter der woche|jeden (?:werktag|wochentag|arbeitstag)|(?:werktagen|wochentagen|arbeitstagen))") {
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
        val list = "$WEEKDAY(?:s|$PART?s?)?(?:(?:,| und|, und) (?:am |jeden )?$WEEKDAY(?:s|$PART?s?)?){0,$MOST}"
        // "Erinnerung für Sonntag" is on Sunday, but "ein Geschenk für Sonntag kaufen" may only be about it.
        take("(?:(?:neue )?erinnerung|erinner[en]? mich|termin) für(?= $WEEKDAY)") {}
        take("(?:an )?jeden (?:($ORDINAL) )?($list)") {
            partIn(it[2])
            addWeekly(weekdays(it[2]), if (it[1].isEmpty()) maxOf(weeks, 1) else ordinal(it[1]))
            weeks = 0
        }
        takeMatches("(?<!\\p{L} für )(?:am |(?<!\\p{L} )für |immer |immer am )?(${list})") {
            val text = it.groupValues[1]
            val repeated = weeks > 0 || it.value.startsWith("immer") || Regex("$WEEKDAY$PART?s$END").containsMatchIn(text)
            if (repeated) {
                partIn(text)
                addWeekly(weekdays(text), maxOf(weeks, 1))
                weeks = 0
            } else {
                singleDay(it, text)
            }
        }
        if (weeks > 0) dayUnclear = true
        Regex("$START\\p{L}+ für ($WEEKDAY)$END").find(rest)?.let {
            if (days.isEmpty() && !dayUnclear) offer(listOf(coming(weekdays(it.groupValues[1]).single())))
        }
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
            // Very soon, or in the week after that: people mean both.
            Regex("nächste[nr]?$").containsMatchIn(before) && (date.monday() == today.monday() || date == today.plusDays(1)) ->
                offer(listOf(date, date.plusWeeks(1)))
            Regex("(?:nächste|kommende)[nr]?$").containsMatchIn(before) -> days += Days.Once(date)
            // Said on that very day.
            day == today.dayOfWeek -> if (Regex("^heute|heute$").containsMatchIn(before)) days += Days.Once(today) else offer(listOf(today, date))
            else -> days += Days.Once(date)
        }
    }

    private fun dates() {
        val hadWeekday = days.isNotEmpty() || dayUnclear
        val week = "(?:nächste[nr]?|kommende[nr]?|diese[r]?|übernächste[nr]?) woche"
        if (!hadWeekday && has(week)) dayUnclear = true
        take("(?:am |in der )?(?:nächste|kommende|diese|übernächste)[nrs]? ?(?:woche)?(?= ?$BLOT)") {}
        take("(?:in der |anfang |mitte |ende )?$week") {}
        take("(?:am |zum |bis )?(?:anfang|mitte|ende) (?:des |der |dieses |dieser |nächsten |kommenden )?(?:monats|woche|jahres)") { dayUnclear = true }
        take("(?:im )?(?:nächste[sn]|kommende[sn]) (?:jahr|monat)") { dayUnclear = true }

        val yearly = has("(?:jedes jahr|jährlich)")
        take("(?:jedes jahr|jährlich)") {}
        val lead = "(?:am |den |der |dem |zum |vom )*"
        take("$lead($ORDINAL) ($MONTH)(?: (\\d{4}))?") { addDate(ordinal(it[1]), month(it[2]), it[3], yearly) }
        // "am zwölften fünften"
        take("$lead($ORDINAL) ($ORDINAL_WORD)(?: (\\d{4}))?") {
            if (ordinal(it[2]) <= 12) addDate(ordinal(it[1]), ordinal(it[2]), it[3], yearly) else dayUnclear = true
        }
        take("$lead(\\d{1,2})\\. ?(\\d{1,2})\\.(\\d{4}|\\d{2})?(?! ?uhr)") {
            addDate(it[1].toInt(), it[2].toInt(), it[3], yearly)
        }
        take("(?:am |den )(\\d{1,2})\\.(\\d{1,2})(?! ?uhr)") { addDate(it[1].toInt(), it[2].toInt(), "", yearly) }
        take("am (\\d{1,2}\\.)") { addDayOfMonth(ordinal(it[1])) }
        take("am ($ORDINAL_WORD)$ALONE") { addDayOfMonth(ordinal(it[1])) }
        // "am ersten Weihnachtstag", "am dritten Advent": hardly the day of the month.
        Regex("${START}am ($ORDINAL_WORD)$END").find(rest)?.let {
            if (days.isEmpty() && !dayUnclear) offer(listOfNotNull(dayOfMonth(ordinal(it.groupValues[1]))))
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
        val before = "(?:$single(?:,| und|, und) (?:um )?){0,$MOST}"
        fun all(text: String) = Regex("$START$single").findAll(text).map { time -> time.value }.toList()
        collect("(?:von )?($single)(?: uhr)? bis $single uhr") { listOf(clockTime(it[1])) }
        // "8.30 Uhr zwei Tabletten": the minutes are said already.
        collect("$lead($before$NUMBER[:.]\\d{2}) uhr") { all(it[1]).map(::clockTime) }

        // A number behind the hour: its minutes ("14 Uhr 30."), a count ("20 Uhr eine Tablette", "15 Uhr 20 Euro"),
        // or nobody can tell ("15 Uhr 20 Liegestütze").
        val unit = "(?:minuten?|stunden?|sekunden?|tagen?|wochen?|monaten?|jahren?|euro|cent|prozent|grad|kilo|gramm|liter|meter|kilometer|stück|mal)$END"
        val small = "(?:und|oder|sowie|mit|für|zum|zur|bei|beim|an|am|im|in|auf|aus|von|vom|nach|zu|den|die|das|der|dem|des|bitte|noch|nicht|" +
            "wieder|früh|frühs|morgens|vormittags|mittags|nachmittags|abends|nachts)$END"
        val noCount = "$END(?! uhr$END)(?! $unit)"
        val noWord = "(?! (?!$small)[\\p{L}\\d])"
        fun withMinutes(match: MatchResult): List<List<Int>?> {
            val spoken = all(match.groupValues[1])
            val first = spoken.dropLast(1).map(::clockTime)
            val hour = number(spoken.last())
            val whole = clockTime(hour, 0)
            val said = match.groupValues[2]
            val maybe = match.groups[3]
            val more = if (maybe != null && counted == null) clockTime(hour, number(maybe.value)) else null
            return when {
                said.isNotEmpty() -> first + listOf(clockTime(hour, number(said)))
                whole == null || more == null || number(maybe!!.value) == 0 -> first + listOf(whole)
                else -> {
                    counted = maybe.range to number(maybe.value)
                    first + listOf((whole + more).sorted())
                }
            }
        }
        collectMatches(
            "$lead($before$NUMBER) uhr(?: (\\d{2}|$MINUTE_WORD)$noCount$noWord)?(?:(?= (\\d{2}|$ROUND_WORD)$noCount))?", ::withMinutes,
        )
        collect("$lead(\\d{1,2}:\\d{2})") { listOf(clockTime(it[1])) }
        collect("(?:um |gegen |ab )(\\d{1,2}\\.\\d{2})(?![.\\d])") { listOf(clockTime(it[1])) }
        collect("(?:um )?mitternacht") { listOf(listOf(MIDNIGHT)) }
        // "um acht dreißig"
        collectMatches(
            "(?:um |gegen )($NUMBER)(?! $unit)(?: (\\d{2}|$TENS_WORD)$noCount$noWord)?(?:(?= (\\d{2}|$TENS_WORD)$noCount))?", ::withMinutes,
        )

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
        /** Behind a day of the month: nothing, or what was understood or will be. */
        const val ALONE = "(?= ?(?:$|[,.$BLOT]|um |gegen |ab |bis ))"

        /** In one list; more of them are not said, and too many are too much for the patterns. */
        const val MOST = 20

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
