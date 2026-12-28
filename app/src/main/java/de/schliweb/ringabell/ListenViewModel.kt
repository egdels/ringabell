// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.schliweb.ringabell.core.Draft
import de.schliweb.ringabell.core.Pause
import de.schliweb.ringabell.core.Reminder
import de.schliweb.ringabell.core.Schedule
import de.schliweb.ringabell.core.WavFile
import de.schliweb.ringabell.core.likelyWords
import de.schliweb.ringabell.core.spoken
import de.schliweb.ringabell.core.understand
import de.schliweb.ringabell.core.voice
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.launch

class ListenViewModel(private val app: Application) : AndroidViewModel(app) {
    private val recordings = File(app.filesDir, "recordings").apply { mkdirs() }
    val reminders = app.store.reminders

    var listening by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var text by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The reminder spoken last, to be shown. */
    var latest by mutableStateOf<Int?>(null)
        private set

    /** Partly answered; without an entry here a draft comes from the sentence. */
    private val drafts = mutableStateMapOf<Int, Draft>()

    @Volatile
    private var stop = false

    init {
        adopt()
        // A failure shows with the first try, which loads again.
        viewModelScope.launch {
            runCatching { Speech.prepare(app.assets, Tongue.of(app)) }
            // What was left over the last time.
            if (!listening) TitleCuts.find(app, Tongue.of(app))
        }
    }

    fun start() {
        if (busy) return
        silence()
        busy = true
        listening = true
        stop = false
        text = ""
        error = null
        val language = Tongue.of(app)
        TitleCuts.stop()
        viewModelScope.launch {
            val said = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
            val file = File(recordings, "${System.currentTimeMillis()}.wav")
            var sentence = ""
            var times: String? = null
            try {
                val pause = Pause(said, language)
                var samples = 0L
                fun millis() = samples * 1000 / Speech.RATE
                coroutineScope {
                    // Records from now on, also while the models are still being loaded.
                    val audio = microphone(file) { stop }.produceIn(this).consumeAsFlow().onEach {
                        samples += it.size
                        if (pause.over(millis())) stop()
                    }
                    val heard = Speech.listen(app.assets, audio, language, likelyWords(reminders.value, language)) {
                        text = it
                        pause.heard(it, millis())
                    }
                    sentence = heard.text
                    times = heard.times
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("RingABell", "listening failed", e)
                error = e.message ?: e.toString()
            } finally {
                // Also without a word understood, and also if the screen was left meanwhile:
                // the recording is there to be heard.
                if (file.length() > WavFile.HEADER) {
                    val id = app.store.add(sentence, said, file.name, language, times).id
                    understood(id, understand(sentence, said, language))
                    latest = id
                    TitleCuts.find(app, language)
                } else {
                    file.delete()
                }
                listening = false
                busy = false
            }
        }
    }

    fun stop() {
        stop = true
        listening = false
    }

    /** Recordings of a process that ended while it listened: nothing that was said is lost. */
    private fun adopt() {
        if (adopted.getAndSet(true)) return
        val known = reminders.value.mapNotNull { it.recording }.toSet()
        for (file in recordings.listFiles().orEmpty().sortedBy { it.name }) {
            if (file.name in known || file.extension != "wav") continue
            if (file.length() <= WavFile.HEADER) {
                file.delete()
                continue
            }
            val millis = file.nameWithoutExtension.toLongOrNull() ?: file.lastModified()
            val said = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).truncatedTo(ChronoUnit.SECONDS)
            latest = app.store.add("", said, file.name, Tongue.of(app)).id
        }
    }

    fun draft(reminder: Reminder): Draft = drafts[reminder.id] ?: reminder.understood()

    /** An answer, or the first understanding; without questions left it is planned. */
    fun understood(id: Int, draft: Draft) {
        val schedule = draft.schedule
        if (schedule == null) {
            drafts[id] = draft
        } else {
            drafts.remove(id)
            app.store.update(id) { it.planned(draft.title, schedule, Instant.now()) }
        }
    }

    /** Typed because nothing was understood: may say the time as well. */
    fun typed(reminder: Reminder, text: String) {
        if (reminder.sentence.isNotBlank()) return understood(reminder.id, draft(reminder).withTitle(text))
        val language = Tongue.of(app)
        app.store.update(reminder.id) { it.said(text, language, Instant.now()) }
        understood(reminder.id, understand(text, reminder.said, language))
    }

    fun sync() {
        viewModelScope.launch { FolderSync.run(app) }
    }

    fun syncWith(folder: Uri?) {
        FolderSync.choose(app, folder)
        sync()
    }

    fun correct(reminder: Reminder, title: String, schedule: Schedule) {
        app.store.update(reminder.id) { it.corrected(title.trim(), schedule, Instant.now(), ZoneId.systemDefault()) }
        // Moved while it rang: be quiet.
        RingService.refresh(app)
    }

    /** The reminder whose recording is heard. */
    var playing by mutableStateOf<Int?>(null)
        private set
    private var player: AudioTrack? = null

    /** Whether it is only the title that is heard. */
    var playingTitle by mutableStateOf(false)
        private set

    /** Plays the recording, or only what the bell says of it, the [title]; or stops it. */
    fun play(reminder: Reminder, title: Boolean = false) {
        val again = playing == reminder.id && playingTitle == title
        silence()
        val name = reminder.recording
        if (again || busy || name == null) return
        try {
            // As loud as speech: the microphone gives it much quieter.
            val (rate, pcm) = if (title) {
                voice(File(recordings, name), reminder.titleSaid()) ?: throw IOException("nothing to hear")
            } else {
                val (rate, samples) = WavFile.read(File(recordings, name)) ?: throw IOException("not a recording")
                rate to spoken(samples, rate)
            }
            val new = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            player = new
            new.write(pcm, 0, pcm.size)
            new.notificationMarkerPosition = pcm.size
            new.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(track: AudioTrack) {
                    if (player === track) silence()
                }

                override fun onPeriodicNotification(track: AudioTrack) = Unit
            })
            new.play()
            playing = reminder.id
            playingTitle = title
        } catch (e: Exception) {
            Log.w("RingABell", "recording cannot be played", e)
            error = Tongue.wrap(app).getString(R.string.no_recording)
            silence()
        }
    }

    private fun silence() {
        player?.release()
        player = null
        playing = null
    }

    fun finish(reminder: Reminder) = AnswerReceiver.finish(app, reminder.id, reminder.due)

    private companion object {
        /** Once in a process: later, a file without a reminder may be one that is just being recorded. */
        val adopted = java.util.concurrent.atomic.AtomicBoolean()
    }

    fun remove(reminder: Reminder) {
        silence()
        app.store.remove(reminder.id)
        drafts.remove(reminder.id)
        RingService.answered(app)
        reminder.recording?.let { File(recordings, it).delete() }
    }

    override fun onCleared() {
        silence()
        stop = true
    }
}
