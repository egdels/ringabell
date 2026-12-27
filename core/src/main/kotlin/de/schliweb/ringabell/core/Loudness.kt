// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

// A recording is as quiet as the microphone gave it: nothing lifts the level for the recogniser's
// sake. To be heard it is brought to the loudness of speech that is meant to be listened to.

/** What a recording is brought to, in LUFS: louder than music, as a voice on the radio. */
const val SPOKEN = -16.0

/** By how much at most, in dB: more would only make the noise of a silent room loud. */
const val MOST_GAIN = 36.0

/** Under this, in dB below full scale, the limiter holds what the gain lifts over it. */
private const val CEILING = -1.0

/**
 * How loud [samples] are to the ear, in LUFS, the way EBU R 128 (ITU-R BS.1770-4) measures it: through
 * the K-filter, as power over blocks of 400 ms every 100 ms, without the blocks quieter than -70 LUFS
 * and then without those more than 10 LU below the mean of the rest. Null for silence and for less
 * than 0.4 s. One channel; the measuring is from Crate, without what a music collection needs.
 */
fun loudness(samples: FloatArray, rate: Int): Double? {
    val blocks = blocks(samples, rate)
    if (blocks.isEmpty()) return null
    val threshold = lufs(blocks.average()) - 10
    return blocks.filter { lufs(it) >= threshold }.takeIf { it.isNotEmpty() }?.let { lufs(it.average()) }
}

/** The power of every block of 400 ms that is not silence. */
private fun blocks(samples: FloatArray, rate: Int): List<Double> {
    val filter = KFilter(rate.toDouble())
    val step = (rate * 0.1).roundToInt()
    if (step == 0) return emptyList()
    val steps = DoubleArray(samples.size / step) { filter.energy(samples, it * step, (it + 1) * step) }
    return (0..steps.size - 4).map { (steps[it] + steps[it + 1] + steps[it + 2] + steps[it + 3]) / (4.0 * step) }
        .filter { it > 0 && lufs(it) >= -70 }
}

/**
 * How loud the voice in [samples] is, in LUFS. Not as the standard has it: there a cough or the tap on
 * the button, far louder than a voice across the room, is all that counts, and the voice would stay as
 * quiet as it is. Here the loudest blocks are left out, and the quiet ones between the words: the
 * mean of the blocks from the fortieth to the eighty-fifth of a hundred. For an even sound it is the same.
 */
fun voiceLoudness(samples: FloatArray, rate: Int): Double? {
    val blocks = blocks(samples, rate).sorted()
    if (blocks.isEmpty()) return null
    val from = (blocks.size * 0.40).toInt()
    val until = max((blocks.size * 0.85).toInt(), from + 1)
    return lufs(blocks.subList(from, until).average())
}

private fun lufs(power: Double) = -0.691 + 10 * log10(power)

/** The factor that makes [samples] as loud as [SPOKEN]; never quieter than they are. */
fun spokenGain(samples: FloatArray, rate: Int): Float {
    val peak = samples.maxOfOrNull { abs(it) } ?: 0f
    // Nothing but the hiss of the microphone.
    if (!(peak > 0.0005f)) return 1f
    val wanted = voiceLoudness(samples, rate)?.let { SPOKEN - it }
        // Too short to measure: as far as its loudest sample allows.
        ?: (CEILING - 20 * log10(peak.toDouble()))
    return 10.0.pow(wanted.coerceIn(0.0, MOST_GAIN) / 20).toFloat()
}

/** [samples] as they are played: as loud as speech, and held under full scale where that is too much. */
fun spoken(samples: FloatArray, rate: Int): ShortArray {
    val gain = spokenGain(samples, rate)
    val limiter = PeakLimiter(rate, 1, 10.0.pow(CEILING / 20).toFloat())
    // The limiter gives back what it got a little later: the end is pushed out with silence.
    val data = FloatArray(samples.size + limiter.delay)
    for (i in samples.indices) data[i] = samples[i] * gain
    limiter.process(data, 0, data.size)
    return ShortArray(samples.size) { (data[it + limiter.delay] * Short.MAX_VALUE).roundToInt().toShort() }
}

/**
 * Keeps the sound under the ceiling by turning it down around the
 * samples that would pass it, and only there: what stays under it comes
 * out as it went in, 5 ms later. From Crate, the author's music
 * player, unchanged.
 *
 * It looks 5 ms ahead. For each frame it asks what gain would hold it at
 * the ceiling, takes the least of those over the 5 ms to come, lets that
 * rise again slowly (150 ms) and smooths the result over the same 5 ms,
 * so the gain has come down by the time the peak arrives and neither
 * jumps nor lets the peak through. All channels get the one gain.
 *
 * Made once per stream; [process] allocates nothing.
 *
 * @param ceiling full scale in the samples' own unit (1 for floats,
 *   32768 for 16-bit values held in floats).
 */
class PeakLimiter(sampleRate: Int, channels: Int, private val ceiling: Float = 1f) {
    val channels: Int = max(channels, 1)

    /** By how many frames the output lags the input. */
    val delay: Int = max(Math.round(sampleRate * LOOK_AHEAD).toInt(), 1)

    private val window = delay + 1
    private val capacity = window + 1
    private val lines = FloatArray(delay * this.channels)
    private val smoothed = FloatArray(window) { 1f }
    private val leastValue = FloatArray(capacity)
    private val leastIndex = LongArray(capacity)
    private var head = 0
    private var count = 0
    private var frame = 0L
    private var linePosition = 0
    private var smoothedPosition = 0
    private var sum = window.toDouble()
    private var held = 1f
    private val releaseFactor = exp(-1 / (sampleRate * RELEASE)).toFloat()

