// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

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
