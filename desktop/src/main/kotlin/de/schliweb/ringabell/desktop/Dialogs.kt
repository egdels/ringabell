// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.SHORTEST_PASSWORD
import de.schliweb.ringabell.core.Days
import de.schliweb.ringabell.core.Reminder
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Desktop
import java.awt.Dimension
import java.awt.event.KeyEvent
import java.nio.file.Files
import java.text.ParseException
import java.time.LocalDateTime
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JEditorPane
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextField
import javax.swing.KeyStroke
import javax.swing.event.HyperlinkEvent

/** A small window that asks something: a heading, its parts, what is wrong with them, and buttons. */
class Sheet(owner: JFrame, title: String) : JDialog(owner, title, true) {
    private val all = JPanel(Stack(gap = 14, width = 400))
    private val problem = words("", colour = colours.error)

    init {
        all.border = space(16, 24, 20)
        all.add(heading(title))
        contentPane.add(all, BorderLayout.CENTER)
        isResizable = false
        defaultCloseOperation = DISPOSE_ON_CLOSE
        rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
        rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
        rootPane.registerKeyboardAction(
            { dispose() }, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW,
        )
    }

    fun part(part: Component) {
        all.add(part)
    }

    fun part(name: String, part: Component) = part(column(4).apply {
        add(caption(name))
        add(part)
    })

    /** The last one is what Enter does. */
    fun buttons(vararg buttons: JButton) {
        problem.isVisible = false
        all.add(problem)
        all.add(row(*buttons, end = true))
        rootPane.defaultButton = buttons.last()
    }

    fun wrong(text: String) {
        problem.text = text
        problem.isVisible = true
        pack()
    }

    fun open() {
        pack()
        setLocationRelativeTo(owner)
        isVisible = true
    }
}

/** The title, the day unless it repeats, and the times. */
fun correct(owner: JFrame, app: App, reminder: Reminder) {
    val sheet = correction(owner, app, reminder) ?: return
    sheet.open()
}

internal fun correction(owner: JFrame, app: App, reminder: Reminder): Sheet? {
    val schedule = reminder.schedule ?: return null
    val title = JTextField(reminder.title)
    val day = (schedule.days as? Days.Once)?.let { DayField(it.date) }
    val times = schedule.times.map(::TimeField)
    val sheet = Sheet(owner, say("Korrigieren", "Correct"))
    sheet.part(say("Woran", "What"), title)
    day?.let { sheet.part(say("Tag", "Day"), it.view) }
    sheet.part(if (times.size == 1) say("Uhrzeit", "Time") else say("Uhrzeiten", "Times"), row(*times.map { it.view }.toTypedArray()))
    if (day == null) {
        sheet.part(caption(say("Die Wiederholung lässt sich hier nicht ändern. Gib sie dafür neu ein und lösche diese.", "On which days it repeats cannot be changed here. Enter it again for that and delete this one.")))
    }
    fun save() {
        val new = try {
            schedule.copy(
                days = day?.let { Days.Once(it.read()) } ?: schedule.days,
                // An untouched time keeps its seconds ("in 20 Minuten").
                times = times.mapIndexed { i, field ->
                    val old = schedule.times[i]
                    field.read().let { if (it == old.withSecond(0).withNano(0)) old else it }
                }.distinct().sorted(),
            )
        } catch (_: ParseException) {
            return sheet.wrong(say("Das ist kein Tag oder keine Uhrzeit.", "This is not a day or not a time."))
        }
        when {
            title.text.isBlank() -> sheet.wrong(say("Woran soll ich dich erinnern?", "What shall I remind you of?"))
            new != schedule && new.next(LocalDateTime.now()) == null -> sheet.wrong(say("Dieser Zeitpunkt ist schon vorbei.", "This time is already over."))
            else -> {
                sheet.dispose()
                app.correct(reminder.id, title.text, new)
            }
        }
    }
    sheet.buttons(button(say("Abbrechen", "Cancel")) { sheet.dispose() }, button(say("Speichern", "Save")) { save() })
    return sheet
}