    /** As new: nothing of what went through before comes out. */
    fun reset() {
        lines.fill(0f)
        smoothed.fill(1f)
        head = 0
        count = 0
        frame = 0
        linePosition = 0
        smoothedPosition = 0
        sum = window.toDouble()
        held = 1f
    }

    /** In place: [frames] frames of interleaved samples from [offset] on. */
    fun process(data: FloatArray, offset: Int, frames: Int) {
        for (i in 0 until frames) {
            val at = offset + i * channels
            var peak = 0f
            for (c in 0 until channels) {
                val value = abs(data[at + c])
                // What is no number becomes silence: it would stay in
                // the sums for good.
                if (!(value <= Float.MAX_VALUE)) {
                    data[at + c] = 0f
                } else if (value > peak) {
                    peak = value
                }
            }
            val needed = if (peak > ceiling) ceiling / peak else 1f

            // The least gain needed over this frame and the `delay`
            // before it: a queue of candidates, rising from its head.
            while (count > 0 && leastValue[(head + count - 1) % capacity] >= needed) count--
            val tail = (head + count) % capacity
            leastValue[tail] = needed
            leastIndex[tail] = frame
            count++
            if (leastIndex[head] <= frame - window) {
                head = (head + 1) % capacity
                count--
            }
            val least = leastValue[head]

            // Down at once, up slowly: a share of the way back to 1 with
            // each frame, and one step of a float at least. Close to 1
            // that share is less than a float can tell, and the gain
            // stood still at 0.9998 for the rest of the stream.
            if (least < held) {
                held = least
            } else if (held < 1f) {
                val risen = 1 - (1 - held) * releaseFactor
                held = min(if (risen > held) risen else Math.nextUp(held), least)
            }

            // The mean over the window: every value in it is at most what
            // the frame now leaving the delay needs.
            sum += held.toDouble() - smoothed[smoothedPosition].toDouble()
            smoothed[smoothedPosition] = held
            smoothedPosition = if (smoothedPosition + 1 == window) 0 else smoothedPosition + 1
            val gain = (sum / window).toFloat()

            for (c in 0 until channels) {
                val line = c * delay + linePosition
                val out = lines[line]
                lines[line] = data[at + c]
                // The rounding of the sum may leave a hair over.
                data[at + c] = if (gain >= 1f) out else min(max(out * gain, -ceiling), ceiling)
            }
            linePosition = if (linePosition + 1 == delay) 0 else linePosition + 1
            frame++
        }
    }

    companion object {
        const val LOOK_AHEAD = 0.005
        const val RELEASE = 0.150
    }
}

/** The two BS.1770 biquads: a high shelf of about +4 dB above 1.5 kHz
 *  for the head, then a high-pass at 38 Hz. */
internal class KFilter(fs: Double) {
    private val b0: Double; private val b1: Double; private val b2: Double; private val a1: Double; private val a2: Double
    private val hb0: Double; private val hb1: Double; private val hb2: Double; private val ha1: Double; private val ha2: Double
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
    private var hx1 = 0.0; private var hx2 = 0.0; private var hy1 = 0.0; private var hy2 = 0.0

    init {
        val f0 = 1681.974450955533; val gain = 3.999843853973347; val q = 0.7071752369554196
        val k = tan(Math.PI * f0 / fs)
        val vh = 10.0.pow(gain / 20)
        val vb = vh.pow(0.4996667741545416)
        val a0 = 1 + k / q + k * k
        b0 = (vh + vb * k / q + k * k) / a0
        b1 = 2 * (k * k - vh) / a0
        b2 = (vh - vb * k / q + k * k) / a0
        a1 = 2 * (k * k - 1) / a0
        a2 = (1 - k / q + k * k) / a0
        val hf0 = 38.13547087602444; val hq = 0.5003270373238773
        val hk = tan(Math.PI * hf0 / fs)
        val ha0 = 1 + hk / hq + hk * hk
        hb0 = 1 / ha0
        hb1 = -2 / ha0
        hb2 = 1 / ha0
        ha1 = 2 * (hk * hk - 1) / ha0
        ha2 = (1 - hk / hq + hk * hk) / ha0
    }

    val coefficients: DoubleArray get() = doubleArrayOf(b0, b1, b2, a1, a2, hb0, hb1, hb2, ha1, ha2)

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        val z = hb0 * y + hb1 * hx1 + hb2 * hx2 - ha1 * hy1 - ha2 * hy2
        hx2 = hx1; hx1 = y; hy2 = hy1; hy1 = z
        return z
    }

    /** The sum of the squared filter output over [data] from [from]
     *  until [to]. Same arithmetic as [process], but the state and the
     *  coefficients sit in locals for the loop: as object fields they
     *  went through memory on every sample, and on a phone that made
     *  the meter cost more than the decoder. */
    fun energy(data: FloatArray, from: Int, to: Int): Double {
        val b0 = b0; val b1 = b1; val b2 = b2; val a1 = a1; val a2 = a2
        val hb0 = hb0; val hb1 = hb1; val hb2 = hb2; val ha1 = ha1; val ha2 = ha2
        var x1 = x1; var x2 = x2; var y1 = y1; var y2 = y2
        var hx1 = hx1; var hx2 = hx2; var hy1 = hy1; var hy2 = hy2
        var sum = 0.0
        for (i in from until to) {
            val x = data[i].toDouble()
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            val z = hb0 * y + hb1 * hx1 + hb2 * hx2 - ha1 * hy1 - ha2 * hy2
            hx2 = hx1; hx1 = y; hy2 = hy1; hy1 = z
            sum += z * z
        }
        this.x1 = x1; this.x2 = x2; this.y1 = y1; this.y2 = y2
        this.hx1 = hx1; this.hx2 = hx2; this.hy1 = hy1; this.hy2 = hy2
        return sum
    }
}
