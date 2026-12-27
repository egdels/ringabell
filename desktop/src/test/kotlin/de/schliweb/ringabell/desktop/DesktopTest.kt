// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Language
import de.schliweb.ringabell.core.Notebook
import de.schliweb.ringabell.core.likelyWords
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

class DesktopTest {
    private val folder: Path = Files.createTempDirectory("ringabell")

    @AfterTest
    fun clean() {
        folder.toFile().deleteRecursively()
    }

    private fun home(name: String) = Files.createDirectories(folder.resolve(name))

    @Test
    fun remindersAreThereAfterARestart() {
        val home = home("a")
        val id = openBook(home) {}.add("Tee", LocalDateTime.of(2026, 12, 24, 9, 0), null, Language.GERMAN).id
        assertEquals(id, openBook(home) {}.reminders.single().id)
        // Unreadable: kept aside, not lost.
        Files.writeString(home.resolve("reminders.json"), "{ half")
        assertTrue(openBook(home) {}.reminders.isEmpty())
        assertEquals(1, Files.list(home).use { all -> all.filter { it.toString().endsWith(".broken") }.count() })
    }

    @Test
    fun twoComputersAgree() {
        val shared = home("shared")
        val homes = listOf(home("a"), home("b"))
        val books = homes.map { openBook(it) {} }
        val settings = homes.map { Settings(it.resolve("settings.properties")).apply { folder = shared } }
        fun both() = repeat(2) { books.indices.forEach { i -> assertFalse(sync(books[i], settings[i], homes[i]).failed) } }
        val recording = Files.createFile(homes[1].resolve("1.wav"))
        val tea = books[0].add("Tee", LocalDateTime.of(2026, 12, 24, 9, 0), null, Language.GERMAN)
        books[1].add("Kuchen", LocalDateTime.of(2026, 12, 24, 9, 0), "1.wav", Language.GERMAN)
        both()
        assertEquals(setOf("Tee", "Kuchen"), books[0].reminders.map { it.sentence }.toSet())
        assertEquals(setOf("Tee", "Kuchen"), books[1].reminders.map { it.sentence }.toSet())
        books[0].remove(books[0].reminders.single { it.sentence == "Kuchen" }.id)
        books[0].update(tea.id) { it.said("Kräutertee", Language.GERMAN, Instant.now()) }
        both()
        assertEquals(listOf("Kräutertee"), books[1].reminders.filter { !it.removed }.map { it.sentence })
        assertFalse(Files.exists(recording))
        // The device keeps its name, and no recording is in the folder.
        assertEquals(settings[0].device, Settings(homes[0].resolve("settings.properties")).device)
        val files = Files.list(shared).use { it.toList() }
        assertEquals(2, files.size)
        files.forEach { assertTrue(Notebook.decode(Files.readString(it)).reminders.all { r -> r.recording == null }) }
        settings[0].folder = folder.resolve("gone")
        assertTrue(sync(books[0], settings[0], homes[0]).failed)
    }

