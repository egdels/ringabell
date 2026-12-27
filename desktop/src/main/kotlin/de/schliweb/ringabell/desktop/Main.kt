// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import java.awt.AWTException
import java.awt.Desktop
import java.awt.Frame
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.desktop.AppReopenedListener
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

fun main(arguments: Array<String>) {
    // Otherwise macOS calls the program MainKt.
    System.setProperty("apple.awt.application.name", "RingABell")
    // Title bars as dark as the windows below them.
    System.setProperty("apple.awt.application.appearance", "system")
    val home = Files.createDirectories(home())
    val socket = UnixDomainSocketAddress.of(home.resolve("window"))
    lock = FileChannel.open(home.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock()
    if (lock == null) {
        // It is running: that one shows its window.
        SocketChannel.open(socket).close()
        return
    }
    // A packaged program has no terminal to complain to.
    if (System.getProperty("jpackage.app-path") != null) {
        System.setErr(java.io.PrintStream(Files.newOutputStream(home.resolve("ringabell.log")), true))
    }
    Autostart.repair()
    val app = App(home)
    speak(app.settings.language)
    SwingUtilities.invokeAndWait { show(app, hidden = Autostart.HIDDEN in arguments, socket.path) }
    app.start()
}

/**
 * Held until the program ends; two would ring twice and overwrite each other's reminders.
 * Here, and not in [main]: what nothing refers to any more is closed whenever Java tidies up, and the lock with it.
 */
@Volatile
private var lock: FileLock? = null

private fun show(app: App, hidden: Boolean, socket: Path) {
    look(dark())
    val quit = {
        app.end()
        exitProcess(0)
    }
    var ring = RingWindow(app)
    val icon = ImageIO.read(PROGRAM.resolve("ringabell.png").toFile())
    lateinit var main: MainWindow
    fun front() {
        main.isVisible = true
        main.extendedState = Frame.NORMAL
        main.toFront()
        if (MAC) Desktop.getDesktop().requestForeground(true)
    }
    app.screen = object : Screen {
        override fun changed() = SwingUtilities.invokeLater {
            main.refresh()
            ring.refresh()
        }

        override fun ringing() = SwingUtilities.invokeLater {
            // First of all, whatever happens to the other window.
            ring.dispose()
            val new = RingWindow(app)
            ring = new
            new.iconImage = icon
            new.ringing()
            main.refresh()
            // It has happened that Java believed the window visible and macOS did not show it.
            if (MAC) {
                javax.swing.Timer(1_000) {
                    if (new.isVisible && Mac.shows(new.title) == false) {
                        System.err.println("${java.time.LocalDateTime.now()} the ringing window was not shown")
                        front()
                        new.isVisible = false
                        new.ringing()
                    }
                }.apply { isRepeats = false }.start()
            }
        }
    }
    val tray = tray(icon, ::front)
    fun open() {
        main = MainWindow(app, { chosen ->
            app.settings.language = chosen
            speak(chosen)
            // All texts are set when a window is made.
            val old = main
            open()
            main.bounds = old.bounds
            main.isVisible = true
            old.dispose()
            val rang = ring.isVisible
            ring.dispose()
            ring = RingWindow(app)
            ring.iconImage = icon
            if (rang) ring.ringing()
            app.checkVolume()
        }, quit)
        main.iconImage = icon
        main.defaultCloseOperation = javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE
        main.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(event: WindowEvent) {
                // Without a tray (GNOME) it stays in the list of windows, or nobody would find it again.
                if (tray) main.isVisible = false else main.extendedState = Frame.ICONIFIED
            }
        })
    }
    open()
    if (MAC) Desktop.getDesktop().addAppEventListener(AppReopenedListener { front() })
    Thread({ knocks(socket) { SwingUtilities.invokeLater(::front) } }, "knocks").apply { isDaemon = true }.start()
    when {
        !hidden -> front()
        !tray -> {
            main.extendedState = Frame.ICONIFIED
            main.isVisible = true
        }
    }
}

/** Another start of the program connects here, only to say so. */
private fun knocks(path: Path, onKnock: () -> Unit) {
    try {
        // Left over from a crash; the lock says that nobody listens there.
        Files.deleteIfExists(path)
        ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { server ->
            server.bind(UnixDomainSocketAddress.of(path))
            while (true) {
                server.accept().close()
                onKnock()
            }
        }
    } catch (e: IOException) {
        System.err.println("a second start cannot show the window: $e")
    }
}

private fun tray(icon: java.awt.Image, onClick: () -> Unit): Boolean {
    if (!SystemTray.isSupported()) return false
    return try {
        val tray = SystemTray.getSystemTray()
        val size = tray.trayIconSize
        val small = if (MAC) icon else icon.getScaledInstance(size.width, size.height, java.awt.Image.SCALE_SMOOTH)
        SystemTray.getSystemTray().add(
            TrayIcon(small, "RingABell").apply {
                isImageAutoSize = true
                addMouseListener(object : MouseAdapter() {
                    override fun mousePressed(event: MouseEvent) = onClick()
                })
            },
        )
        true
    } catch (e: AWTException) {
        System.err.println("no tray: $e")
        false
    }
}

private fun dark(): Boolean = try {
    val question =
        if (MAC) listOf("defaults", "read", "-g", "AppleInterfaceStyle")
        else listOf("gsettings", "get", "org.gnome.desktop.interface", "color-scheme")
    val process = ProcessBuilder(question).redirectErrorStream(true).start()
    process.waitFor(2, TimeUnit.SECONDS) && "dark" in process.inputReader().readText().lowercase()
} catch (_: IOException) {
    false
}
