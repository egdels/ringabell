// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/** One thing not to forget, from the spoken sentence until it is done. */
@Serializable
data class Reminder(
    /** On this device only. */
    val id: Int = 0,
    /** As recognised; empty if nothing was understood. */
    val sentence: String,
    @Serializable(DateTimeText::class) val said: LocalDateTime,
    /** File name of the recording, on this device only. */
    val recording: String? = null,
    /** When each word of the [sentence] is said in the [recording], as [Transcript.times] has it; on this device only. */
    val heard: String? = null,
    val title: String = "",
    /** Null: there are still questions to answer. */
    @Serializable(ScheduleText::class) val schedule: Schedule? = null,
    /** What it rings for next, or is ringing for now. */
    @Serializable(DateTimeText::class) val due: LocalDateTime? = null,
    /** Put off until then. An instant, so that no change of the clocks stretches it. */
    @Serializable(InstantText::class) val later: Instant? = null,
    /** It rang on this device, and nobody has answered yet. */
    val waiting: Boolean = false,
    /** While [waiting]: when this device rings again. */
    @Serializable(InstantText::class) val again: Instant? = null,
    @Serializable(DateTimeText::class) val done: LocalDateTime? = null,
    /** The same on all devices. */
    val uid: String = "",
    /** When somebody last gave it its title. */
    @Serializable(InstantText::class) val named: Instant = Instant.EPOCH,
    /** When somebody last said when it rings. */
    @Serializable(InstantText::class) val edited: Instant = Instant.EPOCH,
    /** When somebody last answered it. */
    @Serializable(InstantText::class) val answered: Instant = Instant.EPOCH,
    /** Kept as a mark, or another device would bring it back. */
    val removed: Boolean = false,
    /** Of the [sentence], for a device that speaks another one. A text, so that a newer RingABell may know more. */
    val language: String = Language.GERMAN.code,
) {
    /** The [sentence], with questions where it is not clear. */
    fun understood(): Draft = understand(sentence, said, Language.of(language))

    fun planned(title: String, schedule: Schedule, now: Instant) = copy(
        title = title, schedule = schedule, due = schedule.next(said),
        later = null, waiting = false, again = null, done = null, edited = after(edited, now), named = after(named, now),
    )

    /** Changed by hand. Only another time starts it anew, and then from now on. */
    fun corrected(title: String, schedule: Schedule, now: Instant, zone: ZoneId): Reminder {
        val renamed = if (title == this.title) this else copy(title = title, named = after(named, now))
        if (schedule == this.schedule) return renamed
        return renamed.copy(
            schedule = schedule, due = schedule.next(LocalDateTime.ofInstant(now, zone)),
            later = null, waiting = false, again = null, done = null, edited = after(edited, now),
        )
    }

    /** Typed in place of what was heard: the recording does not say it. */
    fun said(sentence: String, language: Language, now: Instant) =
        copy(sentence = sentence, language = language.code, heard = null, edited = after(edited, now))

    /**
     * The pieces of the [recording] that say the [title], in seconds, with a little air around them.
     * Null if nobody knows, or if it would not sound like speech: then the whole recording says it.
     */
    fun titleSaid(): List<ClosedFloatingPointRange<Double>>? {
        val times = heard?.split(' ')?.map { word ->
            val (start, end) = word.split('-').map { it.toDoubleOrNull() ?: return null }.takeIf { it.size == 2 } ?: return null
            start..end
        } ?: return null
        val draft = understood()
        val minutes = draft.minutes
        val words = (if (minutes != null && minutes.title == title) minutes.words else draft.words) ?: return null
        if (words.isEmpty() || words.any { it !in times.indices }) return null
        val pieces = mutableListOf<ClosedFloatingPointRange<Double>>()
        for (word in words) {
            // A word is told from its first sound to its last syllable: it is over where the next one begins,
            // and the last one a little after it was told.
            val over = times[word].endInclusive + AFTER
            val piece = maxOf(times[word].start - BEFORE, 0.0)..minOf(times.getOrNull(word + 1)?.start ?: over, over)
            val last = pieces.lastOrNull()
            // Words that follow each other are one piece, with what is between them.
            if (last != null && piece.start <= last.endInclusive + 0.3) pieces[pieces.size - 1] = last.start..maxOf(last.endInclusive, piece.endInclusive)
            else pieces += piece
        }
        // Two pieces put together sound like a tape that was cut, and a single short word like a cough:
        // then the whole sentence says it better.
        return pieces.singleOrNull()?.takeIf { it.endInclusive - it.start >= SHORTEST }?.let(::listOf)
    }

    /** When to ring next; null if it is done or not planned yet. */
    fun wake(now: Instant, zone: ZoneId): Instant? = when {
        removed || done != null || due == null -> null
        // The clock was set back: do not wait for it to catch up.
        waiting -> minOf(again ?: now, now + AGAIN)
        else -> later ?: due.atZone(zone).toInstant()
    }

    fun rang(now: Instant) = copy(waiting = true, again = now + AGAIN)

    /**
     * Whether an answer to the ringing for [of] still has anything to answer. Not after an answer here
     * or on another device: a second "done" would take the next time with it.
     */
    private fun open(of: LocalDateTime?) = !removed && done == null && due == of

    /** [of]: the [due] that the one who answers has seen. */
    fun putOff(now: Instant, delay: Duration, of: LocalDateTime?): Reminder =
        if (!open(of)) this else copy(waiting = false, again = null, later = now + delay, answered = after(answered, now))

    /** Done for this time; what passed meanwhile is done with it. [of]: the [due] that the one who answers has seen. */
    fun finished(now: Instant, zone: ZoneId, of: LocalDateTime?): Reminder {
        if (!open(of)) return this
        val wall = LocalDateTime.ofInstant(now, zone)
        val next = if (due == null) null else schedule?.next(maxOf(wall, due))
        return copy(
            due = next, later = null, waiting = false, again = null,
            done = if (next == null) wall else null, answered = after(answered, now),
        )
    }

    /** Nothing of what was said stays. */
    fun removed(now: Instant) =
        Reminder(id = id, sentence = "", said = said, uid = uid, edited = after(edited, now), removed = true)

    companion object {
        /** Air before a word, and how long its last syllable may go on after it was told. */
        private const val BEFORE = 0.06
        private const val AFTER = 0.45

        /** In seconds: what is shorter is not said alone. */
        private const val SHORTEST = 0.8

        /** From one ringing to the next while nobody answers. */
        val AGAIN: Duration = Duration.ofMinutes(5)

        /** Later than what it replaces, also if a clock is wrong. */
        private fun after(last: Instant, now: Instant): Instant = maxOf(now, last.plusMillis(1))
    }
}

