// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Days
import de.schliweb.ringabell.core.Draft
import de.schliweb.ringabell.core.Entry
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
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.swing.Box
import javax.swing.JButton
import javax.swing.JCheckBoxMenuItem
import javax.swing.JFrame
import javax.swing.JMenuItem
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.JScrollPane
import javax.swing.JTextField
import javax.swing.Scrollable
import javax.swing.SwingUtilities
import javax.swing.Timer

class MainWindow(private val app: App, private val onQuit: () -> Unit) : JFrame("RingABell") {
    private val speak = JButton("Sprechen")
    private val input = JTextField()
    private val status = words("")
    private val statusCard = Card(fill = colours.note).apply { border = space(8, 12) }
    private val list = Tall()
    private val scroll = JScrollPane(list)
    private val player = Player()
    private var playing: Int? = null
    private var open: Int? = null
    private var showDone = false
    private var shown: Any? = null
    private var latest: Int? = null

    init {
        speak.putClientProperty("FlatLaf.style", primary())
        speak.addActionListener { if (app.listens) app.listening.stop() else hear() }
        input.putClientProperty("JTextField.placeholderText", "Zahnarzt morgen um 15 Uhr")
        input.addActionListener {
            if (input.text.isNotBlank()) app.type(input.text)
            input.text = ""
        }
        val more = JButton("⋮")
        more.putClientProperty("JButton.buttonType", "toolBarButton")
        more.toolTipText = "Menü"
        more.accessibleContext.accessibleName = "Menü"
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
        // "Heute" and "Jetzt" change with the time.
        Timer(10_000) { refresh() }.start()
        refresh()
    }

    private fun hear() {
        player.stop()
        app.listen()
    }

    private fun menu() = JPopupMenu().apply {
        fun item(text: String, action: () -> Unit) = add(JMenuItem(text).apply { addActionListener { action() } })
        item("Mehrere Geräte") { devices(this@MainWindow, app) }
        if (Autostart.possible) {
            add(JCheckBoxMenuItem("Beim Anmelden starten", Autostart.on).apply {
                addActionListener { Autostart.on = isSelected }
            })
        }
        addSeparator()
        item("Hilfe") { page(this@MainWindow, "Hilfe", "HELP-desktop.de.md") }
        item("Datenschutzerklärung") { page(this@MainWindow, "Datenschutzerklärung", "PRIVACY.de.md") }
        item("Lizenzhinweise") { page(this@MainWindow, "Lizenzhinweise", "OPEN-SOURCE-LICENSES.md") }
        addSeparator()
        item("Beenden", onQuit)
    }

    /** Builds the list again, but only if something is different: somebody may be typing in it. */
    fun refresh() {
        speak.text = if (app.listens) "Fertig" else "Sprechen"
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
        val new = listOf(agenda, asks, now.toLocalDate(), open, showDone, playing, app.sync.failed, app.sync.broken, app.quiet)
        if (new == shown) return
        val jump = shown == null || (shown as List<*>)[3] != open
        shown = new
        list.removeAll()
        if (app.sync.failed) {
            list.add(Box.createVerticalStrut(8))
            list.add(notice("Der gemeinsame Ordner ist nicht erreichbar. Die Erinnerungen klingeln weiter, werden aber nicht abgeglichen.", colours.error))
        }
        app.sync.broken?.let {
            list.add(Box.createVerticalStrut(8))
            list.add(broken(it))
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
                val nothing = words(if (section == Section.TODAY) "Nichts mehr" else "Nichts geplant", colour = colours.muted)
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
            Section.NOW -> "Jetzt"
            Section.ASKS -> "Offene Fragen"
            Section.TODAY -> "Heute · ${today.format(LONG)}"
            Section.TOMORROW -> "Morgen · ${today.plusDays(1).format(LONG)}"
            Section.LATER -> "Später"
            Section.DONE -> "Erledigt ($count) · ${if (showDone) "ausblenden" else "anzeigen"}"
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
            val time = entry.time?.format(TIME).orEmpty()
            val notes = listOfNotNull(
                if (section == Section.LATER) "${entry.time?.format(SHORT)}, $time Uhr" else null,
                if (!entry.next) "wieder" else if (reminder.later != null) "verschoben" else null,
                if (!done && entry.next && reminder.schedule?.days !is Days.Once) "wiederholt sich" else null,
                // It may ring since yesterday.
                entry.time?.takeIf { section == Section.NOW && it.toLocalDate() != LocalDate.now() }?.format(DAY),
            )
            if (notes.isNotEmpty()) text.add(caption(notes.joinToString(" · ")))
            val before = if (done) "✓" else time
            view.add(if (section == Section.LATER) text else beside(if (done) 24 else 54, words(before, colour = colours.muted), text))
        }
        if (!entry.next) return view
        val always = section == Section.NOW || section == Section.ASKS
        if (!always) view.opens(reminder.id)
        if (!always && open != reminder.id) return view
        if (reminder.sentence.isNotBlank() && section != Section.DONE) view.add(caption("Verstanden aus: ${reminder.sentence}"))
        val buttons = mutableListOf<JButton>()
        if (reminder.schedule != null && section != Section.DONE) {
            buttons += button("Erledigt", main = section == Section.NOW) { app.finish(reminder.id) }
            if (section == Section.NOW) {
                buttons += button("10 Minuten") { app.later(reminder.id, 10) }
                buttons += button("1 Stunde") { app.later(reminder.id, 60) }
            }
            buttons += button("Korrigieren") { correct(this, app, reminder) }
        }
        if (reminder.recording != null) {
            buttons += button(if (playing == reminder.id) "Anhalten" else "Anhören") { play(reminder) }
        }
        buttons += button("Löschen") { remove(this, app, reminder) }
        view.add(row(*buttons.toTypedArray()))
        return view
    }

    private fun ask(view: JPanel, reminder: Reminder, draft: Draft) {
        fun answer(new: Draft) = app.understood(reminder.id, new)
        if (reminder.sentence.isBlank()) view.add(words("Nichts verstanden, die Aufnahme ist gespeichert."))
        if (draft.title.isNotBlank()) view.add(words(draft.title))
        val question = draft.questions.firstOrNull() ?: return
        view.add(
            words(
                when (question) {
                    Question.What -> "Woran soll ich dich erinnern?"
                    is Question.Day -> "An welchem Tag?"
                    is Question.Half -> "Welche Uhrzeit meinst du?"
                    is Question.Time -> "Um wie viel Uhr${question.part?.let { " " + name(it) }.orEmpty()}?"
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
                    view.add(row(button(date.format(DAY)) { answer(draft.withDays(Days.Once(date))) }))
                }
                val day = DayField(draft.now.toLocalDate())
                view.add(row(day.view, button("OK") { valid { answer(draft.withDays(Days.Once(day.read()))) } }))
            }
            is Question.Half -> view.add(
                row(*question.options.map { button(it.format(TIME)) { answer(draft.withHalf(question.index, it)) } }.toTypedArray()),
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

    private fun play(reminder: Reminder) {
        val again = playing == reminder.id
        player.stop()
        playing = null
        if (!again) {
            try {
                player.play(app.recordings.resolve(reminder.recording!!)) {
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
        val LONG: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)
        val SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("EE d. MMMM yyyy", Locale.GERMAN)

        fun name(part: Part) = when (part) {
            Part.MORNING -> "morgens"
            Part.FORENOON -> "vormittags"
            Part.NOON -> "mittags"
            Part.AFTERNOON -> "nachmittags"
            Part.EVENING -> "abends"
            Part.NIGHT -> "nachts"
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
