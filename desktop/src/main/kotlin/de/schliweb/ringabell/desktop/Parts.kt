// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Insets
import java.awt.LayoutManager
import java.awt.RenderingHints
import java.time.LocalDate
import java.time.LocalTime
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.JTextArea
import javax.swing.SpinnerDateModel
import javax.swing.UIManager
import javax.swing.border.Border

/**
 * Parts below each other, all as wide as there is room. Text that wraps knows its height only when it
 * knows its width, so that is given to it first; Swing's own layouts ask the other way round.
 * With [width] it decides that itself, for windows that are as large as their contents.
 */
class Stack(private val gap: Int = 0, private val width: Int? = null) : LayoutManager {
    override fun preferredLayoutSize(parent: Container): Dimension {
        val insets = parent.insets
        val outer = width ?: parent.width
        val inner = (outer - insets.left - insets.right).coerceAtLeast(0)
        val parts = parent.components.filter { it.isVisible }
        val height = parts.sumOf { it.tall(inner) } + gap * (parts.size - 1).coerceAtLeast(0)
        return Dimension(outer, height + insets.top + insets.bottom)
    }

    override fun layoutContainer(parent: Container) {
        val insets = parent.insets
        val inner = (parent.width - insets.left - insets.right).coerceAtLeast(0)
        var y = insets.top
        for (part in parent.components) {
            if (!part.isVisible) continue
            val height = part.tall(inner)
            part.setBounds(insets.left, y, inner, height)
            y += height + gap
        }
    }

    override fun minimumLayoutSize(parent: Container) = Dimension(0, 0)
    override fun addLayoutComponent(name: String?, part: Component) = Unit
    override fun removeLayoutComponent(part: Component) = Unit
}

private fun Component.tall(width: Int): Int {
    // Text without any height does not look at its width.
    setSize(width, if (height == 0) 1_000 else height)
    return preferredSize.height
}

/** Parts side by side, on more lines if they must; at the right end if [end]. */
private class Wrap(private val end: Boolean) : LayoutManager {
    private fun lines(parent: Container): List<List<Component>> {
        val room = parent.width - parent.insets.left - parent.insets.right
        val lines = mutableListOf(mutableListOf<Component>())
        var x = 0
        for (part in parent.components.filter { it.isVisible }) {
            val need = part.preferredSize.width
            if (x > 0 && x + need > room) {
                lines += mutableListOf<Component>()
                x = 0
            }
            lines.last() += part
            x += need + GAP
        }
        return lines
    }

    private fun high(line: List<Component>) = line.maxOfOrNull { it.preferredSize.height } ?: 0

    override fun preferredLayoutSize(parent: Container): Dimension {
        val lines = lines(parent)
        val insets = parent.insets
        return Dimension(parent.width, lines.sumOf(::high) + GAP * (lines.size - 1) + insets.top + insets.bottom)
    }

    override fun layoutContainer(parent: Container) {
        val insets = parent.insets
        val room = parent.width - insets.left - insets.right
        var y = insets.top
        for (line in lines(parent)) {
            val high = high(line)
            var x = insets.left
            if (end) x += (room - line.sumOf { it.preferredSize.width } - GAP * (line.size - 1)).coerceAtLeast(0)
            for (part in line) {
                val size = part.preferredSize
                part.setBounds(x, y + (high - size.height) / 2, size.width.coerceAtMost(room), size.height)
                x += size.width + GAP
            }
            y += high + GAP
        }
    }

    override fun minimumLayoutSize(parent: Container) = Dimension(0, 0)
    override fun addLayoutComponent(name: String?, part: Component) = Unit
    override fun removeLayoutComponent(part: Component) = Unit

    private companion object {
        const val GAP = 8
    }
}

/** A narrow part, such as the time, and beside it one that takes the rest. */
private class Beside(private val narrow: Int) : LayoutManager {
    private fun rest(parent: Container) = (parent.width - narrow).coerceAtLeast(0)

    override fun preferredLayoutSize(parent: Container) = Dimension(
        parent.width, maxOf(parent.getComponent(0).preferredSize.height, parent.getComponent(1).tall(rest(parent))),
    )

    override fun layoutContainer(parent: Container) {
        val first = parent.getComponent(0)
        val second = parent.getComponent(1)
        first.setBounds(0, 0, narrow, first.preferredSize.height)
        second.setBounds(narrow, 0, rest(parent), second.tall(rest(parent)))
    }

    override fun minimumLayoutSize(parent: Container) = Dimension(0, 0)
    override fun addLayoutComponent(name: String?, part: Component) = Unit
    override fun removeLayoutComponent(part: Component) = Unit
}

/** An area with round corners; without a [fill] it is only a place. */
class Card(gap: Int = 0, var fill: Color? = null, private val round: Int = 12) : JPanel(Stack(gap)) {
    init {
        isOpaque = false
    }

    override fun paintComponent(graphics: Graphics) {
        val colour = fill ?: return
        val g = graphics.create() as Graphics2D
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = colour
        g.fillRoundRect(0, 0, width, height, round, round)
        g.dispose()
    }
}

