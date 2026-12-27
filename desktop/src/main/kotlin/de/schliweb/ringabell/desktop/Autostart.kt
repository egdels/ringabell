// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import java.nio.file.Files
import java.nio.file.Path

/** Starting with the login. Without it nothing rings until somebody opens the program. */
object Autostart {
    /** Only a packaged program knows how it is started. */
    private val program: String? = System.getProperty("jpackage.app-path")
    private val user = Path.of(System.getProperty("user.home"))
    private val file: Path =
        if (MAC) {
            user.resolve("Library/LaunchAgents/de.schliweb.ringabell.plist")
        } else {
            val config = System.getenv("XDG_CONFIG_HOME")?.let(Path::of)?.takeIf { it.isAbsolute }
            (config ?: user.resolve(".config")).resolve("autostart/ringabell.desktop")
        }

    val possible get() = program != null

    private fun text(program: String) = if (MAC) agent(program) else entry(program)

    /** The program that [text] starts; null if it is not one of ours. */
    internal fun started(text: String): String? =
        if (MAC) {
            Regex("<array><string>(.*?)</string>").find(text)?.groupValues?.get(1)?.replace("&lt;", "<")?.replace("&amp;", "&")
        } else {
            Regex("(?m)^Exec=\"(.*)\" ").find(text)?.groupValues?.get(1)?.replace("%%", "%")?.replace(Regex("\\\\(.)"), "$1")
        }

    /**
     * The program was moved or renamed since: the login would start nothing. Only then; a second copy
     * that somebody tries out leaves the first one its place.
     */
    fun repair() {
        val program = program ?: return
        try {
            if (!Files.exists(file)) return
            val old = started(Files.readString(file)) ?: return
            if (old != program && !Files.exists(Path.of(old))) Files.writeString(file, text(program))
        } catch (e: java.io.IOException) {
            System.err.println("autostart cannot be repaired: $e")
        } catch (e: java.nio.file.InvalidPathException) {
            System.err.println("autostart cannot be repaired: $e")
        }
    }

    var on: Boolean
        get() = Files.exists(file)
        set(value) {
            if (!value) {
                Files.deleteIfExists(file)
                return
            }
            Files.createDirectories(file.parent)
            Files.writeString(file, text(program!!))
        }

    internal fun agent(program: String) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
            <key>Label</key><string>de.schliweb.ringabell</string>
            <key>ProgramArguments</key>
            <array><string>${program.replace("&", "&amp;").replace("<", "&lt;")}</string><string>$HIDDEN</string></array>
            <key>RunAtLoad</key><true/>
        </dict>
        </plist>
    """.trimIndent() + "\n"

    internal fun entry(program: String) = """
        [Desktop Entry]
        Type=Application
        Name=RingABell
        Exec="${program.replace(Regex("([\"`$\\\\])"), "\\\\$1").replace("%", "%%")}" $HIDDEN
    """.trimIndent() + "\n"

    /** Started without a window. */
    const val HIDDEN = "--hidden"
}