fun remove(owner: JFrame, app: App, reminder: Reminder) {
    val sheet = Sheet(owner, say("Erinnerung löschen?", "Delete this reminder?"))
    sheet.part(words(reminder.title.ifBlank { reminder.sentence.ifBlank { say("Aufnahme ohne Text", "Recording without text") } }))
    sheet.buttons(
        button(say("Löschen", "Delete")) {
            sheet.dispose()
            app.remove(reminder)
        },
        button(say("Abbrechen", "Cancel")) { sheet.dispose() },
    )
    sheet.open()
}

fun devices(owner: JFrame, app: App) = deviceSheet(owner, app).open()

internal fun deviceSheet(owner: JFrame, app: App): Sheet {
    val sync = app.sync
    val sheet = Sheet(owner, say("Mehrere Geräte", "Several devices"))
    sheet.part(words(say("Wähle den Ordner, den deine anderen Geräte abgleichen. Deine Erinnerungen liegen dort als Datei: lesbar für jeden, der den Ordner lesen kann, oder mit einem Kennwort verschlüsselt.", "Choose the folder that your other devices synchronise. Your reminders are in there as a file that can be read.")))
    sheet.part(say("Ordner", "Folder"), words(sync.folder?.toString() ?: say("Keiner gewählt", "None chosen")))
    when {
        sync.folder == null -> Unit
        sync.failed -> sheet.part(notice(say("Nicht erreichbar. Die Erinnerungen klingeln weiter, werden aber nicht abgeglichen.", "Cannot be reached. The reminders go on ringing, but are not synchronised."), colours.error))
        sync.read != null -> sheet.part(caption(sync.read.format(formats.time).let { say("Zuletzt gelesen: $it Uhr · andere Geräte: ${sync.others}", "Last read: $it · other devices: ${sync.others}") }))
    }
    sync.broken?.let { sheet.part(broken(it)) }
    sync.newer?.let { sheet.part(newer(it)) }
    sync.locked?.let { sheet.part(locked(it, sync.sealed)) }
    sync.unsealed?.let { sheet.part(unsealed(it)) }
    if (sync.folder != null) {
        sheet.part(caption(if (app.settings.key != null) say("Verschlüsselt mit deinem Kennwort.", "Sealed with your password.") else say("Nicht verschlüsselt.", "Not sealed.")))
    }
    val buttons = listOfNotNull(
        button(say("Schließen", "Close")) { sheet.dispose() },
        button(say("Nicht mehr abgleichen", "Stop synchronising")) {
            sheet.dispose()
            app.share(null)
        }.takeIf { sync.folder != null },
        button(say("Kennwort", "Password")) {
            sheet.dispose()
            password(owner, app)
        }.takeIf { sync.folder != null },
        button(say("Ordner wählen", "Choose folder")) {
            sheet.dispose()
            val chooser = JFileChooser(sync.folder?.toFile())
            chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            if (chooser.showDialog(owner, say("Diesen Ordner", "This folder")) == JFileChooser.APPROVE_OPTION) {
                app.share(chooser.selectedFile.toPath())
            }
        },
    )
    sheet.buttons(*buttons.toTypedArray())
    return sheet
}

/** The password that seals what goes into the folder. */
fun password(owner: JFrame, app: App) = passwordSheet(owner, app).open()

