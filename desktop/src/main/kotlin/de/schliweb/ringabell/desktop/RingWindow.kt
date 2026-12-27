// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Reminder
import java.awt.BorderLayout
import java.time.LocalDate
import javax.swing.Box
import javax.swing.JFrame
import javax.swing.JPanel

/** What rings, above all other windows, until it is answered. For every ringing there is a new one. */
class RingWindow(private val app: App) : JFrame(say("RingABell klingelt", "RingABell is ringing")) {
    private var shown = emptyList<Reminder>()
    private var warned: String? = null

    init {
        isAlwaysOnTop = true
        // A question that is open in the other window must not keep anybody from answering the bell.
        modalExclusionType = java.awt.Dialog.ModalExclusionType.APPLICATION_EXCLUDE
        // A key somebody is just pressing must not answer it.
        isAutoRequestFocus = false
        defaultCloseOperation = HIDE_ON_CLOSE
        isResizable = false
        rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
    }

    fun ringing() {
        refresh()
        if (shown.isEmpty()) return
        isVisible = true
        toFront()
        if (MAC) Mac.showEverywhere(title)
    }

    fun refresh() {
        val waiting = app.book.reminders.filter { it.waiting }.sortedByDescending { it.due }
        if (waiting == shown && warned == app.quiet) return
        shown = waiting
        warned = app.quiet
        if (waiting.isEmpty()) {
            isVisible = false
            return
        }
        val all = JPanel(Stack(gap = 20, width = 420))
        all.border = space(20, 24, 24)
        for (reminder in waiting) {
            val one = column(4)
            one.add(heading(reminder.title))
            reminder.due?.let {
                val day = if (it.toLocalDate() == LocalDate.now()) "" else it.format(formats.day) + ", "
                one.add(words(day + it.format(formats.time) + say(" Uhr", ""), colour = colours.muted))
            }
            one.add(Box.createVerticalStrut(8))
            one.add(
                row(
                    button(say("Erledigt", "Done"), main = true) { app.finish(reminder.id, reminder.due) },
                    button(say("10 Minuten", "10 minutes")) { app.later(reminder.id, 10, reminder.due) },
                    button(say("1 Stunde", "1 hour")) { app.later(reminder.id, 60, reminder.due) },
                ),
            )
            all.add(one)
        }
        app.quiet?.let { all.add(notice(it, colours.error)) }
        val new = !isVisible
        contentPane.removeAll()
        contentPane.add(all, BorderLayout.CENTER)
        pack()
        if (new) setLocationRelativeTo(null)
        revalidate()
        repaint()
    }
}
