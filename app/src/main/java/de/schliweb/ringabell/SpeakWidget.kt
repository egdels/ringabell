// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.UserManager
import android.widget.RemoteViews

/** A button on the home screen: one tap, and RingABell listens. */
class SpeakWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = show(context, manager, ids)

    companion object {
        private fun show(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val speak = PendingIntent.getActivity(
                context, 0, Intent(context, SpeakActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val views = RemoteViews(context.packageName, R.layout.widget)
            // The home screen would take the language of the phone.
            views.setTextViewText(R.id.speak_text, Tongue.wrap(context).getString(R.string.speak))
            views.setOnClickPendingIntent(R.id.speak, speak)
            manager.updateAppWidget(ids, views)
        }

        /** Android forgets what the button does when the app is stopped by force; opening the app repairs it. */
        fun refresh(context: Context) {
            if (context.getSystemService(UserManager::class.java)?.isUserUnlocked != true) return
            val manager = context.getSystemService(AppWidgetManager::class.java) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, SpeakWidget::class.java))
            if (ids.isNotEmpty()) show(context, manager, ids)
        }

        fun canBeAdded(context: Context): Boolean = takesWidgets(context) || takesShortcuts(context)

        /** The home screen asks whether and where. Some take no widgets from apps, but shortcuts. */
        fun add(context: Context) {
            if (takesWidgets(context)) {
                context.getSystemService(AppWidgetManager::class.java)
                    ?.requestPinAppWidget(ComponentName(context, SpeakWidget::class.java), null, null)
                return
            }
            val shortcut = ShortcutInfo.Builder(context, "speak")
                .setShortLabel(Tongue.wrap(context).getString(R.string.speak))
                .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
                .setIntent(Intent(Intent.ACTION_VIEW, null, context, SpeakActivity::class.java))
                .build()
            context.getSystemService(ShortcutManager::class.java)?.requestPinShortcut(shortcut, null)
        }

        private fun takesWidgets(context: Context) =
            context.getSystemService(AppWidgetManager::class.java)?.isRequestPinAppWidgetSupported == true

        private fun takesShortcuts(context: Context) =
            context.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true
    }
}

/**
 * Invisible: opens the app and has it listen. Not exported, unlike the app's
 * screen, so that no other app can switch the microphone on.
 */
class SpeakActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wanted = true
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    companion object {
        private var wanted = false

        /** Whether to listen now; true only once for every tap. */
        fun take(): Boolean = wanted.also { wanted = false }
    }
}
