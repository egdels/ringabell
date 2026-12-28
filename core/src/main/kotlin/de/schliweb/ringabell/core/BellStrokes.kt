// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** No more of a recording between the strokes: the bell is what wakes. */
private const val LONGEST_VOICE = 20

/**
 * What rings, to be repeated: the two strokes of the bell and, if [recording] can be heard, what was
 * said, without the silence around it, as loud as speech. Only its [pieces], in seconds, if they are known.
 */
fun ringing(rate: Int, recording: java.io.File?, pieces: List<ClosedFloatingPointRange<Double>>? = null): ShortArray {
    val bell = bellStrokes(rate)
    val (from, voice) = recording?.let { voice(it, pieces) } ?: return bell
    // In the bell's rate, with a straight line from each sample to the next.
    val said = ShortArray((voice.size.toLong() * rate / from).toInt()) {
        val at = it.toDouble() * from / rate
        val a = voice[at.toInt()]
        val b = voice[minOf(at.toInt() + 1, voice.size - 1)]
        (a + (b - a) * (at - at.toInt())).toInt().toShort()
    }
    return bell + said + ShortArray(rate * 7 / 10)
}

/**
 * What was said in [recording], at its own rate: without the silence around it, as loud as speech,
 * and only its [pieces], in seconds, if they are given. Null if nothing can be heard.
 */
fun voice(recording: java.io.File, pieces: List<ClosedFloatingPointRange<Double>>? = null): Pair<Int, ShortArray>? {
    val (rate, samples) = WavFile.read(recording) ?: return null
    val voice = spoken(samples, rate).let { all -> pieces?.let { cut(all, rate, it) }?.takeIf { it.isNotEmpty() } ?: all }
    // What somebody said, from the first sound to the last.
    val step = maxOf(rate / 20, 1)
    val levels = DoubleArray(voice.size / step) { at ->
        kotlin.math.sqrt((at * step until (at + 1) * step).sumOf { voice[it].toDouble() * voice[it] } / step)
    }
    if (levels.isEmpty()) return null
    // A voice is well above the room it is in: over twice what the quiet steps have, and not
    // far under the loud ones. The room is louder here than it was, lifted with the voice.
    val sorted = levels.sorted()
    val high = sorted[(sorted.size * 9) / 10]
    val threshold = maxOf(650.0, minOf(maxOf(2 * sorted[sorted.size / 10], 0.1 * high), 0.5 * high))
    val loud = levels.indices.filter { levels[it] > threshold }
    if (loud.isEmpty()) return null
    val first = maxOf((loud.first() - 3) * step, 0)
    val last = minOf(minOf((loud.last() + 4) * step, voice.size), first + LONGEST_VOICE * rate)
    return rate to voice.copyOfRange(first, last)
}

/**
 * Looks for a cut of [recording] in which [listen] hears the title of [reminder] and nothing else:
 * the recogniser that understood the sentence is the judge of what can be understood. [listen] gets
 * the rate and the samples of one try. Null if none is heard so: then the whole sentence says it.
 */
suspend fun titleCut(
    reminder: Reminder, recording: java.io.File, listen: suspend (Int, FloatArray) -> String,
): List<ClosedFloatingPointRange<Double>>? {
    suspend fun says(pieces: List<ClosedFloatingPointRange<Double>>): Boolean {
        val (rate, voice) = voice(recording, pieces) ?: return false
        return reminder.saysTitle(listen(rate, FloatArray(voice.size) { voice[it] / 32768f }))
    }
    val first = titleCuts(reminder, recording).firstOrNull { says(it) } ?: return null
    // The judge completes a word that is cut short: "Wäsche wasch" is "Wäsche waschen" to it, and a
    // short quiet place before a last syllable looks like the end of the word. So where a piece
    // may end later, it is tried later as long as the title is still all that is heard; and if a
    // sound and another quiet place come in that stretch, that was a syllable of the word.
    val open = reminder.titlePieces().map { it.end }
    val (rate, samples) = WavFile.read(recording) ?: return first
    val edges = first.toMutableList()
    var tries = MOST_LATER
    for ((piece, between) in open.withIndex()) {
        val told = edges.getOrNull(piece)?.endInclusive ?: break
        fun ending(at: Double) = edges.toMutableList().also { it[piece] = it[piece].start..at }
        var later = told
        while (tries > 0 && later + LATER <= between.endInclusive + 1e-9) {
            tries--
            if (says(ending(later + LATER))) later += LATER else break
        }
        if (piece == edges.size - 1) {
            // Nothing comes after the last piece: as much of its last word as is still the title, to
            // the fiftieth of a second. What follows it fades away with it and is not heard as a word.
            if (tries > 0 && later + LATER / 2 <= between.endInclusive + 1e-9) {
                tries--
                if (says(ending(later + LATER / 2))) later += LATER / 2
            }
            edges[piece] = edges[piece].start..later
            continue
        }
        if (later < told + LATER - 1e-9) continue
        val quiet = quietest(samples, rate, told + LATER, later)
        val sound = generateSequence(told) { it + 0.01 }.takeWhile { it <= quiet }.maxOf { level(samples, rate, it) }
        if (sound - level(samples, rate, quiet) >= SYLLABLE) edges[piece] = edges[piece].start..quiet
    }
    return edges
}

