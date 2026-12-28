// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime

// Several devices, each with all reminders. Merging takes the greater of two
// states in one fixed order. So it does not matter in which order, how often or
// how late files arrive: old ones change nothing, and all devices end up equal.

/** Without what concerns one device only. */
private fun Reminder.shared() = copy(id = 0, recording = null, heard = null, cut = null, waiting = false, again = null)

/** How far it has come; done is further than any day. */
private fun Reminder.progress(): LocalDateTime =
    if (done != null) LocalDateTime.MAX else due ?: LocalDateTime.MIN

private val ORDER: Comparator<Reminder> =
    // What is removed stays removed.
    compareBy<Reminder> { it.removed }
        // Then who last said when it rings.
        .thenBy { it.edited }
        // "Done" on one device is stronger than "later" on another, whenever that was.
        .thenBy { it.progress() }
        .thenBy { it.answered }
        // Only so that all devices decide alike.
        .thenBy { it.shared().copy(title = "", named = Instant.EPOCH).toString() }

/** The title goes its own way: a corrected word must not undo what is done on another device. */
private val TITLES: Comparator<Reminder> = compareBy<Reminder> { it.named }.thenBy { it.title }

private fun Reminder.titled(other: Reminder): Reminder =
    if (removed || title == other.title && named == other.named) this else copy(title = other.title, named = other.named)

/** [mine] with what is newer in [theirs]; new ones get an id of this device. */
fun merged(mine: List<Reminder>, theirs: List<Reminder>): List<Reminder> {
    val all = LinkedHashMap<String, Reminder>()
    mine.associateByTo(all) { it.uid }
    var id = mine.maxOfOrNull { it.id } ?: 0
    for (their in theirs) {
        if (their.uid.isEmpty()) continue
        val my = all[their.uid]
        all[their.uid] = when {
            my == null -> their.shared().copy(id = ++id)
            else -> {
                val state =
                    if (ORDER.compare(their, my) > 0) their.shared().copy(id = my.id, recording = my.recording, heard = my.heard, cut = my.cut) else my
                state.titled(if (TITLES.compare(their, my) > 0) their else my)
            }
        }
    }
    return all.values.toList()
}

/** What the other devices get to read: the same text on all of them once they agree. */
fun export(reminders: List<Reminder>): String {
    val text = Notebook(reminders = reminders.map { it.shared() }.sortedBy { it.uid }).encode()
    // Without any reminder the text is only "{}".
    return text.dropLast(1) + (if (text == "{}") "" else ",") + "\"check\":\"${digest(text)}\"}"
}

/**
 * What [export] wrote on another device. The check is about the text as it stands, so that a newer
 * RingABell may add to it; files from before there was one have none.
 * @throws IllegalArgumentException if anything in it has changed on the way
 */
fun imported(text: String): List<Reminder> {
    CHECK.find(text)?.let {
        require(digest(text.take(it.range.first) + "}") == it.groupValues[1]) { "damaged" }
    }
    return Notebook.decode(text).reminders
}

private val CHECK = Regex(",?\"check\":\"([^\"]*)\"\\}$")

private fun digest(text: String) =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** So long an unreadable file may just be on its way; after that somebody is told. */
val PATIENCE: Duration = Duration.ofMinutes(10)