    @Test
    fun rings() {
        val home = home("a")
        var strokes = 0
        val heard = mutableListOf<java.nio.file.Path?>()
        val app = App(home, object : Bell() {
            override fun start(recording: java.nio.file.Path?, pieces: List<ClosedFloatingPointRange<Double>>?) {
                strokes++
                heard += recording
            }

            override fun stop() = Unit
        })
        val rang = java.util.concurrent.CountDownLatch(1)
        app.screen = object : Screen {
            override fun changed() = Unit
            override fun ringing() = rang.countDown()
        }
        // Already over when the program starts, as after a night switched off.
        // Somebody wants to hear what was said.
        assertFalse(app.settings.voice)
        app.settings.voice = true
        val tea = app.book.add("Tee", LocalDateTime.now().minusHours(3), "1.wav", Language.GERMAN)
        app.book.update(tea.id) {
            it.planned("Tee", de.schliweb.ringabell.core.understand("Tee in einer Stunde", it.said, Language.GERMAN).schedule!!, Instant.now())
        }
        app.start()
        assertTrue(rang.await(5, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(app.book.reminders.single().waiting)
        assertNotNull(app.book.reminders.single().wake(Instant.now(), ZoneId.systemDefault()))
        app.finish(tea.id, app.book.reminders.single().due)
        assertNotNull(app.book.reminders.single().done)
        app.end()
        assertEquals(1, strokes)
        assertEquals(listOf<java.nio.file.Path?>(app.recordings.resolve("1.wav")), heard)
        assertTrue(Settings(home.resolve("settings.properties")).voice)
    }

    @Test
    fun startsWithTheLogin() {
        assertTrue("<string>/A&amp;B/RingABell</string><string>--hidden</string>" in Autostart.agent("/A&B/RingABell"))
        assertTrue("Exec=\"/opt/ring a \\\"bell\\\"\" --hidden" in Autostart.entry("/opt/ring a \"bell\""))
        // What it starts is read back, to see whether that is still there.
        for (program in listOf("/Applications/RingABell.app/Contents/MacOS/RingABell", "/A&B/Ring <A> Bell", "/opt/ring a \"bell\" 100%\\x")) {
            assertEquals(program, Autostart.started(if (MAC) Autostart.agent(program) else Autostart.entry(program)))
        }
        assertEquals(null, Autostart.started("something else"))
    }

    @Test
    fun damagedFilesAreRepairedOrReported() {
        val shared = home("shared")
        val homes = listOf(home("a"), home("b"))
        val books = homes.map { openBook(it) {} }
        val settings = homes.map { Settings(it.resolve("settings.properties")).apply { folder = shared } }
        fun run(i: Int) = sync(books[i], settings[i], homes[i])
        books.forEach { it.add("Müll", LocalDateTime.of(2026, 12, 24, 9, 0), null, Language.GERMAN) }
        repeat(2) { run(0); run(1) }
        val files = settings.map { shared.resolve("ringabell-${it.device}.json") }
        val good = files.map { Files.readAllBytes(it) }
        for (damage in listOf(ByteArray(0), good[0].copyOf(99), byteArrayOf(0, -1, 17), good[0].copyOf().also { it[it.size / 2]++ })) {
            // Its own is written again.
            Files.write(files[1], damage)
            assertFalse(run(1).failed)
            assertTrue(Files.readAllBytes(files[1]).contentEquals(good[1]))
            // Another one's is left out, and named if it stays so.
            Files.write(files[0], damage)
            assertEquals(SyncState(shared, null, 0), run(1).copy(read = null))
            Files.setLastModifiedTime(files[0], java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(700)))
            assertEquals(files[0].fileName.toString(), run(1).broken)
            assertEquals(2, books[1].reminders.size)
            run(0)
            assertEquals(SyncState(shared, null, 1), run(1).copy(read = null))
        }
    }

    @Test
    fun whatIsLostHereComesBackFromTheFolder() {
        val shared = home("shared")
        val home = home("a")
        val settings = Settings(home.resolve("settings.properties")).apply { folder = shared }
        val first = openBook(home) {}
        first.add("Tee", LocalDateTime.of(2026, 12, 24, 9, 0), null, Language.GERMAN)
        assertFalse(sync(first, settings, home).failed)
        // The file of the reminders is damaged: the list starts empty, and somebody is told.
        Files.writeString(home.resolve("reminders.json"), "{ half")
        var told = false
        val second = openBook(home, { told = true }) {}
        assertTrue(told)
        assertTrue(second.reminders.isEmpty())
        // Its own file in the folder is read like any other, not overwritten with nothing.
        assertEquals(SyncState(shared, null, 0), sync(second, settings, home).copy(read = null))
        assertEquals(listOf("Tee"), second.reminders.map { it.sentence })
        // Not text at all.
        Files.write(home.resolve("reminders.json"), byteArrayOf(-1, -2, 0, 17))
        assertTrue(openBook(home) {}.reminders.isEmpty())
    }

    @Test
    fun withAPasswordNobodyElseReadsTheFolder() {
        val shared = home("shared")
        val homes = listOf(home("a"), home("b"), home("c"))
        val books = homes.map { openBook(it) {} }
        val settings = homes.map { Settings(it.resolve("settings.properties")).apply { folder = shared } }
        fun run(i: Int) = sync(books[i], settings[i], homes[i])
        fun names() = Files.list(shared).use { all -> all.map { it.fileName.toString() }.sorted().toList() }
        books[0].add("Zahnarzt morgen um 15 Uhr", LocalDateTime.of(2026, 12, 24, 9, 0), null, Language.GERMAN)
        books[1].add("Kuchen backen", LocalDateTime.of(2026, 12, 24, 9, 0), null, Language.GERMAN)
        repeat(2) { run(0); run(1) }
        assertEquals(2, books[1].reminders.size)

        // The first computer gets a password: its file is sealed, and the one to be read is gone.
        settings[0].key = folderKey(shared, "Glocke im Turm")
        val first = run(0)
        assertTrue(first.sealed)
        assertEquals(listOf("ringabell-${settings[0].device}.sealed", "ringabell-${settings[1].device}.json"), names().sortedBy { it.substringAfter('.') == "json" })
        assertFalse("Zahnarzt" in String(Files.readAllBytes(shared.resolve("ringabell-${settings[0].device}.sealed")), Charsets.ISO_8859_1))
        // It no longer reads what is not sealed, and says so; the other cannot read the sealed one, and says so.
        assertEquals("ringabell-${settings[1].device}.json", first.unsealed)
        assertEquals("ringabell-${settings[0].device}.sealed", run(1).locked)
        books[0].add("Geheim", LocalDateTime.of(2026, 12, 24, 10, 0), null, Language.GERMAN)
        run(0); run(1)
        assertFalse(books[1].reminders.any { it.sentence == "Geheim" })

        // A wrong password is refused; the right one takes the salt that is there and agrees.
        kotlin.test.assertFailsWith<de.schliweb.ringabell.core.Locked> { folderKey(shared, "Glocke im Turn") }
        settings[1].key = folderKey(shared, "Glocke im Turm")
        repeat(2) { run(1); run(0) }
        assertEquals(SyncState(shared, null, 1, sealed = true), run(0).copy(read = null))
        assertEquals(setOf("Zahnarzt morgen um 15 Uhr", "Kuchen backen", "Geheim"), books[1].reminders.map { it.sentence }.toSet())
        assertEquals(books[0].reminders.map { it.uid }.toSet(), books[1].reminders.map { it.uid }.toSet())
        assertTrue(names().all { it.endsWith(".sealed") })
        // Nothing is written again while nothing changes.
        val before = names().map { Files.readAllBytes(shared.resolve(it)).toList() }
        run(0); run(1)
        assertEquals(before, names().map { Files.readAllBytes(shared.resolve(it)).toList() })
        // The key is there after a restart.
        assertEquals(settings[0].key.toString(), Settings(homes[0].resolve("settings.properties")).key.toString())

        // A third computer without the password reads nothing, and what it writes is not read.
        books[2].add("Fremd", LocalDateTime.of(2026, 12, 24, 11, 0), null, Language.GERMAN)
        assertNotNull(run(2).locked)
        assertEquals(1, books[2].reminders.size)
        run(0)
        assertFalse(books[0].reminders.any { it.sentence == "Fremd" })

        // Without the password again: to be read, and the sealed file is gone.
        settings[0].key = null
        run(0)
        assertTrue("ringabell-${settings[0].device}.json" in names())
        assertFalse("ringabell-${settings[0].device}.sealed" in names())
    }

    @Test
    fun aNewerFileIsNotCalledDamaged() {
        val shared = home("shared")
        val home = home("a")
        val settings = Settings(home.resolve("settings.properties")).apply { folder = shared }
        val book = openBook(home) {}
        val file = shared.resolve("ringabell-0123456789ab.json")
        Files.writeString(file, """{"version":2,"reminders":[]}""")
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.from(Instant.now().minusSeconds(700)))
        val state = sync(book, settings, home)
        assertEquals(null, state.broken)
        assertEquals(file.fileName.toString(), state.newer)
    }

