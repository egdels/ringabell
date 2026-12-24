// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.schliweb.ringabell.core.Days
import de.schliweb.ringabell.core.Entry
import de.schliweb.ringabell.core.Section
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One item of the list on the main screen. */
sealed interface Line {
    val key: String

    data class Header(val section: Section, val count: Int) : Line {
        override val key get() = "header $section"
    }

    /** Said aloud, so that nobody wonders whether something is missing. */
    data class Nothing(val section: Section) : Line {
        override val key get() = "nothing $section"
    }

    data class Item(val section: Section, val entry: Entry) : Line {
        override val key get() = if (entry.next) "${entry.reminder.id}" else "${entry.reminder.id} ${entry.time}"
    }
}

/** Today and tomorrow are always there, the others only with something in them. */
fun lines(agenda: Map<Section, List<Entry>>, showDone: Boolean): List<Line> = buildList {
    for ((section, entries) in agenda) {
        val day = section == Section.TODAY || section == Section.TOMORROW
        if (entries.isEmpty() && !day) continue
        add(Line.Header(section, entries.size))
        if (entries.isEmpty()) add(Line.Nothing(section))
        if (section != Section.DONE || showDone) entries.forEach { add(Line.Item(section, it)) }
    }
}

@Composable
fun HeaderView(line: Line.Header, today: LocalDate, showDone: Boolean, onDone: () -> Unit) {
    val text = when (line.section) {
        Section.ASKS -> stringResource(R.string.section_asks)
        Section.NOW -> stringResource(R.string.section_now)
        Section.TODAY -> stringResource(R.string.section_today, today.format(LONG_DAY))
        Section.TOMORROW -> stringResource(R.string.section_tomorrow, today.plusDays(1).format(LONG_DAY))
        Section.LATER -> stringResource(R.string.section_later)
        Section.DONE ->
            stringResource(if (showDone) R.string.section_done_open else R.string.section_done, line.count)
    }
    val modifier = Modifier.fillMaxWidth().semantics { heading() }
    Caption(
        text,
        // Enough to hit it with a finger, where it is a button.
        if (line.section == Section.DONE) modifier.clickable(onClick = onDone).padding(16.dp, 16.dp, 16.dp, 12.dp)
        else modifier.padding(16.dp, 16.dp, 16.dp, 6.dp),
    )
}

/** The ground below one line; those of a section look like one, with round corners at its ends. */
@Composable
fun Area(first: Boolean, last: Boolean, now: Boolean = false, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val top = if (first) ROUND else 0.dp
    val bottom = if (last) ROUND else 0.dp
    val colours = MaterialTheme.colorScheme
    val ground = Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(if (now) colours.secondaryContainer else colours.surfaceContainer)
    Column(
        (if (onClick != null) ground.clickable(onClick = onClick) else ground).padding(16.dp, 12.dp),
        Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
fun NothingView(line: Line.Nothing) = Text(
    stringResource(if (line.section == Section.TODAY) R.string.nothing_today else R.string.nothing_tomorrow),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Time and title, and what is special about it. */
@Composable
fun EntryView(line: Line.Item, today: LocalDate) {
    val entry = line.entry
    val reminder = entry.reminder
    val done = line.section == Section.DONE
    val time = entry.time?.format(TIME).orEmpty()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val notes = listOfNotNull(
        if (line.section == Section.LATER) stringResource(R.string.day_time, entry.time?.format(SHORT_DAY).orEmpty(), time) else null,
        when {
            !entry.next -> stringResource(R.string.again)
            reminder.later != null -> stringResource(R.string.put_off)
            else -> null
        },
        if (!done && entry.next && reminder.schedule?.days !is Days.Once) stringResource(R.string.repeats) else null,
        // It may ring since yesterday.
        entry.time?.takeIf { line.section == Section.NOW && it.toLocalDate() != today }?.format(DAY),
    )
    Row {
        if (line.section != Section.LATER) {
            Text(if (done) "✓" else time, Modifier.widthIn(min = if (done) 32.dp else 64.dp), color = muted, style = MaterialTheme.typography.bodyLarge)
        }
        Column {
            Text(
                reminder.title.ifBlank { reminder.sentence },
                color = if (done) muted else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge,
            )
            if (notes.isNotEmpty()) Caption(notes.joinToString(" · "))
        }
    }
}

private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)
private val SHORT_DAY = DateTimeFormatter.ofPattern("EE d. MMMM yyyy", Locale.GERMAN)
