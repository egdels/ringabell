// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.schliweb.ringabell.core.Days
import de.schliweb.ringabell.core.Draft
import de.schliweb.ringabell.core.Part
import de.schliweb.ringabell.core.Question
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", Locale.GERMAN)
val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)

/** What is known so far and the first open question. */
@Composable
fun DraftView(draft: Draft, onText: (String) -> Unit, onAnswer: (Draft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (draft.title.isNotBlank()) Text(draft.title, style = MaterialTheme.typography.bodyLarge)
        draft.questions.firstOrNull()?.let { Ask(draft, it, onText, onAnswer) }
    }
}

@Composable
private fun Ask(draft: Draft, question: Question, onText: (String) -> Unit, onAnswer: (Draft) -> Unit) {
    Text(
        when (question) {
            Question.What -> stringResource(R.string.ask_what)
            is Question.Day -> stringResource(R.string.ask_day)
            is Question.Half -> stringResource(R.string.ask_half)
            is Question.Time -> question.part?.let { stringResource(R.string.ask_time_part, name(it)) }
                ?: stringResource(R.string.ask_time)
        },
        color = MaterialTheme.colorScheme.primary,
    )
    when (question) {
        Question.What -> TypeText(onText)
        is Question.Day -> {
            question.options.forEach { date ->
                PlainButton(date.format(DAY)) { onAnswer(draft.withDays(Days.Once(date))) }
            }
            PickDay(stringResource(R.string.pick_day), draft.now.toLocalDate()) { onAnswer(draft.withDays(Days.Once(it))) }
        }
        is Question.Half -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            question.options.forEach { time ->
                PlainButton(time.format(TIME)) { onAnswer(draft.withHalf(question.index, time)) }
            }
        }
        is Question.Time -> PickTime(stringResource(R.string.pick_time), start(question.part)) { onAnswer(draft.withTime(it)) }
    }
}

@Composable
private fun TypeText(onText: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    OutlinedTextField(text, { text = it })
    MainButton(stringResource(R.string.ok), enabled = text.isNotBlank()) { onText(text) }
}

@Composable
private fun name(part: Part) = stringResource(
    when (part) {
        Part.MORNING -> R.string.morning
        Part.FORENOON -> R.string.forenoon
        Part.NOON -> R.string.noon
        Part.AFTERNOON -> R.string.afternoon
        Part.EVENING -> R.string.evening
        Part.NIGHT -> R.string.night
    },
)

/** Only where the clock starts, never an answer by itself. */
private fun start(part: Part?): LocalTime = LocalTime.of(
    when (part) {
        Part.MORNING -> 8
        Part.FORENOON -> 10
        Part.NOON, null -> 12
        Part.AFTERNOON -> 15
        Part.EVENING -> 19
        Part.NIGHT -> 22
    },
    0,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickDay(label: String, start: LocalDate, onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PlainButton(label) { open = true }
    if (!open) return
    val state = rememberDatePickerState(start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            MainButton(stringResource(R.string.ok)) {
                open = false
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
            }
        },
        dismissButton = { PlainButton(stringResource(R.string.cancel)) { open = false } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickTime(label: String, start: LocalTime, onPick: (LocalTime) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PlainButton(label) { open = true }
    if (!open) return
    val state = rememberTimePickerState(start.hour, start.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            MainButton(stringResource(R.string.ok)) {
                open = false
                onPick(LocalTime.of(state.hour, state.minute))
            }
        },
        dismissButton = { PlainButton(stringResource(R.string.cancel)) { open = false } },
        text = { TimePicker(state) },
    )
}
