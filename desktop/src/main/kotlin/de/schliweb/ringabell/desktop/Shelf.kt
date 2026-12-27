// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Book
import de.schliweb.ringabell.core.Notebook
import de.schliweb.ringabell.core.Reminder
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/** The reminders of this computer in reminders.json. */
fun openBook(home: Path, onUnreadable: () -> Unit = {}, changed: (List<Reminder>) -> Unit): Book {
    val file = home.resolve("reminders.json")
    fun aside(e: Exception): List<Reminder> {
        // Never overwrite what cannot be read. Without the text of the failure: it may quote a reminder.
        System.err.println("reminders.json cannot be read, kept aside: ${e.javaClass.name}")
        onUnreadable()
        try {
            Files.copy(file, home.resolve("reminders-${System.currentTimeMillis()}.broken"))
        } catch (e: IOException) {
            System.err.println("and cannot be copied: $e")
        }
        return emptyList()
    }
    val reminders = if (!Files.exists(file)) emptyList() else try {
        Notebook.decode(Files.readString(file)).reminders
    } catch (e: IllegalArgumentException) {
        aside(e)
    } catch (e: IOException) {
        // Also what is not text at all.
        aside(e)
    }
    return Book(reminders, { replace(file, it.encode()) }, changed)
}