    @Test
    fun aRecordingWithoutAReminderGetsOne() {
        val home = home("a")
        val recordings = Files.createDirectories(home.resolve("recordings"))
        val samples = FloatArray(1600) { 0.1f }
        de.schliweb.ringabell.core.WavFile(recordings.resolve("1798102800000.wav").toFile(), 16_000).use { it.add(samples) }
        Files.createFile(recordings.resolve("1798102800001.wav"))
        val app = App(home, object : Bell() {
            override fun start(recording: java.nio.file.Path?, pieces: List<ClosedFloatingPointRange<Double>>?) = Unit
            override fun stop() = Unit
        })
        try {
            app.start()
            val reminder = app.book.reminders.single()
            assertEquals("1798102800000.wav", reminder.recording)
            assertEquals("", reminder.sentence)
            assertFalse(Files.exists(recordings.resolve("1798102800001.wav")))
        } finally {
            app.end()
        }
    }

    @Test
    fun aSecondClickOnDoneSkipsNothing() {
        val app = App(home("a"), object : Bell() {
            override fun start(recording: java.nio.file.Path?, pieces: List<ClosedFloatingPointRange<Double>>?) = Unit
            override fun stop() = Unit
        })
        try {
            speak(Language.GERMAN)
            app.type("Jeden Tag um 15 Uhr Tee")
            val shown = app.book.reminders.single()
            val first = shown.due
            assertTrue(first != null)
            app.finish(shown.id, first)
            val next = app.book.reminders.single().due
            assertTrue(next!! > first)
            // The window still shows the old one.
            app.finish(shown.id, first)
            app.later(shown.id, 10, first)
            assertEquals(next, app.book.reminders.single().due)
            assertEquals(null, app.book.reminders.single().later)
        } finally {
            speak(null)
            app.end()
        }
    }

