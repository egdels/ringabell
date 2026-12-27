// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.content.Context

/** Whether a ringing reminder also says what was said. Off until somebody wants it: others would hear it too. */
object Voice {
    private const val ON = "on"

    // Where the alarms are: readable before the first unlocking.
    private fun preferences(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences("voice", Context.MODE_PRIVATE)

    fun on(context: Context): Boolean = preferences(context).getBoolean(ON, false)

    fun set(context: Context, on: Boolean) = preferences(context).edit().putBoolean(ON, on).apply()
}
