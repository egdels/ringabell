// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Book
import de.schliweb.ringabell.core.FolderKey
import de.schliweb.ringabell.core.Locked
import de.schliweb.ringabell.core.PATIENCE
import de.schliweb.ringabell.core.Shared
import de.schliweb.ringabell.core.shared
import de.schliweb.ringabell.core.sharedFile
import de.schliweb.ringabell.core.sharedName
import de.schliweb.ringabell.core.export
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
    /** A file that is sealed with a password this computer does not have. */
    val locked: String? = null,
    /** A file that is not sealed though this computer has a password: not read. */
    val unsealed: String? = null,
    /** Whether what this computer writes is sealed. */
    val sealed: Boolean = false,
)

/** The devices' files in [folder]: a device has two while it changes from one kind to the other. */
private fun files(folder: Path): List<Triple<String, Boolean, Path>> = Files.newDirectoryStream(folder).use { all ->
    all.mapNotNull { file -> sharedFile(file.fileName.toString())?.let { (device, sealed) -> Triple(device, sealed, file) } }
}

/**
 * The same as FolderSync on the phone: one file per device with all it knows,
 * in a folder that something else keeps equal. Only copies; the book counts.
 * With a password the files are sealed, and only sealed ones are read.
 */
fun sync(book: Book, settings: Settings, recordings: Path): SyncState {
    val folder = settings.folder ?: return SyncState(null)
    val key = settings.key
    return try {
        val own = settings.device
        val files = files(folder)
        // This computer's own file as well: after a reset, or with a copy of its settings elsewhere, it knows more.
        val read = files.associateWith { (_, _, file) -> read(file, key) }
        val late = Instant.now() - PATIENCE
        fun named(what: Shared, old: Boolean = false) = read.filter { (file, result) ->
            file.first != own && result === what && (!old || Files.getLastModifiedTime(file.third).toInstant() < late)
        }.keys.map { it.third.fileName.toString() }.minOrNull()
        book.merge(read.values.filterIsInstance<Shared.Read>().flatMap { it.reminders })
        // Removed on another device: the recording here goes as well.
        for (name in book.dropRecordings()) Files.deleteIfExists(recordings.resolve(name))
        val file = folder.resolve(sharedName(own, key != null))
        val text = export(book.reminders)
        if (key == null) {
            // Unchanged files are left alone, or the devices would wake each other for ever.
            // As bytes: a damaged one may not be text at all.
            if (!Files.exists(file) || !Files.readAllBytes(file).contentEquals(text.toByteArray())) Files.write(file, text.toByteArray())
        } else if (!Files.exists(file) || !key.holds(Files.readAllBytes(file), text)) {
            Files.write(file, key.seal(text))
        }
        // What this computer wrote in the other kind must not stay: it could be read, or is out of date.
        Files.deleteIfExists(folder.resolve(sharedName(own, key == null)))
        val others = read.filter { (file, result) -> file.first != own && result is Shared.Read }.keys.map { it.first }.distinct().size
        SyncState(
            folder, LocalTime.now(), others, broken = named(Shared.Broken, old = true), newer = named(Shared.Newer),
            locked = named(Shared.Locked), unsealed = named(Shared.Unsealed), sealed = key != null,
        )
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

/** [Shared.Broken] if it cannot be read, perhaps because it is just being written: the next run sees it. */
private fun read(file: Path, key: FolderKey?): Shared = try {
    shared(Files.readAllBytes(file), key).also {
        // Without anything of what is in it: it may be a reminder.
        if (it !is Shared.Read) System.err.println("not read: $file: $it")
    }
} catch (e: IOException) {
    System.err.println("not readable: $file: ${e.javaClass.name}")
    Shared.Broken
}

/**
 * The key of [password] for [folder]: with the salt of the files that are there, or a new one.
 * @throws Locked if the files there are sealed with another password
 * @throws IOException if the folder cannot be read
 */
fun folderKey(folder: Path, password: String): FolderKey =
    FolderKey.of(password, files(folder).filter { it.second }.map { Files.readAllBytes(it.third) })
