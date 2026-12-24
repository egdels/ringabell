// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** Something in the phone's settings that keeps a reminder from being noticed, and where to change it. */
class Obstacle(val text: Int, val fix: Intent)

fun obstacles(context: Context): List<Obstacle> = buildList {
    val notifications = context.getSystemService(NotificationManager::class.java)
    val app = Uri.parse("package:${context.packageName}")
    if (!notifications.areNotificationsEnabled()) {
        val fix = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        add(Obstacle(R.string.no_notifications, fix.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)))
    }
    if (Build.VERSION.SDK_INT >= 34 && !notifications.canUseFullScreenIntent()) {
        add(Obstacle(R.string.no_full_screen, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app)))
    }
    if (Build.VERSION.SDK_INT >= 31 && !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
        add(Obstacle(R.string.no_exact_alarms, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app)))
    }
    if (context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
        add(Obstacle(R.string.no_volume, Intent(Settings.ACTION_SOUND_SETTINGS)))
    }
}
