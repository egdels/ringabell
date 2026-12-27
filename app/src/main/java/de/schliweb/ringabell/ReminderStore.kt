// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import de.schliweb.ringabell.core.Book
import de.schliweb.ringabell.core.Language
import de.schliweb.ringabell.core.Notebook
import de.schliweb.ringabell.core.Reminder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * All reminders, in one file that is replaced as a whole. It is in the storage
 * that is open before the first unlocking, or a restart at night would silence
 * the alarms until morning. [onChange] runs after every change is on disk.
 */
class ReminderStore(context: Context, private val onChange: () -> Unit) {
    private val folder = context.createDeviceProtectedStorageContext().filesDir
    private val file = AtomicFile(File(folder, "reminders.json"))
    /** What was there could not be read and is kept aside: the list starts empty, and somebody has to be told. */
    var unreadable = false
        private set
    private val state = MutableStateFlow(read())
    val reminders: StateFlow<List<Reminder>> = state
    private val book = Book(state.value, ::write) {
        state.value = it
        onChange()
    }

    private fun read(): List<Reminder> = try {
        Notebook.decode(file.readFully().toString(Charsets.UTF_8)).reminders
    } catch (_: FileNotFoundException) {
        emptyList()
    } catch (e: IllegalArgumentException) {
        aside(e)
    } catch (e: IOException) {
        aside(e)
    }

    /** Never overwrite what cannot be read. */
    private fun aside(e: Exception): List<Reminder> {
        // Without the text of the failure: it may quote a reminder.
        Log.e("RingABell", "reminders.json cannot be read, kept aside: ${e.javaClass.name}")
        unreadable = true
        try {
            file.baseFile.copyTo(File(folder, "reminders-${System.currentTimeMillis()}.broken"))
        } catch (e: IOException) {
            Log.e("RingABell", "and cannot be copied", e)
        }
        return emptyList()
    }

    private fun write(notebook: Notebook) {
        val out = file.startWrite()
        try {
            out.write(notebook.encode().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    fun nameAll() = book.nameAll()

    fun dropRecordings(): List<String> = book.dropRecordings()

    fun merge(theirs: List<Reminder>): Boolean = book.merge(theirs)

    fun add(sentence: String, said: LocalDateTime, recording: String?, language: Language, heard: String? = null): Reminder =
        book.add(sentence, said, recording, language, heard)

    fun update(id: Int, change: (Reminder) -> Reminder) = book.update(id, change)

    fun remove(id: Int) = book.remove(id)

    fun ring(now: Instant, zone: ZoneId): Boolean = book.ring(now, zone)
}