internal fun passwordSheet(owner: JFrame, app: App): Sheet {
    val sheet = Sheet(owner, say("Ordner verschlüsseln", "Seal the folder"))
    sheet.part(words(say(
        "Mit einem Kennwort kann niemand die Erinnerungen im Ordner lesen, der es nicht kennt. Gib auf allen deinen Geräten dasselbe ein. Es wird nirgends gespeichert; vergisst du es, setzt du überall ein neues.",
        "With a password nobody can read the reminders in the folder without knowing it. Enter the same one on all your devices. It is kept nowhere; if you forget it, set a new one everywhere.",
    )))
    val first = javax.swing.JPasswordField()
    val second = javax.swing.JPasswordField()
    sheet.part(say("Kennwort", "Password"), first)
    sheet.part(say("Noch einmal", "Once more"), second)
    fun done(wrong: String?) = javax.swing.SwingUtilities.invokeLater {
        if (wrong == null) sheet.dispose() else sheet.wrong(wrong)
    }
    val buttons = listOfNotNull(
        button(say("Abbrechen", "Cancel")) { sheet.dispose() },
        button(say("Nicht mehr verschlüsseln", "Stop sealing")) { app.protect(null, ::done) }.takeIf { app.settings.key != null },
        button(say("Verschlüsseln", "Seal")) {
            val typed = String(first.password)
            when {
                typed.length < SHORTEST_PASSWORD -> sheet.wrong(say("Mindestens $SHORTEST_PASSWORD Zeichen.", "At least $SHORTEST_PASSWORD characters."))
                typed != String(second.password) -> sheet.wrong(say("Die beiden Eingaben sind verschieden.", "The two are not the same."))
                else -> {
                    sheet.wrong(say("Einen Moment …", "One moment …"))
                    app.protect(typed, ::done)
                }
            }
        },
    )
    sheet.buttons(*buttons.toTypedArray())
    return sheet
}

/** One of the texts beside the program. */
fun page(owner: JFrame, title: String, vararg files: String) {
    val pane = JEditorPane("text/html", html(files.joinToString("\n") { Files.readString(PROGRAM.resolve(it)) }))
    pane.isEditable = false
    pane.background = colours.screen
    pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true)
    pane.border = space(8, 24, 24)
    pane.caretPosition = 0
    pane.addHyperlinkListener {
        if (it.eventType == HyperlinkEvent.EventType.ACTIVATED && Desktop.isDesktopSupported()) {
            Desktop.getDesktop().browse(it.url.toURI())
        }
    }
    JDialog(owner, title, false).apply {
        add(JScrollPane(pane), BorderLayout.CENTER)
        rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
        size = Dimension(560, 640)
        setLocationRelativeTo(owner)
        isVisible = true
    }
}

/** The Markdown that these files use; the same as in PageDialog on the phone. */
fun html(markdown: String): String {
    fun inline(text: String) = text.replace("&", "&amp;").replace("<", "&lt;")
        .replace(Regex("https://[^\\s,;)]*[^\\s,;).]")) { "<a href='${it.value}'>${it.value}</a>" }
        .replace(Regex("`([^`]+)`"), "<code>$1</code>")
        .replace(Regex("\\*\\*([^*]+)\\*\\*"), "<b>$1</b>").replace(Regex("\\*([^*]+)\\*"), "<i>$1</i>")
    val out = StringBuilder("<html><body>")
    val block = StringBuilder()
    var tag = "p"
    var verbatim = false
    fun flush() {
        if (block.isNotEmpty()) out.append("<$tag>").append(inline(block.toString())).append("</$tag>")
        block.clear()
        tag = "p"
    }
    for (line in markdown.lines()) {
        when {
            line.trimEnd() == "```" -> {
                flush()
                verbatim = !verbatim
                out.append(if (verbatim) "<pre>" else "</pre>")
            }
            verbatim -> out.append(line.replace("&", "&amp;").replace("<", "&lt;")).append('\n')
            line.isBlank() -> flush()
            line.startsWith("# ") -> flush()
            line.startsWith("## ") -> {
                flush()
                out.append("<h2>").append(inline(line.drop(3))).append("</h2>")
            }
            line.startsWith("- ") -> {
                flush()
                tag = "li"
                block.append(line.drop(2))
            }
            else -> {
                if (block.isNotEmpty()) block.append(' ')
                block.append(line.trim())
            }
        }
    }
    flush()
    return out.append("</body></html>").toString()
}
