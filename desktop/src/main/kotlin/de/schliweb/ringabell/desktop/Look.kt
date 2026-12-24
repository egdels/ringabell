// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import com.formdev.flatlaf.FlatDarkLaf
import com.formdev.flatlaf.FlatLaf
import com.formdev.flatlaf.FlatLightLaf
import java.awt.Color
import java.awt.Font
import java.awt.font.TextAttribute
import javax.swing.UIManager
import javax.swing.plaf.FontUIResource

/** Few colours, the same roles as in KeepAKey; [brand] is that of the icon. */
class Colours(
    val brand: Color, val onBrand: Color, val screen: Color, val paper: Color, val ink: Color,
    val muted: Color, val line: Color, val error: Color, val note: Color,
)

private val LIGHT = Colours(
    brand = Color(0x3F51B5), onBrand = Color(0xFFFFFF), screen = Color(0xF9F9FB), paper = Color(0xFFFFFF), ink = Color(0x1B1B1F),
    muted = Color(0x5F6368), line = Color(0x8A8D91), error = Color(0xB3261E), note = Color(0xE9EBF7),
)
private val DARK = Colours(
    brand = Color(0x9FA8DA), onBrand = Color(0x141A3D), screen = Color(0x141416), paper = Color(0x1E1E21), ink = Color(0xE6E6E9),
    muted = Color(0xA9ACB1), line = Color(0x7A7D82), error = Color(0xF2B8B5), note = Color(0x262A40),
)

lateinit var colours: Colours
    private set

private fun hex(colour: Color) = "#%06x".format(colour.rgb and 0xFFFFFF)

/** Before the first window. */
fun look(dark: Boolean) {
    val c = if (dark) DARK else LIGHT
    colours = c
    FlatLaf.setGlobalExtraDefaults(
        mapOf(
            "@accentColor" to hex(c.brand),
            "@background" to hex(c.screen),
            "@foreground" to hex(c.ink),
            "Component.arc" to "12",
            "Component.borderColor" to hex(c.line),
            "Component.focusColor" to hex(c.brand),
            "Component.focusedBorderColor" to hex(c.brand),
            "Component.focusWidth" to "1",
            "Component.innerFocusWidth" to "0",
            "TextComponent.arc" to "12",
            "TextField.background" to hex(c.paper),
            "TextField.placeholderForeground" to hex(c.muted),
            "TextField.margin" to "5,8,5,8",
            "Spinner.background" to hex(c.paper),
            "Spinner.buttonBackground" to hex(c.paper),
            "Spinner.padding" to "5,8,5,8",
            "Button.arc" to "12",
            "Button.margin" to "5,13,5,13",
            "Button.minimumWidth" to "0",
            "Button.background" to hex(c.paper),
            "Button.hoverBackground" to hex(c.note),
            "Button.focusedBackground" to hex(c.paper),
            "Button.borderColor" to hex(c.line),
            "Button.hoverBorderColor" to hex(c.line),
            "Button.default.background" to hex(c.brand),
            "Button.default.foreground" to hex(c.onBrand),
            "Button.default.focusedBackground" to hex(c.brand),
            "Button.default.borderColor" to hex(c.brand),
            "Button.default.borderWidth" to "1",
            "Button.default.boldText" to "true",
            "ScrollBar.width" to "10",
            "ScrollBar.thumbArc" to "999",
            "ScrollBar.thumbInsets" to "2,2,2,2",
            "ScrollBar.track" to hex(c.screen),
            "ScrollPane.border" to "0,0,0,0",
            "PopupMenu.background" to hex(c.paper),
            "PopupMenu.borderCornerRadius" to "8",
        ),
    )
    // FlatLaf takes Helvetica, but this is what the rest of macOS is written in.
    // Java sets it wider than macOS does.
    if (MAC) {
        val font = Font(".AppleSystemUIFont", Font.PLAIN, 14).deriveFont(mapOf(TextAttribute.TRACKING to -0.04f))
        UIManager.put("defaultFont", FontUIResource(font))
    }
    if (dark) FlatDarkLaf.setup() else FlatLightLaf.setup()
}

/** For the one thing to do; a default button would also take every Enter in the window. */
internal fun primary(): String {
    val c = colours
    return "font: bold; background: ${hex(c.brand)}; focusedBackground: ${hex(c.brand)}; hoverBackground: lighten(${hex(c.brand)}, 5%); " +
        "foreground: ${hex(c.onBrand)}; borderColor: ${hex(c.brand)}; hoverBorderColor: ${hex(c.brand)}; focusedBorderColor: ${hex(c.ink)}"
}
