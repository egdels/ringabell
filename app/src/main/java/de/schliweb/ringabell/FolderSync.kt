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
import de.schliweb.ringabell.core.Newer
import de.schliweb.ringabell.core.PATIENCE
import de.schliweb.ringabell.core.Reminder
import de.schliweb.ringabell.core.export
import de.schliweb.ringabell.core.imported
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
)

private class SharedFile(val uri: Uri, val name: String, val changed: Long)

/**
 * The same reminders on several devices, through a folder that another app keeps
 * equal. Every device writes one file of its own with all it knows and reads the
 * others'. The files are only copies: what counts is in [ReminderStore]. An app
 * that puts an old copy back does no harm, the next run writes the file again.
 */
object FolderSync {
    private const val FOLDER = "folder"
    private const val DEVICE = "device"
    private const val PERIODIC = 1
    private const val SOON = 2
    private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val FILE = Regex("ringabell-([0-9a-f]{12})\\.json")

    private val mutex = Mutex()
    private val current = MutableStateFlow(SyncState(null))
    val state: StateFlow<SyncState> = current

    private fun preferences(context: Context) = context.getSharedPreferences("sync", Context.MODE_PRIVATE)

    // The folder and the settings are closed until the first unlocking.
    private fun unlocked(context: Context) = context.getSystemService(UserManager::class.java).isUserUnlocked

    private fun folder(context: Context): Uri? =
        if (unlocked(context)) preferences(context).getString(FOLDER, null)?.let(Uri::parse) else null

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
        current.value = SyncState(folder?.let(::name))
        schedule(context)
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
            try {
                val files = list(context, folder)
                val own = device(context)
                val newer = mutableListOf<String>()
                val read = files.mapValues { (_, file) -> read(context, file) { newer.add(file.name) } }
                // This device's own file as well: after a reset, or with a copy of this device, it knows more than the device.
                val theirs = read.values.filterNotNull()
                val late = System.currentTimeMillis() - PATIENCE.toMillis()
                val broken = files.filter { (device, file) ->
                    device != own && read[device] == null && file.name !in newer && file.changed < late
                }.values.minOfOrNull { it.name }
                // The job this runs in ends when the change asks for the next one: the bell is silenced all the same.
                if (context.store.merge(theirs.flatten())) withContext(NonCancellable + Dispatchers.Main) { RingService.refresh(context) }
                // Removed on another device: the recording here goes as well.
                for (name in context.store.dropRecordings()) File(File(context.filesDir, "recordings"), name).delete()
                write(context, folder, files[own]?.uri, "ringabell-$own.json")
                val others = read.count { (device, reminders) -> device != own && reminders != null }
                current.value = SyncState(name(folder), LocalTime.now(), others, broken = broken, newer = newer.minOrNull())
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w("RingABell", "folder not reachable", e)
                current.value = SyncState(name(folder), failed = true)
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

    /** The devices' files by device. */
    private fun list(context: Context, folder: Uri): Map<String, SharedFile> {
        val children =
            DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_LAST_MODIFIED)
        val cursor = context.contentResolver.query(children, columns, null, null, null) ?: throw FileNotFoundException()
        return cursor.use {
            buildMap {
                while (it.moveToNext()) {
                    val device = FILE.matchEntire(it.getString(1).orEmpty())?.groupValues?.get(1) ?: continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(folder, it.getString(0))
                    put(device, SharedFile(uri, it.getString(1), it.getLong(2)))
                }
            }
        }
    }

    /** Null if it cannot be read, perhaps because it is just being written: the next run sees it. */
    private fun read(context: Context, file: SharedFile, onNewer: () -> Unit): List<Reminder>? = try {
        text(context, file.uri)?.let(::imported)
    } catch (e: IOException) {
        Log.w("RingABell", "not readable: ${file.name}", e)
        null
    } catch (e: Newer) {
        Log.w("RingABell", "from a newer RingABell: ${file.name}")
        onNewer()
        null
    } catch (e: IllegalArgumentException) {
        // Without the text of the failure: it may quote a reminder.
        Log.w("RingABell", "not understood: ${file.name}: ${e.javaClass.name}")
        null
    }

    private fun text(context: Context, uri: Uri): String? =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }

    private fun write(context: Context, folder: Uri, existing: Uri?, name: String) {
        val text = export(context.store.reminders.value)
        // Unchanged files are left alone, or the devices would wake each other for ever.
        if (existing != null && text(context, existing) == text) return
        val resolver = context.contentResolver
        val file = existing ?: DocumentsContract.createDocument(
            resolver,
            DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder)),
            "application/json", name,
        ) ?: throw IOException("cannot create $name")
        (resolver.openOutputStream(file, "wt") ?: throw IOException("cannot write $name")).use {
            it.write(text.toByteArray())
        }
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
