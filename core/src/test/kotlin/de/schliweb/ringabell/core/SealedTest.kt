// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SealedTest {
    private val reminders = listOf(Reminder(1, "Zahnarzt morgen um 15 Uhr", LocalDateTime.of(2026, 12, 24, 9, 0), uid = "a"))
    private val text = export(reminders)

    /** Deriving takes half a second: once for all tests. */
    private val key = FolderKey.of("Glocke im Turm", emptyList())

    @Test
    fun whatIsSealedCanBeOpenedWithThePassword() {
        val sealed = key.seal(text)
        assertEquals(text, key.open(sealed))
        // Nothing of it can be read, and no two are alike.
        assertFalse("Zahnarzt" in String(sealed, Charsets.ISO_8859_1))
        assertFalse(sealed.contentEquals(key.seal(text)))
        // The second device takes the salt from the first one's file.
        val second = FolderKey.of("Glocke im Turm", listOf(sealed))
        assertEquals(key.toString(), second.toString())
        assertEquals(text, second.open(sealed))
        // Kept in the settings and read again.
        assertEquals(text, assertNotNull(FolderKey.of(key.toString())).open(sealed))
        assertNull(FolderKey.of("nonsense"))
        assertNull(FolderKey.of(null))
    }

    @Test
    fun anotherPasswordOpensNothing() {
        val sealed = key.seal(text)
        assertFailsWith<Locked> { FolderKey.of("Glocke im Turn", listOf(sealed)) }
        // A folder of its own: another salt, and so another key even for the same password.
        val other = FolderKey.of("Glocke im Turm", emptyList())
        assertFailsWith<Locked> { other.open(sealed) }
        assertIs<Shared.Locked>(shared(sealed, other))
        assertIs<Shared.Locked>(shared(sealed, null))
    }

    @Test
    fun everyChangeIsNoticed() {
        val sealed = key.seal(text)
        for (at in listOf(0, 3, 4, 19, 20, 31, 32, sealed.size / 2, sealed.size - 1)) {
            val changed = sealed.copyOf().also { it[at] = (it[at] + 1).toByte() }
            assertFalse(shared(changed, key) is Shared.Read, "byte $at")
        }
        assertIs<Shared.Broken>(shared(sealed.copyOf(sealed.size - 1), key))
        // Too short to be a sealed file: not read either.
        assertIs<Shared.Unsealed>(shared(sealed.copyOf(40), key))
        assertIs<Shared.Read>(shared(sealed, key))
    }

    @Test
    fun withAPasswordOnlySealedFilesAreRead() {
        // Whoever can write into the folder must not be able to add a reminder.
        assertIs<Shared.Unsealed>(shared(text.toByteArray(), key))
        assertEquals(1, assertIs<Shared.Read>(shared(text.toByteArray(), null)).reminders.size)
        assertEquals("Zahnarzt morgen um 15 Uhr", assertIs<Shared.Read>(shared(key.seal(text), key)).reminders.single().sentence)
        assertIs<Shared.Newer>(shared(key.seal("""{"version":2,"reminders":[]}"""), key))
        assertIs<Shared.Broken>(shared("{ half".toByteArray(), null))
    }

    @Test
    fun namesOfTheFiles() {
        assertEquals("ringabell-0123456789ab.json", sharedName("0123456789ab", false))
        assertEquals("0123456789ab" to true, sharedFile(sharedName("0123456789ab", true)))
        assertEquals("0123456789ab" to false, sharedFile("ringabell-0123456789ab.json"))
        assertNull(sharedFile("ringabell-0123456789ab.json.new"))
        assertNull(sharedFile("notes.txt"))
        assertTrue(sharedName("0123456789ab", true).endsWith(".sealed"))
    }
}
