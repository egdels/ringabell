// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.FolderKey
import de.schliweb.ringabell.core.Language
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.UUID

val MAC = System.getProperty("os.name").startsWith("Mac")

/** Where the program's own files are: library, models, texts. */
val PROGRAM: Path = Path.of(System.getProperty("ringabell.files") ?: ".")

/** Where the reminders are, as the system wants it. */
fun home(): Path {
    System.getenv("RINGABELL_HOME")?.let { return Path.of(it) }
    val user = Path.of(System.getProperty("user.home"))
    if (MAC) return user.resolve("Library/Application Support/RingABell")
    val data = System.getenv("XDG_DATA_HOME")?.let(Path::of)?.takeIf { it.isAbsolute }
    return (data ?: user.resolve(".local/share")).resolve("ringabell")
}

/** Replaces [file] as a whole: after a power failure there is the old or the new one. */
fun replace(file: Path, text: String) {
    val new = file.resolveSibling("${file.fileName}.new")
    Files.newByteChannel(new, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE,
        java.nio.file.StandardOpenOption.TRUNCATE_EXISTING).use {
        val bytes = java.nio.ByteBuffer.wrap(text.toByteArray())
        while (bytes.hasRemaining()) it.write(bytes)
        (it as? java.nio.channels.FileChannel)?.force(true)
    }
    Files.move(new, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** The shared folder, the name of this device in it, and the language. */
class Settings(private val file: Path) {
    private val values = Properties().apply { if (Files.exists(file)) Files.newBufferedReader(file).use(::load) }

    var folder: Path?
        @Synchronized get() = values.getProperty("folder")?.let(Path::of)
        @Synchronized set(value) {
            if (value == null) values.remove("folder") else values.setProperty("folder", value.toString())
            store()
        }

    /** Null: like the system. */
    var language: Language?
        @Synchronized get() = values.getProperty("language")?.let(Language::of)
        @Synchronized set(value) {
            if (value == null) values.remove("language") else values.setProperty("language", value.code)
            store()
        }

    /** Whether a ringing reminder also says what was said. Off until somebody wants it: others would hear it too. */
    var voice: Boolean
        @Synchronized get() = values.getProperty("voice") == "true"
        @Synchronized set(value) {
            values.setProperty("voice", value.toString())
            store()
        }

    /** Null: what goes into the shared folder can be read there. */
    var key: FolderKey?
        @Synchronized get() = FolderKey.of(values.getProperty("key"))
        @Synchronized set(value) {
            if (value == null) values.remove("key") else values.setProperty("key", value.toString())
            store()
        }

    val device: String
        @Synchronized get() = values.getProperty("device")
            ?: UUID.randomUUID().toString().replace("-", "").take(12).also {
                values.setProperty("device", it)
                store()
            }

    private fun store() = replace(file, java.io.StringWriter().also { values.store(it, null) }.toString())
}
