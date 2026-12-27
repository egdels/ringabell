// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import de.schliweb.ringabell.core.ringing
import java.io.File

/** Sound and vibration. The sound is computed: no file can be missing, also right after a restart. */
class Bell(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val focus =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).build()
    private var track: AudioTrack? = null

    /** [recording]: what was said, to be heard between the strokes; only its [pieces], in seconds, if they are known. */
    fun start(recording: File? = null, pieces: List<ClosedFloatingPointRange<Double>>? = null) {
        @Suppress("DEPRECATION") // the one that takes attributes on every version
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500, 1700), 0), attributes)
        // Not into somebody's ear during a call.
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) return
        try {
            audio.requestAudioFocus(focus)
            val pcm = ringing(RATE, recording, pieces)
            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build().apply {
                    write(pcm, 0, pcm.size)
                    setLoopPoints(0, pcm.size, -1)
                    play()
                }
        } catch (e: RuntimeException) {
            Log.e("RingABell", "no sound, only vibration", e)
        }
    }

    fun stop() {
        vibrator.cancel()
        track?.release()
        track = null
        audio.abandonAudioFocusRequest(focus)
    }

    private companion object {
        const val RATE = 44_100
    }
}
