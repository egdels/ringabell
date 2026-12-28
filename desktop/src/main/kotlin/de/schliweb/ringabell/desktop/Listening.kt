// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Language
import de.schliweb.ringabell.core.Pause
import de.schliweb.ringabell.core.Reminder
import de.schliweb.ringabell.core.WavFile
import de.schliweb.ringabell.core.titleCutNow
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

/** What came of one recording. [recording] is null if there was not even a sound. */
class Spoken(
    val sentence: String, val said: LocalDateTime, val recording: String?, val error: String?,
    /** When each word is said in the recording, if that is known. */
    val heard: String? = null,
)

/** Records and understands, like the phone: every piece is on disk before anything tries to understand it. */
class Listening(private val recordings: Path) {
    private val speech = Executors.newSingleThreadExecutor { Thread(it, "speech").apply { isDaemon = true } }
    private var tinyasr: Tinyasr? = null

    @Volatile
    private var stop = false

    fun stop() {
        stop = true
    }

    /** Counts the recordings: a search for a cut gives way to the next one. */
    private val starts = java.util.concurrent.atomic.AtomicInteger()

    /**
     * Looks for the pieces of its recording that say only what [reminder] is about: cuts it in several
     * ways and lets the recogniser listen to each, until it hears the title and nothing else.
     * [onDone] comes on the speech thread with the pieces, or null if there are none; [onLeft] instead
     * if somebody spoke again before all were tried.
     */
    fun titleCut(
        reminder: Reminder, words: List<String>, language: Language,
        onLeft: () -> Unit, onDone: (List<ClosedFloatingPointRange<Double>>?) -> Unit,
    ) {
        val file = recordings.resolve(reminder.recording ?: return onLeft()).toFile()
        val mine = starts.get()
        speech.execute {
            val found = try {
                titleCutNow(reminder, file) { rate, samples ->
                    // Somebody speaks again: the recogniser is needed for that now.
                    if (rate != Tinyasr.RATE || starts.get() != mine) return@titleCutNow ""
                    recogniser(language).listen(samples.toList().chunked(Tinyasr.RATE / 10).map { it.toFloatArray() }.asSequence(), words) {}
                }
            } catch (e: Throwable) {
                System.err.println("no title cut: $e")
                null
            }
            if (starts.get() == mine) onDone(found) else onLeft()
        }
    }

    /** [onText] and [onEnd] come on the speech thread. */
    fun start(words: List<String>, language: Language, onText: (String) -> Unit, onEnd: (Spoken) -> Unit) {
        stop = false
        starts.incrementAndGet()
        val said = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
        val name = "${System.currentTimeMillis()}.wav"
        val file = recordings.resolve(name)
        val pieces = LinkedBlockingQueue<FloatArray>()
        var loudest = 0f
        var failure: Throwable? = null
        val microphone = Thread({
            try {
                record(file) { piece ->
                    loudest = maxOf(loudest, piece.maxOf { kotlin.math.abs(it) })
                    pieces.put(piece)
                }
            } catch (e: Exception) {
                failure = e
            } finally {
                pieces.put(END)
            }
        }, "microphone")
        microphone.start()
        speech.execute {
            var sentence = ""
            var heard: String? = null
            var broken: Throwable? = null
            try {
                val pause = Pause(said, language)
                var samples = 0L
                fun millis() = samples * 1000 / Tinyasr.RATE
                val audio = generateSequence { pieces.take().takeIf { it !== END } }.onEach {
                    samples += it.size
                    if (pause.over(millis())) stop()
                }
                val recogniser = recogniser(language)
                sentence = recogniser.listen(audio, words) {
                    onText(it)
                    pause.heard(it, millis())
                }
                heard = recogniser.times
            } catch (e: Throwable) {
                // Also a library that does not fit this computer: what is recorded is kept.
                e.printStackTrace()
                broken = e
                stop()
            }
            microphone.join()
            val recorded = Files.exists(file) && Files.size(file) > WavFile.HEADER
            // A computer that does not allow the microphone gives nothing but zeros.
            val silent = recorded && loudest == 0f
            if (silent || !recorded) Files.deleteIfExists(file)
            val problem = failure ?: broken
            onEnd(
                Spoken(
                    sentence, said, name.takeIf { recorded && !silent },
                    when {
                        problem != null -> problem.message ?: problem.toString()
                        silent -> say("Vom Mikrofon kommt nichts. Ist es angeschlossen und für RingABell erlaubt?", "Nothing comes from the microphone. Is it connected, and may RingABell use it?")
                        else -> null
                    },
                    heard,
                ),
            )
        }
    }

    /** Only the model of one language stays in memory. */
    private fun recogniser(language: Language): Tinyasr {
        tinyasr?.let {
            if (it.language == language) return it
            tinyasr = null
            it.close()
        }
        return Tinyasr(PROGRAM, language).also { tinyasr = it }
    }

    private fun record(file: Path, onPiece: (FloatArray) -> Unit) {
        val line = try {
            AudioSystem.getTargetDataLine(AudioFormat(Tinyasr.RATE.toFloat(), 16, 1, true, false))
        } catch (e: IllegalArgumentException) {
            throw IllegalStateException(say("Kein Mikrofon gefunden.", "No microphone found."), e)
        }
        try {
            line.open()
            line.start()
            WavFile(file.toFile(), Tinyasr.RATE).use { wav ->
                val bytes = ByteArray(Tinyasr.RATE / 10 * 2)
                while (!stop) {
                    val read = line.read(bytes, 0, bytes.size)
                    if (read <= 0) break
                    val piece = FloatArray(read / 2) {
                        ((bytes[2 * it + 1].toInt() shl 8) or (bytes[2 * it].toInt() and 0xFF)) / 32768f
                    }
                    wav.add(piece)
                    onPiece(piece)
                }
            }
        } finally {
            line.close()
        }
    }

    private companion object {
        val END = FloatArray(0)
    }
}
