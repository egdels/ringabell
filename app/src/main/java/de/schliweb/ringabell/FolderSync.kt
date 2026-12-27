// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import de.schliweb.ringabell.core.FolderKey
import de.schliweb.ringabell.core.Locked
import de.schliweb.ringabell.core.Shared
import de.schliweb.ringabell.core.shared
import de.schliweb.ringabell.core.sharedFile
import de.schliweb.ringabell.core.sharedName
import de.schliweb.ringabell.core.PATIENCE
import de.schliweb.ringabell.core.export
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** [read] is null until the folder was read, or if that failed; [broken] is a file that stays unreadable. */
data class SyncState(
    val folder: String?, val read: LocalTime? = null, val others: Int = 0, val failed: Boolean = false, val broken: String? = null,
    /** A file that a newer RingABell wrote. */
    val newer: String? = null,
    /** A file that is sealed with a password this device does not have. */
    val locked: String? = null,
    /** A file that is not sealed though this device has a password: not read. */
    val unsealed: String? = null,
    /** Whether what this device writes is sealed. */
    val sealed: Boolean = false,
)

private class SharedFile(val uri: Uri, val name: String, val changed: Long, val device: String, val sealed: Boolean)

/**
 * The same reminders on several devices, through a folder that another app keeps
 * equal. Every device writes one file of its own with all it knows and reads the
 * others'. The files are only copies: what counts is in [ReminderStore]. An app
 * that puts an old copy back does no harm, the next run writes the file again.
 * With a password the files are sealed, and only sealed ones are read.
 */
object FolderSync {
    private const val FOLDER = "folder"
    private const val DEVICE = "device"
    private const val KEY = "key"
    private const val PERIODIC = 1
    private const val SOON = 2
    private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private val mutex = Mutex()
    private val current = MutableStateFlow(SyncState(null))
    val state: StateFlow<SyncState> = current

    private fun preferences(context: Context) = context.getSharedPreferences("sync", Context.MODE_PRIVATE)

    // The folder and the settings are closed until the first unlocking.
    private fun unlocked(context: Context) = context.getSystemService(UserManager::class.java).isUserUnlocked

    private fun folder(context: Context): Uri? =
        if (unlocked(context)) preferences(context).getString(FOLDER, null)?.let(Uri::parse) else null

    /** In the app's own storage, sealed by the system's key store. */
    private fun key(context: Context): FolderKey? = FolderKey.of(Vault.open(preferences(context).getString(KEY, null)))

    fun sealed(context: Context): Boolean = unlocked(context) && key(context) != null

    /** Null: no more. The files in the folder stay. */
    fun choose(context: Context, folder: Uri?) {
        val resolver = context.contentResolver
        folder(context)?.takeIf { it != folder }?.let {
            try {
                resolver.releasePersistableUriPermission(it, ACCESS)
            } catch (_: SecurityException) {
                // Already taken away.
            }
        }
        if (folder != null) resolver.takePersistableUriPermission(folder, ACCESS)
        preferences(context).edit().putString(FOLDER, folder?.toString()).apply()
        current.value = SyncState(folder?.let(::name), sealed = sealed(context))
        schedule(context)
    }

    /** What is wrong with a password. */
    enum class Refused { NO_FOLDER, OTHER_PASSWORD, UNREACHABLE }

    /**
     * Seals what goes into the folder with [password]; null: no more. Working out the key takes a moment.
     * Returns what is wrong, or null.
     */
    suspend fun protect(context: Context, password: String?): Refused? {
        val refused = withContext(Dispatchers.IO) {
            mutex.withLock {
                try {
                    val new = when {
                        password == null -> null
                        else -> {
                            val folder = folder(context) ?: return@withLock Refused.NO_FOLDER
                            // With the salt of the files that are there, so that all devices have the same key.
                            FolderKey.of(password, list(context, folder).filter { it.sealed }.mapNotNull { bytes(context, it.uri) })
                        }
                    }
                    preferences(context).edit().putString(KEY, new?.let { Vault.seal(it.toString()) }).commit()
                    null
                } catch (_: Locked) {
                    Refused.OTHER_PASSWORD
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    Log.w("RingABell", "folder not reachable", e)
                    Refused.UNREACHABLE
                }
            }
        }
        if (refused == null) run(context)
        return refused
    }

    private fun name(folder: Uri) =
        DocumentsContract.getTreeDocumentId(folder).substringAfter(':').ifEmpty { folder.lastPathSegment.orEmpty() }

    /** Looks for news now and then, the shortest time the system allows. */
    fun schedule(context: Context) {
        if (!unlocked(context)) return
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (folder(context) == null) {
            jobs.cancel(PERIODIC)
        } else if (jobs.getPendingJob(PERIODIC) == null) {
            jobs.schedule(job(context, PERIODIC).setPeriodic(JobInfo.getMinPeriodMillis()).setPersisted(true).build())
        }
    }

