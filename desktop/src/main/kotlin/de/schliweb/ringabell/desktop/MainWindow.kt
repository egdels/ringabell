// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Days
import de.schliweb.ringabell.core.Draft
import de.schliweb.ringabell.core.Entry
import de.schliweb.ringabell.core.Language
import de.schliweb.ringabell.core.Part
import de.schliweb.ringabell.core.Question
import de.schliweb.ringabell.core.Reminder
import de.schliweb.ringabell.core.Section
import de.schliweb.ringabell.core.agenda
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Rectangle
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.text.ParseException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.swing.Box
import javax.swing.JButton
import javax.swing.JCheckBoxMenuItem
import javax.swing.JFrame
import javax.swing.JMenu
import javax.swing.JMenuItem
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.JRadioButtonMenuItem
import javax.swing.JScrollPane
import javax.swing.JTextField
import javax.swing.Scrollable
import javax.swing.SwingUtilities
import javax.swing.Timer

class MainWindow(private val app: App, private val onLanguage: (Language?) -> Unit, private val onQuit: () -> Unit) : JFrame("RingABell") {
    private val speak = JButton(say("Sprechen", "Speak"))
    private val input = JTextField()
    private val status = words("")
    private val statusCard = Card(fill = colours.note).apply { border = space(8, 12) }
    private val list = Tall()
    private val scroll = JScrollPane(list)
    private val player = Player()
    private var playing: Int? = null
    private var playingTitle = false
    private val clock = Timer(10_000) { refresh() }
    private var open: Int? = null
    private var showDone = false
    private var shown: Any? = null
    private var latest: Int? = null

    init {
        speak.putClientProperty("FlatLaf.style", primary())
        speak.addActionListener { if (app.listens) app.listening.stop() else hear() }
        input.putClientProperty("JTextField.placeholderText", say("Zahnarzt morgen um 15 Uhr", "Dentist tomorrow at 3 pm"))
        input.addActionListener {
            if (input.text.isNotBlank()) app.type(input.text)
            input.text = ""
        }
        val more = JButton("⋮")
        more.putClientProperty("JButton.buttonType", "toolBarButton")
        more.toolTipText = say("Menü", "Menu")
        more.accessibleContext.accessibleName = say("Menü", "Menu")
        more.addActionListener { menu().show(more, 0, more.height) }
        val buttons = JPanel(BorderLayout(4, 0))
        buttons.add(speak, BorderLayout.CENTER)
        buttons.add(more, BorderLayout.EAST)
        val line = JPanel(BorderLayout(8, 0))
        line.add(input, BorderLayout.CENTER)
        line.add(buttons, BorderLayout.EAST)
        statusCard.add(status)
        val top = column(8)
        top.border = space(12, 12, 4)
        top.add(line)
        top.add(statusCard)
        add(top, BorderLayout.NORTH)
        rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
        list.border = space(0, 12, 16)
        scroll.border = null
        scroll.verticalScrollBar.unitIncrement = 16
        add(scroll, BorderLayout.CENTER)
        // Not the button: the first space of a sentence would press it.
        addWindowFocusListener(object : java.awt.event.WindowAdapter() {
            override fun windowGainedFocus(event: java.awt.event.WindowEvent) {
                app.checkVolume()
                if (focusOwner == null || focusOwner == speak) input.requestFocusInWindow()
            }
        })
        minimumSize = Dimension(340, 360)
        size = Dimension(420, 660)
        setLocationRelativeTo(null)
        // "Heute" and say("Jetzt", "Now") change with the time.
        clock.start()
        refresh()
    }

    override fun dispose() {
        clock.stop()
        player.stop()
        super.dispose()
    }

    private fun hear() {
        player.stop()
        app.listen()
    }