/** In seconds: how much later an end is tried each time; as many tries for it in all. */
private const val LATER = 0.04
private const val MOST_LATER = 6

/** So much louder than the quiet place after it, in tenths of a bel, is a sound that is a syllable. */
private const val SYLLABLE = 0.4

/** How loud a fiftieth of a second of [samples] around [at] is, as the logarithm of its energy. */
private fun level(samples: FloatArray, rate: Int, at: Double): Double {
    val window = maxOf(rate / 50, 1)
    val first = ((at * rate).toInt() - window / 2).coerceIn(0, maxOf(samples.size - window, 0))
    var sum = 1e-9
    for (i in first until minOf(first + window, samples.size)) sum += samples[i].toDouble() * samples[i]
    return kotlin.math.log10(sum)
}

/** [titleCut] for a [listen] that does not wait for anything. */
fun titleCutNow(
    reminder: Reminder, recording: java.io.File, listen: (Int, FloatArray) -> String,
): List<ClosedFloatingPointRange<Double>>? {
    var result: Result<List<ClosedFloatingPointRange<Double>>?>? = null
    val search: suspend () -> List<ClosedFloatingPointRange<Double>>? = { titleCut(reminder, recording) { rate, samples -> listen(rate, samples) } }
    search.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
    return checkNotNull(result) { "the search waited" }.getOrThrow()
}

/** The time, in seconds, of the quietest fiftieth of a second of [samples] between [from] and [until]. */
private fun quietest(samples: FloatArray, rate: Int, from: Double, until: Double): Double {
    val window = maxOf(rate / 50, 1)
    var best = from
    var least = Double.MAX_VALUE
    var at = from
    while (at <= until + 1e-9) {
        val first = ((at * rate).toInt() - window / 2).coerceIn(0, maxOf(samples.size - window, 0))
        var sum = 0.0
        for (i in first until minOf(first + window, samples.size)) sum += samples[i].toDouble() * samples[i]
        if (sum < least) {
            least = sum
            best = at
        }
        at += 0.01
    }
    return best
}

/** Every try is a second of work for the recogniser. */
private const val MOST_CUTS = 10

/** Where to cut if the times that the recogniser told are right, or nearly: the likeliest first. */
private val STARTS = listOf(-0.06, -0.12, 0.0, -0.18)
private val ENDS = listOf(0.0, -0.04, -0.08, 0.04)

/** As many places for one edge, and so far apart in seconds, that they are not the same to the ear. */
private const val PLACES = 4
private const val APART = 0.04

/**
 * Ways to cut the title of [reminder] out of [recording], the pieces in seconds, the best first.
 * The judge of them is strict about a word too many and lenient about a word that is cut short,
 * which it completes by itself: "Wäsche wasch" is "Wäsche waschen" to it. So the first is the one
 * that cuts at the quietest place close to where the recogniser told the words: a cut through a
 * sound leaves a rest of the word beside it, which is heard as a hiccup, and the quietest place a
 * little further away may be inside a word. Then in turn those that cut where it is quietest at all
 * and those that cut where the words were told.
 */
