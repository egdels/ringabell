// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import de.schliweb.ringabell.core.Reminder
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** One alarm of the system for the reminder that rings next. */
object Alarms {
    /** One at a time: two changes at once must not leave the alarm of the earlier one. */
    @Synchronized
    fun set(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val ring = PendingIntent.getBroadcast(
            context, 0, Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val now = Instant.now()
        val next = context.store.reminders.value.mapNotNull { it.wake(now, ZoneId.systemDefault()) }.minOrNull()
        if (next == null) {
            manager.cancel(ring)
            return
        }
        val at = next.toEpochMilli()
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            // The kind of alarm that neither Doze nor battery saving moves.
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), ring)
        } catch (e: SecurityException) {
            // Exact alarms were taken away (Android 12): late is better than never.
            Log.w("RingABell", "no exact alarms", e)
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, ring)
        }
    }
}

/** It is time. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // The next ringing is saved and set before anything here can fail.
        if (context.store.ring(Instant.now(), ZoneId.systemDefault())) RingService.start(context) else Alarms.set(context)
    }
}

/** Restart, update, another time or time zone: the alarm has to be set again. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Alarms.set(context)
}

/** "Erledigt" and "Später" from the notification. */
class AnswerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(ID, -1)
        val minutes = intent.getIntExtra(MINUTES, 0)
        val due = intent.getStringExtra(DUE)?.let(LocalDateTime::parse)
        if (minutes > 0) later(context, id, minutes, due) else finish(context, id, due)
    }

    companion object {
        private const val ID = "id"
        private const val MINUTES = "minutes"
        private const val DUE = "due"

        /** [due]: what the one who answers has seen. A second tap, or one after another device answered, changes nothing. */
        fun finish(context: Context, id: Int, due: LocalDateTime?) {
            context.store.update(id) { it.finished(Instant.now(), ZoneId.systemDefault(), due) }
            RingService.answered(context)
        }

        fun later(context: Context, id: Int, minutes: Int, due: LocalDateTime?) {
            context.store.update(id) { it.putOff(Instant.now(), Duration.ofMinutes(minutes.toLong()), due) }
            RingService.answered(context)
        }

        /** [minutes] 0: done. */
        fun intent(context: Context, reminder: Reminder, minutes: Int): PendingIntent = PendingIntent.getBroadcast(
            context, reminder.id * 100 + minutes,
            Intent(context, AnswerReceiver::class.java).putExtra(ID, reminder.id).putExtra(MINUTES, minutes)
                .putExtra(DUE, reminder.due?.toString()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