    private fun menu() = JPopupMenu().apply {
        fun item(text: String, action: () -> Unit) = add(JMenuItem(text).apply { addActionListener { action() } })
        item(say("Mehrere Geräte", "Several devices")) { devices(this@MainWindow, app) }
        add(JCheckBoxMenuItem(say("Beim Klingeln vorsprechen", "Say it when it rings"), app.settings.voice).apply {
            addActionListener { app.settings.voice = isSelected }
        })
        if (Autostart.possible) {
            add(JCheckBoxMenuItem(say("Beim Anmelden starten", "Start at login"), Autostart.on).apply {
                addActionListener { Autostart.on = isSelected }
            })
        }
        // Its name in both, for whoever does not understand the other one.
        add(JMenu("Sprache / Language").apply {
            fun choice(text: String, chosen: Language?) = add(JRadioButtonMenuItem(text, app.settings.language == chosen).apply {
                addActionListener { onLanguage(chosen) }
            })
            choice(say("Wie das System", "Like the system"), null)
            choice("Deutsch", Language.GERMAN)
            choice("English", Language.ENGLISH)
        })
        addSeparator()
        item(say("Hilfe", "Help")) { page(this@MainWindow, say("Hilfe", "Help"), "HELP-desktop.${language.code}.md") }
        item(say("Datenschutzerklärung", "Privacy policy")) { page(this@MainWindow, say("Datenschutzerklärung", "Privacy policy"), "PRIVACY.${language.code}.md") }
        item(say("Lizenzhinweise", "Licenses")) { page(this@MainWindow, say("Lizenzhinweise", "Licenses"), "OPEN-SOURCE-LICENSES.md") }
        addSeparator()
        item(say("Beenden", "Quit"), onQuit)
    }

    /** Builds the list again, but only if something is different: somebody may be typing in it. */
    fun refresh() {
        speak.text = if (app.listens) say("Fertig", "Done") else say("Sprechen", "Speak")
        status.text = if (app.listens) app.text.ifEmpty { "…" } else app.error.orEmpty()
        status.foreground = if (app.listens) colours.ink else colours.error
        statusCard.isVisible = status.text.isNotEmpty()
        if (latest != app.latest) {
            latest = app.latest
            open = latest
        }
        val now = LocalDateTime.now()
        val agenda = agenda(app.book.reminders, now, ZoneId.systemDefault())
        val asks = agenda.getValue(Section.ASKS).associate { it.reminder.id to app.draft(it.reminder) }
        val new = listOf(agenda, asks, now.toLocalDate(), open, showDone, playing, app.sync.failed, app.sync.broken, app.sync.newer, app.sync.locked, app.sync.unsealed, app.unreadable, app.quiet)
        if (new == shown) return
        val jump = shown == null || (shown as List<*>)[3] != open
        shown = new
        list.removeAll()
        if (app.unreadable) {
            list.add(Box.createVerticalStrut(8))
            list.add(notice(say("Die auf diesem Computer gespeicherten Erinnerungen ließen sich nicht lesen. Sie sind beiseitegelegt, und die Liste beginnt leer. Mit einem gemeinsamen Ordner kommt zurück, was die anderen Geräte wissen.", "The reminders saved on this computer could not be read. They are kept aside, and the list starts empty. With a shared folder, what the other devices know comes back."), colours.error))
        }
        if (app.sync.failed) {
            list.add(Box.createVerticalStrut(8))
            list.add(notice(say("Der gemeinsame Ordner ist nicht erreichbar. Die Erinnerungen klingeln weiter, werden aber nicht abgeglichen.", "The shared folder cannot be reached. The reminders go on ringing, but are not synchronised."), colours.error))
        }
        app.sync.broken?.let {
            list.add(Box.createVerticalStrut(8))
            list.add(broken(it))
        }
        app.sync.newer?.let {
            list.add(Box.createVerticalStrut(8))
            list.add(newer(it))
        }
        app.sync.locked?.let {
            list.add(Box.createVerticalStrut(8))
            list.add(locked(it, app.sync.sealed))
        }
        app.sync.unsealed?.let {
            list.add(Box.createVerticalStrut(8))
            list.add(unsealed(it))
        }
        app.quiet?.let {
            list.add(Box.createVerticalStrut(8))
            list.add(notice(it, colours.error))
        }
        var latestRow: JPanel? = null
        for ((section, entries) in agenda) {
            val day = section == Section.TODAY || section == Section.TOMORROW
            if (entries.isEmpty() && !day) continue
            list.add(Box.createVerticalStrut(14))
            list.add(header(section, entries.size, now.toLocalDate()))
            list.add(Box.createVerticalStrut(4))
            if (section == Section.DONE && !showDone) continue
            val card = Card(fill = if (section == Section.NOW) colours.note else colours.paper)
            card.border = space(4, 4)
            list.add(card)
            if (entries.isEmpty()) {
                val nothing = words(if (section == Section.TODAY) say("Nichts mehr", "Nothing left") else say("Nichts geplant", "Nothing planned"), colour = colours.muted)
                nothing.border = space(6, 10)
                card.add(nothing)
            }
            for (entry in entries) {
                val view = entry(section, entry, asks[entry.reminder.id])
                if (entry.next && entry.reminder.id == open) latestRow = view
                card.add(view)
            }
        }
        list.revalidate()
        list.repaint()
        if (jump) latestRow?.let { row -> SwingUtilities.invokeLater { row.scrollRectToVisible(Rectangle(row.size)) } }
    }

