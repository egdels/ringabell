// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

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
fun titleCut(
    reminder: Reminder, recording: java.io.File, listen: (Int, FloatArray) -> String,
): List<ClosedFloatingPointRange<Double>>? {
    for (pieces in reminder.titleCuts()) {
        val (rate, voice) = voice(recording, pieces) ?: continue
        if (reminder.saysTitle(listen(rate, FloatArray(voice.size) { voice[it] / 32768f }))) return pieces
    }
    return null
}

/** Only [pieces] of [voice], in seconds, one after the other; each fades in and out, so that nothing clicks. */
private fun cut(voice: ShortArray, rate: Int, pieces: List<ClosedFloatingPointRange<Double>>): ShortArray {
    val fade = rate / 50
    val gap = ShortArray(rate / 8)
    var out = ShortArray(0)
    for (piece in pieces) {
        val first = (piece.start * rate).toInt().coerceIn(0, voice.size)
        val last = (piece.endInclusive * rate).toInt().coerceIn(first, voice.size)
        val part = ShortArray(last - first) {
            val edge = minOf(it, last - first - 1 - it, fade) / fade.toDouble()
            (voice[first + it] * edge).toInt().toShort()
        }
        if (part.isNotEmpty()) out = (if (out.isEmpty()) part else out + gap + part)
    }
    return out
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