    /** After a change; a job, because the process may end at once. */
    fun soon(context: Context) {
        if (folder(context) == null) return
        context.getSystemService(JobScheduler::class.java)
            .schedule(job(context, SOON).setMinimumLatency(0).setOverrideDeadline(1_000).build())
    }

    private fun job(context: Context, id: Int) = JobInfo.Builder(id, ComponentName(context, SyncJob::class.java))

    suspend fun run(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val folder = folder(context) ?: return@withLock
            val key = key(context)
            try {
                val files = list(context, folder)
                val own = device(context)
                // This device's own file as well: after a reset, or with a copy of this device, it knows more than the device.
                val read = files.associateWith { read(context, it, key) }
                val late = System.currentTimeMillis() - PATIENCE.toMillis()
                fun named(what: Shared, old: Boolean = false) = read.filter { (file, result) ->
                    file.device != own && result === what && (!old || file.changed < late)
                }.keys.minOfOrNull { it.name }
                val theirs = read.values.filterIsInstance<Shared.Read>().flatMap { it.reminders }
                // The job this runs in ends when the change asks for the next one: the bell is silenced all the same.
                if (context.store.merge(theirs)) withContext(NonCancellable + Dispatchers.Main) { RingService.refresh(context) }
                // Removed on another device: the recording here goes as well.
                for (name in context.store.dropRecordings()) File(File(context.filesDir, "recordings"), name).delete()
                write(context, folder, files.filter { it.device == own }, own, key)
                val others = read.filter { (file, result) -> file.device != own && result is Shared.Read }.keys.map { it.device }.distinct().size
                current.value = SyncState(
                    name(folder), LocalTime.now(), others, broken = named(Shared.Broken, old = true), newer = named(Shared.Newer),
                    locked = named(Shared.Locked), unsealed = named(Shared.Unsealed), sealed = key != null,
                )
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w("RingABell", "folder not reachable", e)
                current.value = SyncState(name(folder), failed = true, sealed = key != null)
            }
        }
    }

    private fun device(context: Context): String {
        val preferences = preferences(context)
        return preferences.getString(DEVICE, null) ?: UUID.randomUUID().toString().replace("-", "").take(12).also {
            // On disk before a file has this name.
            preferences.edit().putString(DEVICE, it).commit()
        }
    }

    /** The devices' files: a device has two while it changes from one kind to the other. */
    private fun list(context: Context, folder: Uri): List<SharedFile> {
        val children =
            DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_LAST_MODIFIED)
        val cursor = context.contentResolver.query(children, columns, null, null, null) ?: throw FileNotFoundException()
        return cursor.use {
            buildList {
                while (it.moveToNext()) {
                    val name = it.getString(1).orEmpty()
                    val (device, sealed) = sharedFile(name) ?: continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(folder, it.getString(0))
                    add(SharedFile(uri, name, it.getLong(2), device, sealed))
                }
            }
        }
    }

    /** [Shared.Broken] if it cannot be read, perhaps because it is just being written: the next run sees it. */
    private fun read(context: Context, file: SharedFile, key: FolderKey?): Shared = try {
        (bytes(context, file.uri)?.let { shared(it, key) } ?: Shared.Broken).also {
            // Without anything of what is in it: it may be a reminder.
            if (it !is Shared.Read) Log.w("RingABell", "not read: ${file.name}: $it")
        }
    } catch (e: IOException) {
        Log.w("RingABell", "not readable: ${file.name}", e)
        Shared.Broken
    }

    private fun bytes(context: Context, uri: Uri): ByteArray? =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }

    /** [existing]: what this device has in the folder now. */
    private fun write(context: Context, folder: Uri, existing: List<SharedFile>, own: String, key: FolderKey?) {
        val text = export(context.store.reminders.value)
        val resolver = context.contentResolver
        val name = sharedName(own, key != null)
        val there = existing.firstOrNull { it.sealed == (key != null) }
        // Unchanged files are left alone, or the devices would wake each other for ever.
        val same = there?.let { bytes(context, it.uri) }?.let { if (key == null) it.contentEquals(text.toByteArray()) else key.holds(it, text) } == true
        if (!same) {
            val file = there?.uri ?: DocumentsContract.createDocument(
                resolver,
                DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder)),
                if (key == null) "application/json" else "application/octet-stream", name,
            ) ?: throw IOException("cannot create $name")
            (resolver.openOutputStream(file, "wt") ?: throw IOException("cannot write $name")).use {
                it.write(if (key == null) text.toByteArray() else key.seal(text))
            }
        }
        // What this device wrote in the other kind must not stay: it could be read, or is out of date.
        for (other in existing.filter { it.sealed != (key != null) }) DocumentsContract.deleteDocument(resolver, other.uri)
    }
}

class SyncJob : JobService() {
    private val scope = MainScope()
    private val running = mutableMapOf<Int, Job>()

    override fun onStartJob(parameters: JobParameters): Boolean {
        running[parameters.jobId] = scope.launch {
            FolderSync.run(applicationContext)
            jobFinished(parameters, false)
        }
        return true
    }

    override fun onStopJob(parameters: JobParameters): Boolean {
        running.remove(parameters.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
