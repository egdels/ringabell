// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Over the lock screen while something rings or waits. */
class RingActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Tongue.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // The keys at the side change what rings, not the music.
        volumeControlStream = AudioManager.STREAM_ALARM
        enableEdgeToEdge()
        setContent {
            val reminders by store.reminders.collectAsStateWithLifecycle()
            val waiting = reminders.filter { it.waiting }
            LaunchedEffect(waiting.isEmpty()) { if (waiting.isEmpty()) finish() }
            Look {
                Scaffold { edges ->
                    Column(
                        Modifier.fillMaxSize().padding(edges).verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(48.dp),
                    ) {
                        for (reminder in waiting) {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                Text(
                                    reminder.due?.format(formats.time).orEmpty(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.displayMedium,
                                )
                                Text(reminder.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineLarge)
                                Button(
                                    { AnswerReceiver.finish(this@RingActivity, reminder.id, reminder.due) },
                                    Modifier.fillMaxWidth().height(80.dp),
                                    shape = MaterialTheme.shapes.medium,
                                ) { Text(stringResource(R.string.done), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall) }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    for ((minutes, text) in listOf(10 to R.string.later_10, 60 to R.string.later_60)) {
                                        PlainButton(stringResource(text), Modifier.weight(1f).height(64.dp)) {
                                            AnswerReceiver.later(this@RingActivity, reminder.id, minutes, reminder.due)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
