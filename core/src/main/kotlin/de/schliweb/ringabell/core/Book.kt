// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/**
 * All reminders of this device. Every change goes through [save] first; if that
 * fails, nothing has changed. [changed] runs afterwards. Safe from any thread.
 */
class Book(
    initial: List<Reminder>,
    private val save: (Notebook) -> Unit,
    private val changed: (List<Reminder>) -> Unit,
) {
    @Volatile
    var reminders = initial
        private set

    @Synchronized
    private fun change(change: (List<Reminder>) -> List<Reminder>) {
        val new = change(reminders)
        if (new == reminders) return
        save(Notebook(reminders = new))
        reminders = new
        changed(new)
    }

    /** Reminders from before there were several devices get their name for all of them. */
    fun nameAll() = change { all -> all.map { if (it.uid.isEmpty()) it.copy(uid = newUid()) else it } }

    /** Forgets the recordings of removed reminders and returns their file names. */
    fun dropRecordings(): List<String> {
        val names = reminders.filter { it.removed }.mapNotNull { it.recording }
        if (names.isNotEmpty()) change { all -> all.map { if (it.removed) it.copy(recording = null) else it } }
        return names
    }

    /** Takes over what other devices know; returns whether anything was new. */
    fun merge(theirs: List<Reminder>): Boolean {
        val before = reminders
        change { merged(it, theirs) }
        return reminders != before
    }

    fun add(sentence: String, said: LocalDateTime, recording: String?, language: Language): Reminder {
        lateinit var added: Reminder
        change { all ->
            added = Reminder(
                (all.maxOfOrNull { it.id } ?: 0) + 1, sentence, said, recording,
                uid = newUid(), edited = Instant.now(), language = language.code,
            )
            all + added
        }
        return added
    }

    fun update(id: Int, change: (Reminder) -> Reminder) =
        change { all -> all.map { if (it.id == id) change(it) else it } }

    fun remove(id: Int) = update(id) { it.removed(Instant.now()) }

    /** Marks everything that is due as ringing, with its next ringing planned; returns whether there was any. */
    fun ring(now: Instant, zone: ZoneId): Boolean {
        var any = false
        change { all ->
            all.map {
                val wake = it.wake(now, zone)
                if (wake == null || wake > now) it else it.rang(now).also { any = true }
            }
        }
        return any
    }

    private fun newUid() = UUID.randomUUID().toString()
}
