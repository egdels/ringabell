// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Draft
import de.schliweb.ringabell.core.Reminder
import de.schliweb.ringabell.core.Schedule
import de.schliweb.ringabell.core.likelyWords
import de.schliweb.ringabell.core.understand
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** What the windows need to know; called from any thread. */
interface Screen {
    fun changed()
    fun ringing()
}

/** Everything but the windows. */
class App(home: Path, private val bell: Bell = Bell()) {
    val recordings: Path = Files.createDirectories(home.resolve("recordings"))
    val settings = Settings(home.resolve("settings.properties"))
    val listening = Listening(recordings)

    // Time and folder apart: a folder in the network may hang, the bell must not.
    private val clock = Executors.newSingleThreadScheduledExecutor { Thread(it, "clock") }
    private val folder = Executors.newSingleThreadScheduledExecutor { Thread(it, "folder").apply { isDaemon = true } }
    private val volume = Executors.newSingleThreadScheduledExecutor { Thread(it, "volume").apply { isDaemon = true } }
    private var next: ScheduledFuture<*>? = null
    private var ending: ScheduledFuture<*>? = null

    @Volatile
    private var ringing = false

    @Volatile
    var screen: Screen? = null

    @Volatile
    var sync = SyncState(settings.folder)
        private set

    @Volatile
    var listens = false
        private set

    @Volatile
    var text = ""
        private set

    @Volatile
    var error: String? = null
        private set

    /** Why nobody may hear the bell; null if all is well. */
    @Volatile
    var quiet: String? = null
        private set

    /** Spoken or typed last, to be shown. */
    @Volatile
    var latest: Int? = null
        private set

    private val drafts = java.util.concurrent.ConcurrentHashMap<Int, Draft>()
    val book = openBook(home) {
        clock.execute(::look)
        folder.execute(::syncNow)
        screen?.changed()
    }

    fun start() {
        book.nameAll()
        clock.execute(::look)
        folder.scheduleWithFixedDelay(::syncNow, 0, 60, TimeUnit.SECONDS)
        volume.scheduleWithFixedDelay(::checkVolume, 0, 10, TimeUnit.MINUTES)
        // Somebody may have answered on another device meanwhile.
        folder.scheduleWithFixedDelay({ if (ringing) syncNow() }, 5, 5, TimeUnit.SECONDS)
    }

    fun checkVolume() = volume.execute {
        val now = Volume.problem()
        if (now != quiet) {
            quiet = now
            screen?.changed()
        }
    }

    /** Rings if it is time, and looks again when it will be. */
    private fun look() {
        try {
            val now = Instant.now()
            // Saves the next ringing before anything here can fail, and comes back here through the book.
            if (book.ring(now, ZoneId.systemDefault())) ring()
            if (ringing && book.reminders.none { it.waiting }) silence()
            val wake = book.reminders.mapNotNull { it.wake(now, ZoneId.systemDefault()) }.minOrNull()
            // At least twice a minute: this clock stands still while the computer sleeps.
            val wait = wake?.let { Duration.between(Instant.now(), it).toMillis() }?.coerceIn(10, LONGEST) ?: LONGEST
            next?.cancel(false)
            next = clock.schedule(::look, wait, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            // For instance a full disk: go on trying.
            e.printStackTrace()
            next = clock.schedule(::look, 5, TimeUnit.SECONDS)
        }
    }

    private fun ring() {
        ringing = true
        bell.start()
        ending?.cancel(false)
        ending = clock.schedule(::silence, 60, TimeUnit.SECONDS)
        screen?.ringing()
        checkVolume()
    }

    private fun silence() {
        ringing = false
        ending?.cancel(false)
        bell.stop()
        screen?.changed()
    }

    private fun syncNow() {
        try {
            val new = sync(book, settings, recordings)
            val before = sync
            sync = new
            if (new.copy(read = null) != before.copy(read = null)) screen?.changed()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** Null: no more. The files in the folder stay. */
    fun share(path: Path?) {
        settings.folder = path
        sync = SyncState(path)
        folder.execute(::syncNow)
    }

    fun listen() {
        if (listens) return
        listens = true
        text = ""
        error = null
        listening.start(likelyWords(book.reminders, language), language, {
            text = it
            screen?.changed()
        }) { spoken ->
            error = spoken.error
            // Also without a word understood: the recording is there to be heard.
            if (spoken.recording != null) take(spoken.sentence, spoken.said, spoken.recording)
            listens = false
            screen?.changed()
        }
    }

    fun type(sentence: String) =
        take(sentence.trim(), LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS), null)

    private fun take(sentence: String, said: LocalDateTime, recording: String?) {
        val id = book.add(sentence, said, recording, language).id
        latest = id
        understood(id, understand(sentence, said, language))
    }

    fun draft(reminder: Reminder): Draft = drafts[reminder.id] ?: reminder.understood()

    /** An answer, or the first understanding; without questions left it is planned. */
    fun understood(id: Int, draft: Draft) {
        val schedule = draft.schedule
        if (schedule == null) {
            drafts[id] = draft
            screen?.changed()
        } else {
            drafts.remove(id)
            book.update(id) { it.planned(draft.title, schedule, Instant.now()) }
        }
    }

    /** Typed because nothing was understood: may say the time as well. */
    fun typed(reminder: Reminder, text: String) {
        if (reminder.sentence.isNotBlank()) return understood(reminder.id, draft(reminder).withTitle(text))
        book.update(reminder.id) { it.said(text, language, Instant.now()) }
        understood(reminder.id, understand(text, reminder.said, language))
    }

    fun correct(id: Int, title: String, schedule: Schedule) {
        book.update(id) { it.corrected(title.trim(), schedule, Instant.now(), ZoneId.systemDefault()) }
    }

    /** Any answer ends the noise; what else waits rings again. */
    fun finish(id: Int) {
        book.update(id) { it.finished(Instant.now(), ZoneId.systemDefault()) }
        clock.execute(::silence)
    }

    fun later(id: Int, minutes: Long) {
        book.update(id) { it.putOff(Instant.now(), Duration.ofMinutes(minutes)) }
        clock.execute(::silence)
    }

    fun remove(reminder: Reminder) {
        book.remove(reminder.id)
        drafts.remove(reminder.id)
        reminder.recording?.let { Files.deleteIfExists(recordings.resolve(it)) }
    }

    fun end() {
        bell.stop()
        clock.shutdownNow()
    }

    private companion object {
        const val LONGEST = 30_000L
    }
}
