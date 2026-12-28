// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Draft
import de.schliweb.ringabell.core.Locked
import de.schliweb.ringabell.core.Reminder
import de.schliweb.ringabell.core.Schedule
import de.schliweb.ringabell.core.likelyWords
import de.schliweb.ringabell.core.understand
import de.schliweb.ringabell.core.WavFile
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.TimeZone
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

    /** What was there could not be read and is kept aside: the list starts empty. */
    @Volatile
    var unreadable = false
        private set

    private val drafts = java.util.concurrent.ConcurrentHashMap<Int, Draft>()
    val book = openBook(home, { unreadable = true }) {
        clock.execute(::look)
        folder.execute(::syncNow)
        screen?.changed()
    }

    fun start() {
        book.nameAll()
        adopt()
        cuts()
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

    /** Recordings of a program that ended while it listened: nothing that was said is lost. */
    private fun adopt() {
        val known = book.reminders.mapNotNull { it.recording }.toSet()
        val files = Files.newDirectoryStream(recordings, "*.wav").use { it.toList() }.sortedBy { it.fileName.toString() }
        for (file in files) {
            val name = file.fileName.toString()
            if (name in known) continue
            if (Files.size(file) <= WavFile.HEADER) {
                Files.deleteIfExists(file)
                continue
            }
            val at = name.removeSuffix(".wav").toLongOrNull()?.let(Instant::ofEpochMilli) ?: Files.getLastModifiedTime(file).toInstant()
            take("", LocalDateTime.ofInstant(at, ZoneId.systemDefault()).truncatedTo(ChronoUnit.SECONDS), name)
        }
    }

    /** Java asks the system for its time zone only once; a computer that travels has another one. */
    private fun zone(): ZoneId {
        System.clearProperty("user.timezone")
        TimeZone.setDefault(null)
        return ZoneId.systemDefault()
    }

    /** Rings if it is time, and looks again when it will be. */
    private fun look() {
        try {
            val now = Instant.now()
            val zone = zone()
            // Saves the next ringing before anything here can fail, and comes back here through the book.
            if (book.ring(now, zone)) ring()
            if (ringing && book.reminders.none { it.waiting }) silence()
            val wake = book.reminders.mapNotNull { it.wake(now, zone) }.minOrNull()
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
        // The latest first: it is the one that has just begun.
        val latest = book.reminders.filter { it.waiting }.maxByOrNull { it.due ?: it.said }
        // Only what it is about, not "tomorrow at three".
        bell.start(latest?.recording?.takeIf { settings.voice }?.let(recordings::resolve), latest?.titleSaid())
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

    /**
     * Seals what goes into the folder with [password]; null: no more. [onDone] gets what is wrong, or
     * null, on another thread: working out the key takes a moment, and the folder may hang.
     */
    fun protect(password: String?, onDone: (String?) -> Unit) = folder.execute {
        val wrong = try {
            val shared = settings.folder
            settings.key = when {
                password == null -> null
                shared == null -> return@execute onDone(say("Wähle zuerst einen Ordner.", "Choose a folder first."))
                else -> folderKey(shared, password)
            }
            null
        } catch (_: Locked) {
            say(
                "Im Ordner liegen Dateien, die mit einem anderen Kennwort verschlüsselt sind. Gib hier dasselbe Kennwort ein wie auf deinen anderen Geräten.",
                "There are files in the folder that are sealed with another password. Enter the same password here as on your other devices.",
            )
        } catch (e: java.io.IOException) {
            say("Der Ordner ist nicht erreichbar.", "The folder cannot be reached.")
        }
        if (wrong == null) syncNow()
        onDone(wrong)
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
            if (spoken.recording != null) take(spoken.sentence, spoken.said, spoken.recording, spoken.heard)
            listens = false
            screen?.changed()
        }
    }

    fun type(sentence: String) =
        take(sentence.trim(), LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS), null)

    private fun take(sentence: String, said: LocalDateTime, recording: String?, heard: String? = null) {
        val id = book.add(sentence, said, recording, language, heard).id
        latest = id
        understood(id, understand(sentence, said, language))
        cuts()
    }

    private val cutting = java.util.concurrent.atomic.AtomicBoolean()
    private val triedCuts = java.util.Collections.synchronizedSet(mutableSetOf<Int>())

    /**
     * Looks for the cut that says only the title, for all reminders that have none yet, the newest
     * first: the one that was just said, and those left over because somebody spoke again or the
     * program ended.
     */
    private fun cuts() {
        if (!cutting.compareAndSet(false, true)) return
        val reminder = book.reminders.filter { it.wantsCut(language) && it.id !in triedCuts }.maxByOrNull { it.said }
        if (reminder == null) return cutting.set(false)
        triedCuts += reminder.id
        listening.titleCut(reminder, likelyWords(book.reminders, language), language, {
            // Somebody spoke again: after that it is this one's turn once more.
            triedCuts -= reminder.id
            cutting.set(false)
        }) { pieces ->
            // Only if the sentence is still the one that was cut.
            book.update(reminder.id) { if (it.heard == reminder.heard && it.sentence == reminder.sentence) it.withCut(pieces) else it }
            screen?.changed()
            cutting.set(false)
            cuts()
        }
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

    /**
     * Any answer ends the noise; what else waits rings again. [due]: what the one who answers has seen.
     * A second click, or one after another device answered, changes nothing.
     */
    fun finish(id: Int, due: LocalDateTime?) {
        book.update(id) { it.finished(Instant.now(), ZoneId.systemDefault(), due) }
        clock.execute(::silence)
    }

    fun later(id: Int, minutes: Long, due: LocalDateTime?) {
        book.update(id) { it.putOff(Instant.now(), Duration.ofMinutes(minutes), due) }
        clock.execute(::silence)
    }

    fun remove(reminder: Reminder) {
        book.remove(reminder.id)
        drafts.remove(reminder.id)
        reminder.recording?.let { Files.deleteIfExists(recordings.resolve(it)) }
    }

    fun end() {
        // What is just being said is kept: the recording ends, and its reminder is written.
        if (listens) {
            listening.stop()
            val patience = System.nanoTime() + 3_000_000_000
            while (listens && System.nanoTime() < patience) Thread.sleep(20)
        }
        bell.stop()
        clock.shutdownNow()
    }

    private companion object {
        const val LONGEST = 30_000L
    }
}
