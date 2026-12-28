// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.schliweb.ringabell.core.Section
import de.schliweb.ringabell.core.agenda
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Tongue.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Look { ListenScreen() }
        }
    }
}

@Composable
private fun ListenScreen(model: ListenViewModel = viewModel()) {
    val context = LocalContext.current
    var refused by remember { mutableStateOf(false) }
    var obstacles by remember { mutableStateOf(emptyList<Obstacle>()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        refused = granted[Manifest.permission.RECORD_AUDIO] == false
        obstacles = obstacles(context)
        if (granted[Manifest.permission.RECORD_AUDIO] == true) model.start()
    }
    fun speak() {
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) return model.start()
        ask.launch(
            listOfNotNull(
                Manifest.permission.RECORD_AUDIO,
                if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null,
            ).toTypedArray(),
        )
    }
    val reminders by model.reminders.collectAsStateWithLifecycle()
    // Changes with the minute, and at once with a reminder.
    var minute by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            minute = LocalDateTime.now()
            delay(60_000 - System.currentTimeMillis() % 60_000)
        }
    }
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val lines = remember(reminders, minute, showDone) {
        lines(agenda(reminders, LocalDateTime.now(), ZoneId.systemDefault()), showDone)
    }
    val sync by FolderSync.state.collectAsStateWithLifecycle()
    // What was just spoken has to be seen: it may ask something, or be wrong.
    val list = rememberLazyListState()
    val latest = lines.indexOfFirst { it is Line.Item && it.entry.next && it.entry.reminder.id == model.latest }
    LaunchedEffect(model.latest, latest >= 0) {
        if (latest < 0) return@LaunchedEffect
        open = model.latest
        val notices = listOf(context.store.unreadable, sync.failed, sync.broken != null, sync.newer != null).count { it }
        list.scrollToItem(obstacles.size + notices + latest)
    }
    // The list holds on to what it shows, so what starts to ring, or a warning, would stay hidden above it.
    val waiting = reminders.count { it.waiting }
    LaunchedEffect(waiting) { if (waiting > 0) list.scrollToItem(0) }
    LaunchedEffect(sync.failed, sync.broken, sync.newer) {
        if (sync.failed || sync.broken != null || sync.newer != null) list.scrollToItem(0)
    }
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    var devices by rememberSaveable { mutableStateOf(false) }
    var languages by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        obstacles = obstacles(context)
        minute = LocalDateTime.now()
        model.sync()
        if (SpeakActivity.take()) {
            page = null
            devices = false
            languages = false
            speak()
        }
        onPauseOrDispose {}
    }
    if (model.listening) KeepScreenOn()
    page?.let { PageDialog(it) { page = null } }
    if (devices) DevicesDialog(model) { devices = false }
    if (languages) LanguageDialog { languages = false }
    Scaffold(topBar = { TopBar({ devices = true }, { languages = true }) { page = it } }) { edges ->
        Column(
            Modifier.fillMaxSize().padding(edges).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { if (model.listening) model.stop() else speak() },
                enabled = model.listening || !model.busy,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    stringResource(if (model.listening) R.string.stop else R.string.speak),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (refused) Notice(stringResource(R.string.microphone_refused))
            model.error?.let { Notice(stringResource(R.string.failed, it)) }
            if (model.busy) Text(model.text.ifEmpty { "…" }, style = MaterialTheme.typography.titleLarge)
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
                items(obstacles) { obstacle ->
                    Column(Modifier.padding(bottom = 8.dp)) {
                        Notice(stringResource(obstacle.text)) {
                            PlainButton(stringResource(R.string.change)) { context.startActivity(obstacle.fix) }
                        }
                    }
                }
                if (context.store.unreadable) {
                    item { Notice(stringResource(R.string.unreadable)) }
                }
                if (sync.failed) {
                    item {
                        Notice(stringResource(R.string.sync_failed)) {
                            PlainButton(stringResource(R.string.change)) { devices = true }
                        }
                    }
                }
                sync.broken?.let { file ->
                    item { Notice(stringResource(R.string.sync_broken, file)) }
                }
                sync.newer?.let { file ->
                    item { Notice(stringResource(R.string.sync_newer, file)) }
                }
                itemsIndexed(lines, key = { _, line -> line.key }) { index, line ->
                    // One area for each section, though the list builds every line alone.
                    val first = lines.getOrNull(index - 1) is Line.Header
                    val last = lines.getOrNull(index + 1).let { it == null || it is Line.Header }
                    when (line) {
                        is Line.Header -> HeaderView(line, minute.toLocalDate(), showDone) { showDone = !showDone }
                        is Line.Nothing -> Area(first, last) { NothingView(line) }
                        is Line.Item -> {
                            val reminder = line.entry.reminder
                            val foldable = line.section in FOLDABLE
                            val unfolded = open == reminder.id
                            Area(
                                first, last, now = line.section == Section.NOW,
                                onClick = if (foldable && line.entry.next) ({ open = if (unfolded) null else reminder.id }) else null,
                            ) {
                                if (line.section != Section.ASKS) EntryView(line, minute.toLocalDate())
                                if (line.entry.next && (!foldable || unfolded)) ReminderRow(line, model)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** What rings or asks something always shows its buttons. */
private val FOLDABLE = setOf(Section.TODAY, Section.TOMORROW, Section.LATER, Section.DONE)

/** Nobody touches the screen while speaking. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(onDevices: () -> Unit, onLanguage: () -> Unit, onPage: (Page) -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
        actions = {
            IconButton({ open = true }) {
                Icon(painterResource(R.drawable.ic_more), stringResource(R.string.menu))
            }
            DropdownMenu(open, { open = false }) {
                if (SpeakWidget.canBeAdded(context)) {
                    DropdownMenuItem({ Text(stringResource(R.string.add_widget)) }, {
                        open = false
                        SpeakWidget.add(context)
                    })
                }
                var voice by remember { mutableStateOf(Voice.on(context)) }
                DropdownMenuItem(
                    { Text(stringResource(R.string.voice)) },
                    {
                        voice = !voice
                        Voice.set(context, voice)
                    },
                    trailingIcon = { Checkbox(voice, null) },
                )
                DropdownMenuItem({ Text(stringResource(R.string.sync_title)) }, {
                    open = false
                    onDevices()
                })
                DropdownMenuItem({ Text(stringResource(R.string.menu_language)) }, {
                    open = false
                    onLanguage()
                })
                for (page in Page.entries) {
                    DropdownMenuItem({ Text(stringResource(page.title)) }, {
                        open = false
                        onPage(page)
                    })
                }
            }
        },
    )
}

@Composable
private fun ReminderRow(line: Line.Item, model: ListenViewModel) {
    val reminder = line.entry.reminder
    var removing by remember { mutableStateOf(false) }
    var correcting by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (reminder.schedule == null && reminder.done == null) {
            if (reminder.sentence.isBlank()) Text(stringResource(R.string.nothing_understood))
            DraftView(model.draft(reminder), { model.typed(reminder, it) }) { model.understood(reminder.id, it) }
        }
        if (reminder.sentence.isNotBlank() && reminder.done == null) Caption(stringResource(R.string.heard, reminder.sentence))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (reminder.schedule != null && reminder.done == null) {
                val done = stringResource(R.string.done)
                if (line.section == Section.NOW) MainButton(done) { model.finish(reminder) } else PlainButton(done) { model.finish(reminder) }
                PlainButton(stringResource(R.string.correct)) { correcting = true }
            }
            if (reminder.recording != null) {
                val heard = model.playing == reminder.id
                val text = if (heard && !model.playingTitle) R.string.stop_playing else R.string.play
                PlainButton(stringResource(text), enabled = !model.busy) { model.play(reminder) }
                // What the bell says of it, once the recogniser has found it in the recording.
                if (reminder.titleSaid() != null && reminder.done == null) {
                    val title = if (heard && model.playingTitle) R.string.stop_playing else R.string.play_title
                    PlainButton(stringResource(title), enabled = !model.busy) { model.play(reminder, title = true) }
                }
            }
            PlainButton(stringResource(R.string.remove)) { removing = true }
        }
    }
    val schedule = reminder.schedule
    if (correcting && schedule != null) {
        CorrectDialog(reminder.title, schedule, { correcting = false }) { title, new ->
            correcting = false
            model.correct(reminder, title, new)
        }
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(R.string.remove_question)) },
            text = { Text(reminder.title.ifBlank { reminder.sentence }) },
            confirmButton = {
                MainButton(stringResource(R.string.remove)) {
                    removing = false
                    model.remove(reminder)
                }
            },
            dismissButton = { PlainButton(stringResource(R.string.cancel)) { removing = false } },
        )
    }
}
