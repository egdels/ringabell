// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PauseTest {
    private val pause = Pause(LocalDateTime.of(2026, 12, 24, 9, 0), Language.GERMAN)

    @Test
    fun endsSoonWhenAllIsSaid() {
        pause.heard("Zahnarzt morgen um 15 Uhr.", 3_000)
        assertFalse(pause.over(6_900))
        assertTrue(pause.over(7_000))
    }

    @Test
    fun waitsWhileSomethingIsMissing() {
        // No title, no time, and seven in the morning or in the evening.
        for (text in listOf("Morgen um 15 Uhr.", "Zahnarzt morgen.", "Zahnarzt morgen um sieben Uhr.")) {
            val pause = Pause(LocalDateTime.of(2026, 12, 24, 9, 0), Language.GERMAN)
            pause.heard(text, 1_000)
            assertFalse(pause.over(10_900), text)
            assertTrue(pause.over(11_000), text)
        }
    }

    @Test
    fun goesOnWithEveryWord() {
        pause.heard("Zahnarzt morgen um 15 Uhr.", 3_000)
        pause.heard("Zahnarzt morgen um 15 Uhr.", 5_000)
        assertTrue(pause.over(7_000))
        pause.heard("Zahnarzt morgen um 15 Uhr 30.", 6_500)
        assertFalse(pause.over(10_000))
    }

    @Test
    fun doesNotListenForeverToNothing() {
        assertFalse(pause.over(29_900))
        assertTrue(pause.over(30_000))
    }

    @Test
    fun doesNotListenForeverToARadio() {
        for (second in 1..119L) {
            pause.heard("Wort ".repeat(second.toInt()), second * 1000)
            assertFalse(pause.over(second * 1000))
        }
        assertTrue(pause.over(120_000))
    }
}
