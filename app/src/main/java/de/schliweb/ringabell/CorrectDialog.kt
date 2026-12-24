// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.schliweb.ringabell.core.Days
import de.schliweb.ringabell.core.Schedule
import java.time.LocalDateTime

/** Puts right what was misheard: the title, the day unless it repeats, and the times. */
@Composable
fun CorrectDialog(title: String, schedule: Schedule, onDismiss: () -> Unit, onSave: (String, Schedule) -> Unit) {
    var newTitle by remember { mutableStateOf(title) }
    var new by remember { mutableStateOf(schedule) }
    val over = new != schedule && new.next(LocalDateTime.now()) == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.correct)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
                Caption(stringResource(R.string.field_what))
                OutlinedTextField(newTitle, { newTitle = it })
                val days = new.days
                if (days is Days.Once) {
                    Caption(stringResource(R.string.field_day))
                    PickDay(days.date.format(formats.day), days.date) { new = new.copy(days = Days.Once(it)) }
                }
                Caption(stringResource(R.string.field_time))
                new.times.forEachIndexed { index, time ->
                    PickTime(time.format(formats.time), time) { picked ->
                        val times = new.times.mapIndexed { i, old -> if (i == index) picked else old }
                        new = new.copy(times = times.distinct().sorted())
                    }
                }
                if (days !is Days.Once) Caption(stringResource(R.string.repeats_fixed))
                if (over) Text(stringResource(R.string.over), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            MainButton(stringResource(R.string.save), enabled = newTitle.isNotBlank() && !over) { onSave(newTitle, new) }
        },
        dismissButton = { PlainButton(stringResource(R.string.cancel), onClick = onDismiss) },
    )
}