    /** Everything somebody can do to a reminder, through real files, seen by the other device. */
    @Test
    fun everyActionReachesTheOtherDevice() {
        val shared = home("shared")
        class Device(name: String) {
            val home: Path = home(name)
            val recordings: Path = Files.createDirectories(home.resolve("recordings"))
            val settings = Settings(home.resolve("settings.properties")).also { it.folder = shared }
            val book = openBook(home) {}
            fun sync() = assertEquals(false, sync(book, settings, recordings).failed)
            fun of(uid: String) = book.reminders.single { it.uid == uid }
        }
        val zone = java.time.ZoneId.systemDefault()
        val said = java.time.LocalDateTime.now()
        val time = listOf(java.time.LocalTime.of(15, 0))
        fun on(days: Long) = de.schliweb.ringabell.core.Schedule(de.schliweb.ringabell.core.Days.Once(said.toLocalDate().plusDays(days)), time)
        val daily = de.schliweb.ringabell.core.Schedule(de.schliweb.ringabell.core.Days.Daily(1, said.toLocalDate()), time)
        fun now() = java.time.Instant.now()
        val actions = linkedMapOf<String, (de.schliweb.ringabell.core.Reminder) -> de.schliweb.ringabell.core.Reminder>(
            "question answered" to { it.planned("Tee", on(2), now()) },
            "title corrected" to { it.corrected("Kräutertee", it.schedule!!, now(), zone) },
            "time corrected" to { it.corrected(it.title, on(3), now(), zone) },
            "put off" to { it.putOff(now(), java.time.Duration.ofMinutes(10), it.due) },
            "done" to { it.finished(now(), zone, it.due) },
            "planned anew" to { it.corrected(it.title, daily, now(), zone) },
            "done for today" to { it.finished(now(), zone, it.due) },
            "removed" to { it.removed(now()) },
        )
        val a = Device("a")
        val b = Device("b")
        val uid = a.book.add("Tee", said, "a.wav", Language.GERMAN).uid
        a.sync()
        b.sync()
        assertEquals("Tee", b.of(uid).sentence)
        // In turns, so that both directions are used.
        actions.entries.forEachIndexed { i, (name, action) ->
            val (here, there) = if (i % 2 == 0) a to b else b to a
            // It rings there meanwhile: an answer from here has to end that.
            if (name in setOf("put off", "done", "done for today", "removed")) there.book.update(there.of(uid).id) { it.rang(now()) }
            here.book.update(here.of(uid).id, action)
            val expected = de.schliweb.ringabell.core.export(here.book.reminders)
            here.sync()
            there.sync()
            assertEquals(expected, de.schliweb.ringabell.core.export(there.book.reminders), name)
            assertEquals(false, there.of(uid).waiting, name)
            // Nothing comes back with the answer of the other one.
            here.sync()
            assertEquals(expected, de.schliweb.ringabell.core.export(here.book.reminders), name)
        }
    }

