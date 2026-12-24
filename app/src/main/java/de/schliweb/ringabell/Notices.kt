// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import de.schliweb.ringabell.core.Reminder
import java.time.format.DateTimeFormatter

/** One notification for every reminder that waits for an answer. */
object Notices {
    /** The service makes the sound. */
    private const val QUIET = "ringing"

    /** The system makes the sound, for when the service may not start. */
    private const val LOUD = "ringing-by-system"

    fun createChannels(context: Context) {
        val quiet = NotificationChannel(QUIET, context.getString(R.string.channel), NotificationManager.IMPORTANCE_HIGH)
        quiet.setSound(null, null)
        val loud = NotificationChannel(LOUD, context.getString(R.string.channel_loud), NotificationManager.IMPORTANCE_HIGH)
        val alarm = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        loud.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), alarm)
        loud.enableVibration(true)
        for (channel in listOf(quiet, loud)) channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(quiet, loud))
    }

    /** For a service that starts and finds nothing to ring for; reminders count from 1. */
    const val NOTHING = Int.MAX_VALUE

    fun nothing(context: Context): Notification =
        Notification.Builder(context, QUIET).setSmallIcon(R.drawable.ic_bell).build()

    fun of(context: Context, reminder: Reminder, loud: Boolean = false): Notification {
        val screen = PendingIntent.getActivity(
            context, 1, Intent(context, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(text: String, minutes: Int) =
            Notification.Action.Builder(null, text, AnswerReceiver.intent(context, reminder.id, minutes)).build()
        return Notification.Builder(context, if (loud) LOUD else QUIET)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(reminder.title)
            .setContentText(reminder.due?.format(TIME))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .addAction(action(context.getString(R.string.done), 0))
            .addAction(action(context.getString(R.string.later_10), 10))
            .addAction(action(context.getString(R.string.later_60), 60))
            .build()
            .apply { if (loud) flags = flags or Notification.FLAG_INSISTENT }
    }

    /** Shows what waits and takes away what does not; [except] is shown by the service. */
    fun sync(context: Context, except: Int? = null, loud: Boolean = false) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val waiting = context.store.reminders.value.filter { it.waiting }
        val shown = manager.activeNotifications.map { it.id }.toSet()
        for (id in shown - waiting.map { it.id }.toSet()) manager.cancel(id)
        for (reminder in waiting) if (reminder.id != except) manager.notify(reminder.id, of(context, reminder, loud))
    }

    val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
}
