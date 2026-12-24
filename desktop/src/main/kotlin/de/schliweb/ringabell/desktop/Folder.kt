// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Book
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
        val read = files.filterKeys { it != own }.values.associateWith(::read)
        val theirs = read.values.filterNotNull()
        val late = Instant.now() - PATIENCE
        val broken = read.keys.filter { read[it] == null && Files.getLastModifiedTime(it).toInstant() < late }.minOrNull()
        book.merge(theirs.flatten())
        // Removed on another device: the recording here goes as well.
        for (name in book.dropRecordings()) Files.deleteIfExists(recordings.resolve(name))
        val file = folder.resolve("ringabell-$own.json")
        val text = export(book.reminders).toByteArray()
        // Unchanged files are left alone, or the devices would wake each other for ever.
        // As bytes: a damaged one may not be text at all.
        if (!Files.exists(file) || !Files.readAllBytes(file).contentEquals(text)) Files.write(file, text)
        SyncState(folder, LocalTime.now(), theirs.size, broken = broken?.fileName?.toString())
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
private fun read(file: Path): List<Reminder>? = try {
    imported(Files.readString(file))
} catch (e: IOException) {
    System.err.println("not readable: $file: $e")
    null
} catch (e: IllegalArgumentException) {
    System.err.println("not understood: $file: $e")
    null
}