/** The file with all reminders. */
@Serializable
data class Notebook(val version: Int = 1, val reminders: List<Reminder> = emptyList()) {
    fun encode(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }

        /** @throws IllegalArgumentException if [text] is not a notebook */
        fun decode(text: String): Notebook = JSON.decodeFromString(serializer(), text).also {
            if (it.version > 1) throw Newer("version ${it.version}")
        }
    }
}

/** Written by a newer RingABell: not damaged, but not for this one to read. */
class Newer(what: String) : IllegalArgumentException("written by a newer RingABell: $what")

internal open class TextSerializer<T>(name: String, private val parse: (String) -> T, private val print: (T) -> String) :
    KSerializer<T> {
    override val descriptor = PrimitiveSerialDescriptor("de.schliweb.ringabell.$name", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(print(value))
    override fun deserialize(decoder: Decoder): T = decoder.decodeString().let {
        try {
            parse(it)
        } catch (e: Newer) {
            throw e
        } catch (e: RuntimeException) {
            throw IllegalArgumentException("not a ${descriptor.serialName}: $it", e)
        }
    }
}

internal object DateTimeText : TextSerializer<LocalDateTime>("DateTime", LocalDateTime::parse, LocalDateTime::toString)
internal object InstantText : TextSerializer<Instant>("Instant", Instant::parse, Instant::toString)

/** "weekly 2 MONDAY,FRIDAY 2026-12-28 at 09:00,15:00" */
internal object ScheduleText : TextSerializer<Schedule>("Schedule", ::parseSchedule, ::printSchedule)

private fun printSchedule(schedule: Schedule): String {
    val days = when (val days = schedule.days) {
        is Days.Once -> "once ${days.date}"
        is Days.Daily -> "daily ${days.every} ${days.from}"
        is Days.Weekly -> "weekly ${days.every} ${days.on.sorted().joinToString(",")} ${days.from}"
        is Days.Monthly -> "monthly ${days.day}"
        is Days.Yearly -> "yearly ${days.month} ${days.day}"
    }
    return "$days at ${schedule.times.joinToString(",")}"
}

private fun parseSchedule(text: String): Schedule {
    val (daysText, times) = text.split(" at ")
    val words = daysText.split(' ')
    val days = when (words[0]) {
        "once" -> Days.Once(LocalDate.parse(words[1]))
        "daily" -> Days.Daily(words[1].toInt(), LocalDate.parse(words[2]))
        "weekly" -> Days.Weekly(
            words[2].split(',').map(DayOfWeek::valueOf).toSet(), words[1].toInt(), LocalDate.parse(words[3]),
        )
        "monthly" -> Days.Monthly(words[1].toInt())
        "yearly" -> Days.Yearly(words[1].toInt(), words[2].toInt())
        else -> throw Newer("a reminder ${words[0]}")
    }
    // What another device wrote is read by all: nothing in it may stop them.
    val fine = when (days) {
        is Days.Once -> true
        is Days.Daily -> days.every >= 1
        is Days.Weekly -> days.every >= 1 && days.on.isNotEmpty()
        is Days.Monthly -> days.day in 1..31
        is Days.Yearly -> days.month in 1..12 && days.day in 1..31
    }
    require(fine) { "no such days" }
    return Schedule(days, times.split(',').map(LocalTime::parse).also { require(it.isNotEmpty()) })
}