fun titleCuts(reminder: Reminder, recording: java.io.File): List<List<ClosedFloatingPointRange<Double>>> {
    val pieces = reminder.titlePieces().takeIf { it.isNotEmpty() } ?: return emptyList()
    val (rate, samples) = WavFile.read(recording) ?: return emptyList()
    val window = maxOf(rate / 50, 1)
    // How loud it is around a time, and 0 for a time that is sure.
    fun places(between: ClosedFloatingPointRange<Double>): List<Pair<Double, Double>> {
        if (between.start >= between.endInclusive) return listOf(between.start to 0.0)
        val all = generateSequence(between.start) { it + 0.01 }.takeWhile { it <= between.endInclusive + 1e-9 }.map { at ->
            val first = ((at * rate).toInt() - window / 2).coerceIn(0, maxOf(samples.size - window, 0))
            var sum = 1e-9
            for (i in first until minOf(first + window, samples.size)) sum += samples[i].toDouble() * samples[i]
            at to kotlin.math.log10(sum)
        }.sortedBy { it.second }.toList()
        val kept = mutableListOf<Pair<Double, Double>>()
        for (place in all) if (kept.size < PLACES && kept.none { kotlin.math.abs(it.first - place.first) < APART }) kept += place
        // Against the quietest: an edge that is sure does not count, and neither does one that is as good as it gets.
        return kept.map { it.first to it.second - kept.first().second }
    }
    // All ways to choose one place for each edge, the lowest sum first.
    fun ways(edges: List<List<Pair<Double, Double>>>): List<List<ClosedFloatingPointRange<Double>>> {
        var choices = listOf(emptyList<Pair<Double, Double>>())
        for (edge in edges) choices = choices.flatMap { chosen -> edge.map { chosen + it } }
        return choices.sortedBy { chosen -> chosen.sumOf { it.second } }
            .map { chosen -> pieces.indices.map { chosen[2 * it].first..chosen[2 * it + 1].first } }
            .filter { cut -> cut.all { it.endInclusive - it.start > 0.1 } }
    }
    fun told(between: ClosedFloatingPointRange<Double>, at: Double, steps: List<Double>) =
        if (between.start >= between.endInclusive) listOf(between.start to 0.0)
        else steps.mapIndexed { rank, step -> (at + step).coerceIn(between) to rank.toDouble() }.distinctBy { it.first }
    val quiet = ways(pieces.flatMap { listOf(places(it.start), places(it.end)) })
    val known = ways(pieces.flatMap { listOf(told(it.start, it.from, STARTS), told(it.end, it.until, ENDS)) })
    val near = pieces.map { quietest(samples, rate, it.startNear.start, it.startNear.endInclusive)..quietest(samples, rate, it.endNear.start, it.endNear.endInclusive) }
        .takeIf { cut -> cut.all { it.endInclusive - it.start > 0.1 } }
    return (listOfNotNull(near) + (0 until maxOf(quiet.size, known.size)).flatMap { listOfNotNull(quiet.getOrNull(it), known.getOrNull(it)) })
        .distinct().take(MOST_CUTS)
}

/**
 * Only [pieces] of [voice], in seconds, one after the other. The first fades in and the last out, so
 * that nothing clicks; between two the one runs into the other without a pause, as words do when
 * they are spoken: a silence there, or a hard edge, is heard as a hiccup.
 */
private fun cut(voice: ShortArray, rate: Int, pieces: List<ClosedFloatingPointRange<Double>>): ShortArray {
    val fade = rate / 50
    val over = rate * 7 / 100
    // Where the last piece ends in the middle of speech, a hard end sounds cut off: it goes on a
    // little and fades away, as a voice does.
    val away = rate * 6 / 100
    val parts = pieces.mapIndexedNotNull { number, piece ->
        // A little more of each where they meet: that is where they run into each other.
        val first = ((piece.start * rate).toInt() - if (number > 0) over / 3 else 0).coerceIn(0, voice.size)
        val last = ((piece.endInclusive * rate).toInt() + if (number < pieces.size - 1) over / 3 else away * 2 / 3).coerceIn(first, voice.size)
        voice.copyOfRange(first, last).takeIf { it.isNotEmpty() }
    }
    if (parts.isEmpty()) return ShortArray(0)
    var out = FloatArray(0)
    for (part in parts) {
        val meet = if (out.isEmpty()) 0 else minOf(over, out.size, part.size)
        val joined = FloatArray(out.size + part.size - meet)
        out.copyInto(joined)
        for (i in part.indices) {
            val at = out.size - meet + i
            if (i < meet) {
                val turn = (i + 1).toFloat() / (meet + 1)
                joined[at] = joined[at] * (1 - turn) + part[i] * turn
            } else {
                joined[at] = part[i].toFloat()
            }
        }
        out = joined
    }
    return ShortArray(out.size) {
        val edge = minOf(minOf(it, fade) / fade.toFloat(), minOf(out.size - 1 - it, away) / away.toFloat())
        (out[it] * edge).toInt().toShort()
    }
}

/** Two strokes of a bell and a pause, three seconds of 16-bit mono, to be repeated. */
fun bellStrokes(rate: Int): ShortArray {
    // Partials of a small bell: relative pitch, loudness, how fast it fades.
    val partials = listOf(
        Triple(1.0, 0.45, 2.5), Triple(2.0, 0.3, 3.5), Triple(2.4, 0.2, 4.5), Triple(3.0, 0.15, 5.5),
        Triple(4.5, 0.1, 8.0),
    )
    val sound = DoubleArray(rate * 3)
    for ((start, pitch) in listOf(0.0 to 880.0, 0.8 to 698.5)) {
        val first = (start * rate).toInt()
        for (i in first until sound.size) {
            val t = (i - first) / rate.toDouble()
            // Silent at the end, or the loop clicks.
            val end = minOf(1.0, (sound.size - i) / (0.2 * rate))
            for ((relative, loud, fade) in partials) {
                sound[i] += end * loud * exp(-fade * t) * sin(2 * PI * pitch * relative * t)
            }
        }
    }
    val peak = sound.maxOf { abs(it) }
    return ShortArray(sound.size) { (sound[it] / peak * 0.95 * Short.MAX_VALUE).toInt().toShort() }
}
