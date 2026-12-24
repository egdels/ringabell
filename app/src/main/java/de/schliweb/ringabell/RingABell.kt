// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.app.Application
import android.content.Context
import android.content.res.Configuration

class RingABell : Application() {
    lateinit var store: ReminderStore
        private set

    /** Texts that the system keeps. */
    fun rename() {
        SpeakWidget.refresh(this)
        Notices.createChannels(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rename()
    }

    override fun onCreate() {
        super.onCreate()
        rename()
        store = ReminderStore(this) {
            Alarms.set(this)
            FolderSync.soon(this)
        }
        store.nameAll()
        // Every start of the process sets the alarm again, whatever happened to it.
        Alarms.set(this)
        FolderSync.schedule(this)
    }
}

val Context.store: ReminderStore get() = (applicationContext as RingABell).store