    private fun header(section: Section, count: Int, today: LocalDate) = caption(
        when (section) {
            Section.NOW -> say("Jetzt", "Now")
            Section.ASKS -> say("Offene Fragen", "Open questions")
            Section.TODAY -> say("Heute", "Today") + " · ${today.format(formats.dayWithoutYear)}"
            Section.TOMORROW -> say("Morgen", "Tomorrow") + " · ${today.plusDays(1).format(formats.dayWithoutYear)}"
            Section.LATER -> say("Später", "Later")
            Section.DONE -> say(say("Erledigt", "Done"), "Done") + " ($count) · " + if (showDone) say("ausblenden", "hide") else say("anzeigen", "show")
        },
    ).also {
        it.border = space(0, 14)
        if (section == Section.DONE) it.onClick { showDone = !showDone }
    }

    private fun java.awt.Component.onClick(action: () -> Unit) {
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(event: MouseEvent) {
                action()
                refresh()
            }
        })
    }

    /** Clicking opens or closes it; only then its buttons are there. */
    private fun Card.opens(id: Int) {
        val shut = fill
        val mouse = object : MouseAdapter() {
            override fun mouseClicked(event: MouseEvent) {
                open = if (open == id) null else id
                refresh()
            }

            override fun mouseEntered(event: MouseEvent) = ground(colours.note)

            // Also when the mouse only goes on to the text in it.
            override fun mouseExited(event: MouseEvent) = ground(if (getMousePosition(true) != null) colours.note else shut)

            private fun ground(colour: java.awt.Color?) {
                fill = colour
                repaint()
            }
        }
        fun listen(part: java.awt.Component) {
            part.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            part.addMouseListener(mouse)
            (part as? java.awt.Container)?.components?.forEach(::listen)
        }
        listen(this)
    }

    private fun entry(section: Section, entry: Entry, draft: Draft?): JPanel {
        val reminder = entry.reminder
        val view = Card(gap = 6)
        view.border = space(6, 10)
        if (draft != null) {
            ask(view, reminder, draft)
        } else {
            val done = section == Section.DONE
            val text = column(1)
            text.add(words(reminder.title.ifBlank { reminder.sentence }, colour = if (done) colours.muted else colours.ink))
            val time = entry.time?.format(formats.time).orEmpty()
            val notes = listOfNotNull(
                if (section == Section.LATER) "${entry.time?.format(formats.shortDay)}, $time" + say(" Uhr", "") else null,
                if (!entry.next) say("wieder", "again") else if (reminder.later != null) say("verschoben", "put off") else null,
                if (!done && entry.next && reminder.schedule?.days !is Days.Once) say("wiederholt sich", "repeats") else null,
                // It may ring since yesterday.
                entry.time?.takeIf { section == Section.NOW && it.toLocalDate() != LocalDate.now() }?.format(formats.day),
            )
            if (notes.isNotEmpty()) text.add(caption(notes.joinToString(" · ")))
            val before = if (done) "✓" else time
            view.add(if (section == Section.LATER) text else beside(if (done) 24 else if (formats.twelve) 76 else 54, words(before, colour = colours.muted), text))
        }
        if (!entry.next) return view
        val always = section == Section.NOW || section == Section.ASKS
        if (!always) view.opens(reminder.id)
        if (!always && open != reminder.id) return view
        if (reminder.sentence.isNotBlank() && section != Section.DONE) view.add(caption(say("Verstanden aus: ", "Understood from: ") + reminder.sentence))
        val buttons = mutableListOf<JButton>()
        if (reminder.schedule != null && section != Section.DONE) {
            buttons += button(say("Erledigt", "Done"), main = section == Section.NOW) { app.finish(reminder.id, reminder.due) }
            if (section == Section.NOW) {
                buttons += button(say("10 Minuten", "10 minutes")) { app.later(reminder.id, 10, reminder.due) }
                buttons += button(say("1 Stunde", "1 hour")) { app.later(reminder.id, 60, reminder.due) }
            }
            buttons += button(say("Korrigieren", "Correct")) { correct(this, app, reminder) }
        }
        if (reminder.recording != null) {
            val heard = playing == reminder.id
            buttons += button(if (heard && !playingTitle) say("Anhalten", "Stop") else say("Anhören", "Listen")) { play(reminder) }
            // What the bell says of it, once the recogniser has found it in the recording.
            if (reminder.titleSaid() != null && reminder.done == null) {
                buttons += button(if (heard && playingTitle) say("Anhalten", "Stop") else say("Titel anhören", "Listen to title")) { play(reminder, title = true) }
            }
        }
        buttons += button(say("Löschen", "Delete")) { remove(this, app, reminder) }
        view.add(row(*buttons.toTypedArray()))
        return view
    }

    private fun ask(view: JPanel, reminder: Reminder, draft: Draft) {
        fun answer(new: Draft) = app.understood(reminder.id, new)
        if (reminder.sentence.isBlank()) view.add(words(say("Nichts verstanden, die Aufnahme ist gespeichert.", "Nothing understood, the recording is kept.")))
        if (draft.title.isNotBlank()) view.add(words(draft.title))
        val question = draft.questions.firstOrNull() ?: return
        view.add(
            words(
                when (question) {
                    Question.What -> say("Woran soll ich dich erinnern?", "What shall I remind you of?")
                    is Question.Day -> say("An welchem Tag?", "On which day?")
                    is Question.Half -> say("Welche Uhrzeit meinst du?", "Which time do you mean?")
                    is Question.Time -> say("Um wie viel Uhr", "At what time") + question.part?.let { " " + name(it) }.orEmpty() + "?"
                },
                colour = colours.brand,
            ),
        )
        when (question) {
            Question.What -> {
                val text = JTextField(22)
                val take = { if (text.text.isNotBlank()) app.typed(reminder, text.text) }
                text.addActionListener { take() }
                view.add(row(text, button("OK") { take() }))
            }
            is Question.Day -> {
                question.options.forEach { date ->
                    view.add(row(button(date.format(formats.day)) { answer(draft.withDays(Days.Once(date))) }))
                }
                val day = DayField(draft.now.toLocalDate())
                view.add(row(day.view, button("OK") { valid { answer(draft.withDays(Days.Once(day.read()))) } }))
            }
            is Question.Half -> view.add(
                row(*question.options.map { button(it.format(formats.time)) { answer(draft.withHalf(question.index, it)) } }.toTypedArray()),
            )
            is Question.Time -> {
                val time = TimeField(start(question.part))
                view.add(row(time.view, button("OK") { valid { answer(draft.withTime(time.read())) } }))
            }
        }
    }

    private fun valid(action: () -> Unit) = try {
        action()
    } catch (_: ParseException) {
        toolkit.beep()
    }

    private fun play(reminder: Reminder, title: Boolean = false) {
        val again = playing == reminder.id && playingTitle == title
        player.stop()
        playing = null
        if (!again) {
            try {
                playingTitle = title
                player.play(app.recordings.resolve(reminder.recording!!), reminder.titleSaid().takeIf { title }) {
                    SwingUtilities.invokeLater {
                        if (playing == reminder.id) playing = null
                        refresh()
                    }
                }
                playing = reminder.id
            } catch (e: Exception) {
                System.err.println("recording cannot be played: $e")
                toolkit.beep()
            }
        }
        refresh()
    }

    private companion object {
        fun name(part: Part) = when (part) {
            Part.MORNING -> say("morgens", "in the morning")
            Part.FORENOON -> say("vormittags", "in the morning")
            Part.NOON -> say("mittags", "at noon")
            Part.AFTERNOON -> say("nachmittags", "in the afternoon")
            Part.EVENING -> say("abends", "in the evening")
            Part.NIGHT -> say("nachts", "at night")
        }

        /** Only where the clock starts, never an answer by itself. */
        fun start(part: Part?): LocalTime = LocalTime.of(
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
    }
}

/** As wide as the window, so that text wraps, and as tall as it needs. */
private class Tall : JPanel(Stack()), Scrollable {
    override fun getPreferredSize(): Dimension {
        // The window may just have got another width.
        parent?.let { if (it.width != width) setSize(it.width, height) }
        return super.getPreferredSize()
    }

    override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
    override fun getScrollableUnitIncrement(visible: Rectangle, orientation: Int, direction: Int) = 16
    override fun getScrollableBlockIncrement(visible: Rectangle, orientation: Int, direction: Int) = visible.height
    override fun getScrollableTracksViewportWidth() = true
    override fun getScrollableTracksViewportHeight() = false
}
