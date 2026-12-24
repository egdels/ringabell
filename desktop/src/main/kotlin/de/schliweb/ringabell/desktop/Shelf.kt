// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Book
import de.schliweb.ringabell.core.Notebook
import de.schliweb.ringabell.core.Reminder
import java.nio.file.Files
import java.nio.file.Path

/** The reminders of this computer in reminders.json. */
fun openBook(home: Path, changed: (List<Reminder>) -> Unit): Book {
    val file = home.resolve("reminders.json")
    val reminders = if (!Files.exists(file)) emptyList() else try {
        Notebook.decode(Files.readString(file)).reminders
    } catch (e: IllegalArgumentException) {
        // Never overwrite what cannot be read.
        System.err.println("reminders.json cannot be read, kept aside: $e")
        Files.copy(file, home.resolve("reminders-${System.currentTimeMillis()}.broken"))
        emptyList()
    }
    return Book(reminders, { replace(file, it.encode()) }, changed)
}
