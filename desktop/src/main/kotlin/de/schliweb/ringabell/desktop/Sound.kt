// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.WavFile
import de.schliweb.ringabell.core.spoken
import de.schliweb.ringabell.core.voice
import de.schliweb.ringabell.core.ringing
import java.awt.Toolkit
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Path
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.LineEvent

/** The same bell as on the phone. */
open class Bell {
    private var clip: Clip? = null

    /** [recording]: what was said, to be heard between the strokes. */
    @Synchronized
    open fun start(recording: Path? = null, pieces: List<ClosedFloatingPointRange<Double>>? = null) {
        stop()
        try {
            val pcm = ringing(RATE, recording?.toFile(), pieces)
            val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            pcm.forEach { bytes.putShort(it) }
            clip = AudioSystem.getClip().apply {
                open(AudioFormat(RATE.toFloat(), 16, 1, true, false), bytes.array(), 0, bytes.capacity())
                loop(Clip.LOOP_CONTINUOUSLY)
            }
        } catch (e: Exception) {
            // The window is there all the same.
            System.err.println("no sound: $e")
            Toolkit.getDefaultToolkit().beep()
        }
    }

    @Synchronized
    open fun stop() {
        clip?.close()
        clip = null
    }

    private companion object {
        const val RATE = 44_100
    }
}

/** Plays recordings, one at a time. */
class Player {
    private var clip: Clip? = null

    /** All of [file], or only its [pieces], in seconds: what the bell says of it. */
    fun play(file: Path, pieces: List<ClosedFloatingPointRange<Double>>? = null, onEnd: () -> Unit) {
        stop()
        // As loud as speech: the microphone gives it much quieter.
        val (rate, pcm) = if (pieces != null) {
            voice(file.toFile(), pieces) ?: throw java.io.IOException("nothing to hear: $file")
        } else {
            val (rate, samples) = WavFile.read(file.toFile()) ?: throw java.io.IOException("not a recording: $file")
            rate to spoken(samples, rate)
        }
        val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        pcm.forEach { bytes.putShort(it) }
        val new = AudioSystem.getClip()
        new.addLineListener { if (it.type == LineEvent.Type.STOP) onEnd() }
        new.open(AudioFormat(rate.toFloat(), 16, 1, true, false), bytes.array(), 0, bytes.capacity())
        clip = new
        new.start()
    }

    fun stop() {
        clip?.close()
        clip = null
    }
}
