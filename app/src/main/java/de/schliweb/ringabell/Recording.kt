// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import de.schliweb.ringabell.core.WavFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * The microphone in pieces of 100 ms until [stopped]. Every piece is in [file]
 * before anything tries to understand it: a reminder is never lost.
 */
@SuppressLint("MissingPermission") // asked for by the screen before it starts
fun microphone(file: File, stopped: () -> Boolean): Flow<FloatArray> = flow {
    val format = AudioFormat.ENCODING_PCM_FLOAT
    val least = AudioRecord.getMinBufferSize(Speech.RATE, AudioFormat.CHANNEL_IN_MONO, format)
    val recorder = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION, Speech.RATE, AudioFormat.CHANNEL_IN_MONO, format,
        maxOf(least, Speech.RATE * Float.SIZE_BYTES),
    )
    try {
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { "microphone not available" }
        recorder.startRecording()
        WavFile(file, Speech.RATE).use { wav ->
            while (!stopped()) {
                val piece = FloatArray(Speech.RATE / 10)
                val read = recorder.read(piece, 0, piece.size, AudioRecord.READ_BLOCKING)
                check(read >= 0) { "microphone error $read" }
                val heard = if (read == piece.size) piece else piece.copyOf(read)
                wav.add(heard)
                emit(heard)
            }
        }
    } finally {
        recorder.release()
    }
}.buffer(Channel.UNLIMITED).flowOn(Dispatchers.IO)