fun space(top: Int, side: Int, bottom: Int = top): Border = BorderFactory.createEmptyBorder(top, side, bottom, side)

fun column(gap: Int = 0) = Card(gap)

fun beside(narrow: Int, first: Component, second: Component) = JPanel(Beside(narrow)).apply {
    isOpaque = false
    add(first)
    add(second)
}

/** Text that wraps, unlike a label. */
fun words(text: String, size: Float = 0f, bold: Boolean = false, colour: Color = colours.ink) = JTextArea(text).apply {
    isEditable = false
    isFocusable = false
    isOpaque = false
    lineWrap = true
    wrapStyleWord = true
    border = null
    margin = Insets(0, 0, 0, 0)
    foreground = colour
    val base = UIManager.getFont("defaultFont")
    font = base.deriveFont(if (bold) Font.BOLD else Font.PLAIN, base.size2D + size)
}

fun heading(text: String) = words(text, size = 6f, bold = true)

/** Small and grey: what stands below it, or something nobody has to read. */
fun caption(text: String) = words(text, size = -2f, colour = colours.muted)

/** About [SyncState.locked]. */
fun locked(file: String, sealed: Boolean) = notice(
    if (sealed) {
        say(
            "Die Datei $file im gemeinsamen Ordner ist mit einem anderen Kennwort verschlüsselt. Die Änderungen ihres Geräts fehlen hier. Gib auf allen Geräten dasselbe Kennwort ein.",
            "The file $file in the shared folder is sealed with another password. The changes of its device are missing here. Enter the same password on all devices.",
        )
    } else {
        say(
            "Die Datei $file im gemeinsamen Ordner ist verschlüsselt. Die Änderungen ihres Geräts fehlen hier, bis du unter „Mehrere Geräte“ das Kennwort eingibst.",
            "The file $file in the shared folder is sealed. The changes of its device are missing here until you enter the password under \"Several devices\".",
        )
    },
    colours.error,
)

/** About [SyncState.unsealed]. */
fun unsealed(file: String) = notice(
    say(
        "Die Datei $file im gemeinsamen Ordner ist nicht verschlüsselt und wird deshalb nicht gelesen. Gib auf ihrem Gerät das Kennwort ein; ein Gerät mit einer älteren Version braucht zuerst die neue.",
        "The file $file in the shared folder is not sealed and therefore not read. Enter the password on its device; a device with an older version needs the new one first.",
    ),
    colours.error,
)

/** About [SyncState.newer]. */
fun newer(file: String) = notice(
    say(
        "Die Datei $file im gemeinsamen Ordner stammt von einem neueren RingABell. Die Änderungen ihres Geräts fehlen hier, " +
            "bis RingABell auf diesem Computer aktualisiert ist.",
        "The file $file in the shared folder was written by a newer RingABell. The changes of its device are missing here " +
            "until RingABell is updated on this computer.",
    ),
    colours.error,
)

/** About [SyncState.broken]. */
fun broken(file: String) = notice(
    say(
        "Die Datei $file im gemeinsamen Ordner ist beschädigt. Die Änderungen ihres Geräts fehlen hier. " +
            "Lösche sie im Ordner, dann schreibt ihr Gerät sie neu.",
        "The file $file in the shared folder is damaged. The changes of its device are missing here. " +
            "Delete it in the folder, then its device writes it again.",
    ),
    colours.error,
)

/** Something the user should know, on its own ground. */
fun notice(text: String, colour: Color = colours.ink) = Card(fill = colours.note).apply {
    border = space(8, 12)
    add(words(text, colour = colour))
}

fun button(text: String, main: Boolean = false, action: () -> Unit) = JButton(text).apply {
    if (main) putClientProperty("FlatLaf.style", primary())
    addActionListener { action() }
}

fun row(vararg parts: Component, end: Boolean = false) = JPanel(Wrap(end)).apply {
    isOpaque = false
    parts.forEach(::add)
}

private fun spinner(start: LocalDateTime, pattern: String) =
    JSpinner(SpinnerDateModel(Date.from(start.atZone(ZoneId.systemDefault()).toInstant()), null, null, java.util.Calendar.DAY_OF_MONTH))
        .apply { editor = JSpinner.DateEditor(this, pattern) }

private fun JSpinner.read(): LocalDateTime {
    commitEdit()
    return LocalDateTime.ofInstant((value as Date).toInstant(), ZoneId.systemDefault())
}

class DayField(start: LocalDate) {
    val view = spinner(start.atTime(12, 0), formats.dayFieldPattern)

    /** @throws java.text.ParseException if it is no day */
    fun read(): LocalDate = view.read().toLocalDate()
}

class TimeField(start: LocalTime) {
    // Any day on which no clock is changed.
    val view = spinner(LocalDate.of(2026, 1, 15).atTime(start), formats.timePattern)

    /** @throws java.text.ParseException if it is no time */
    fun read(): LocalTime = view.read().toLocalTime().withSecond(0).withNano(0)
}
