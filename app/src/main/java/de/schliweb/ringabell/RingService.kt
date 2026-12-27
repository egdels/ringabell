// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Rings for one minute. The next time is already set when it starts, so it may end at any moment. */
class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private var looking: Job? = null
    private lateinit var bell: Bell
    private lateinit var awake: PowerManager.WakeLock
    private val quiet = Runnable { stopSelf() }

    override fun onCreate() {
        super.onCreate()
        bell = Bell(this)
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RingABell:ring")
        awake.setReferenceCounted(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The latest first: it is the one that has just begun.
        val reminder = store.reminders.value.filter { it.waiting }.maxByOrNull { it.due ?: it.said }
        if (reminder == null) {
            // Answered or removed in the meantime. The system insists on a notification all the same.
            show(Notices.NOTHING, Notices.nothing(this))
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        show(reminder.id, Notices.of(this, reminder))
        Notices.sync(this, except = reminder.id)
        awake.acquire(RING_MILLIS + 5_000)
        bell.stop()
        // Its recording is in the storage that opens with the first unlocking: before that the bell rings alone.
        bell.start(
            reminder.recording?.takeIf { Voice.on(this) }?.let { File(File(filesDir, "recordings"), it) },
            // Only what it is about, not "tomorrow at three".
            reminder.titleSaid(),
        )
        handler.removeCallbacks(quiet)
        handler.postDelayed(quiet, RING_MILLIS)
        // Perhaps somebody has already answered on another device.
        looking?.cancel()
        looking = scope.launch {
            while (true) {
                FolderSync.run(applicationContext)
                delay(5_000)
            }
        }
        return START_NOT_STICKY
    }

    private fun show(id: Int, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(id, notification)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        handler.removeCallbacks(quiet)
        bell.stop()
        if (awake.isHeld) awake.release()
        // What is not answered stays visible.
        stopForeground(STOP_FOREGROUND_DETACH)
        Notices.sync(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val RING_MILLIS = 60_000L

        fun start(context: Context) {
            // The alarm keeps the phone awake only until its receiver returns; the service starts after that.
            val awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RingABell:start")
            awake.acquire(10_000)
            try {
                context.startForegroundService(Intent(context, RingService::class.java))
            } catch (e: RuntimeException) {
                Log.e("RingABell", "service may not start, the system rings", e)
                Notices.sync(context, loud = true)
            }
        }

        /** Another device may have answered: quiet if nothing is left to ring for. */
        fun refresh(context: Context) {
            if (context.store.reminders.value.none { it.waiting }) answered(context) else Notices.sync(context)
        }

        /** Any answer ends the noise; what else waits stays visible and rings again. */
        fun answered(context: Context) {
            if (!context.stopService(Intent(context, RingService::class.java))) Notices.sync(context)
        }
    }
}