    @Test
    fun knowsTheVolume() {
        assertEquals(44, Volume.mac("output volume:44, input volume:73, alert volume:100, output muted:false"))
        assertEquals(0, Volume.mac("output volume:44, input volume:73, alert volume:100, output muted:true"))
        assertEquals(null, Volume.mac("output volume:missing value, input volume:73, alert volume:100, output muted:missing value"))
        assertEquals(40, Volume.linux("Volume: 0.40"))
        assertEquals(40, Volume.linux("Volume: 0,40"))
        assertEquals(0, Volume.linux("Volume: 0.40 [MUTED]"))
        assertEquals(null, Volume.linux(""))
    }

    @Test
    fun showsMarkdown() {
        assertEquals(
            "<html><body><h2>Hilfe</h2><p>Tippe auf <b>OK</b> &lt;hier</p><li>eins zwei</li></body></html>",
            html("# Titel\n\n## Hilfe\n\nTippe auf **OK**\n<hier\n\n- eins\n  zwei\n"),
        )
    }

    @Test
    fun speaksBothLanguages() {
        try {
            speak(Language.ENGLISH)
            assertEquals("Done", say("Erledigt", "Done"))
            assertEquals("Friday, 25 December 2026", java.time.LocalDate.of(2026, 12, 25).format(formats.day))
            speak(Language.GERMAN)
            assertEquals("Erledigt", say("Erledigt", "Done"))
            assertEquals("Freitag, 25. Dezember 2026", java.time.LocalDate.of(2026, 12, 25).format(formats.day))
            assertEquals("15:00", java.time.LocalTime.of(15, 0).format(formats.time))
            for (language in Language.entries) {
                for (page in listOf("HELP-desktop", "PRIVACY")) {
                    assertTrue(Files.exists(PROGRAM.resolve("$page.${language.code}.md")), "$page $language")
                }
            }
            val file = folder.resolve("settings.properties")
            Settings(file).language = Language.ENGLISH
            assertEquals(Language.ENGLISH, Settings(file).language)
            Settings(file).language = null
            assertEquals(null, Settings(file).language)
        } finally {
            speak(null)
        }
    }

    /** The library fits this computer, and every model is there. */
    @Test
    fun hearsNothingInSilence() {
        for (language in Language.entries) {
            Tinyasr(PROGRAM, language).use {
                assertEquals("", it.listen(generateSequence { FloatArray(Tinyasr.RATE / 10) }.take(20), listOf("Tee")) {})
            }
        }
    }

    /** RINGABELL_SPEECH_DE and _EN: folders with WAV files named after what is said in them; none is in the repository. */
    @Test
    fun understandsSpeech() {
        val all = Language.entries.associateWith { language ->
            System.getenv("RINGABELL_SPEECH_${language.code.uppercase()}")
                ?.let { Path.of(it).toFile().listFiles { f -> f.extension == "wav" } }.orEmpty()
        }
        assumeTrue(all.values.any { it.isNotEmpty() })
        for ((language, files) in all) if (files.isNotEmpty()) Tinyasr(PROGRAM, language).use { understands(it, files) }
    }

    private fun understands(tinyasr: Tinyasr, files: Array<out java.io.File>) {
        for (file in files) {
            val pcm = AudioSystem.getAudioInputStream(
                AudioFormat(Tinyasr.RATE.toFloat(), 16, 1, true, false), AudioSystem.getAudioInputStream(file),
            ).use { it.readAllBytes() }
            val audio = FloatArray(pcm.size / 2) { ((pcm[2 * it + 1].toInt() shl 8) or (pcm[2 * it].toInt() and 0xFF)) / 32768f }
            val pieces = audio.asSequence().chunked(Tinyasr.RATE / 10) { it.toFloatArray() }
            assertEquals(file.nameWithoutExtension, tinyasr.listen(pieces, likelyWords(emptyList(), tinyasr.language)) {}.removeSuffix("."))
        }
    }
}
