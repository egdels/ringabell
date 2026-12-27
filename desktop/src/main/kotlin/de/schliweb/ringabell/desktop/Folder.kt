// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Book
import de.schliweb.ringabell.core.Newer
import de.schliweb.ringabell.core.PATIENCE
import de.schliweb.ringabell.core.Reminder
import de.schliweb.ringabell.core.export
import de.schliweb.ringabell.core.imported
import java.io.IOException
import java.nio.file.DirectoryIteratorException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalTime

/** [read] is null until the folder was read, or if that failed; [broken] is a file that stays unreadable. */
data class SyncState(
    val folder: Path?, val read: LocalTime? = null, val others: Int = 0, val failed: Boolean = false, val broken: String? = null,
    /** A file that a newer RingABell wrote. */
    val newer: String? = null,
)

private val FILE = Regex("ringabell-([0-9a-f]{12})\\.json")

/**
 * The same as FolderSync on the phone: one file per device with all it knows,
 * in a folder that something else keeps equal. Only copies; the book counts.
 */
fun sync(book: Book, settings: Settings, recordings: Path): SyncState {
    val folder = settings.folder ?: return SyncState(null)
    return try {
        val own = settings.device
        val files = Files.newDirectoryStream(folder).use { all ->
            all.mapNotNull { file -> FILE.matchEntire(file.fileName.toString())?.let { it.groupValues[1] to file } }
        }.toMap()
        val newer = mutableListOf<Path>()
        // This computer's own file as well: after a reset, or with a copy of its settings elsewhere, it knows more.
        val read = files.mapValues { (_, file) -> read(file) { newer.add(file) } }
        val theirs = read.values.filterNotNull()
        val late = Instant.now() - PATIENCE
        val broken = files.filter { (device, file) ->
            device != own && read[device] == null && file !in newer && Files.getLastModifiedTime(file).toInstant() < late
        }.values.minOrNull()
        book.merge(theirs.flatten())
        // Removed on another device: the recording here goes as well.
        for (name in book.dropRecordings()) Files.deleteIfExists(recordings.resolve(name))
        val file = folder.resolve("ringabell-$own.json")
        val text = export(book.reminders).toByteArray()
        // Unchanged files are left alone, or the devices would wake each other for ever.
        // As bytes: a damaged one may not be text at all.
        if (!Files.exists(file) || !Files.readAllBytes(file).contentEquals(text)) Files.write(file, text)
        val others = read.count { (device, reminders) -> device != own && reminders != null }
        SyncState(folder, LocalTime.now(), others, broken = broken?.fileName?.toString(), newer = newer.minOrNull()?.fileName?.toString())
    } catch (e: IOException) {
        unreachable(folder, e)
    } catch (e: DirectoryIteratorException) {
        unreachable(folder, e)
    }
}

private fun unreachable(folder: Path, e: Exception): SyncState {
    System.err.println("folder not reachable: $e")
    return SyncState(folder, failed = true)
}

/** Null if it cannot be read, perhaps because it is just being written: the next run sees it. */
private fun read(file: Path, onNewer: () -> Unit): List<Reminder>? = try {
    imported(Files.readString(file))
} catch (e: IOException) {
    System.err.println("not readable: $file: ${e.javaClass.name}")
    null
} catch (e: Newer) {
    System.err.println("from a newer RingABell: $file")
    onNewer()
    null
} catch (e: IllegalArgumentException) {
    // Without the text of the failure: it may quote a reminder.
    System.err.println("not understood: $file: ${e.javaClass.name}")
    null
}
