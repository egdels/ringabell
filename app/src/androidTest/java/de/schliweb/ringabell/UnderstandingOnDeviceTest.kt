// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.schliweb.ringabell.core.understand
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The core's own tests run on the JVM; Android has another engine for the patterns. */
@RunWith(AndroidJUnit4::class)
class UnderstandingOnDeviceTest {
    @Test
    fun patternsWorkOnAndroid() {
        val now = LocalDateTime.of(2026, 12, 24, 9, 0)
        val expected = mapOf(
            "Übermorgen um fünfzehn Uhr dreißig Müll rausbringen." to "Müll rausbringen 2026-12-26T15:30",
            "In anderthalb Stunden Oma anrufen" to "Oma anrufen 2026-12-24T10:30",
            "Zahnarzt am 27. Januar um 15 Uhr." to "Zahnarzt 2027-01-27T15:00",
            "Morgens. Dienstags und Donnerstag um 9 Uhr früh Daily." to "Daily 2026-12-29T09:00",
            "Müll am 27.05. um 15, 17, 18 und 19 Uhr." to "Müll 2027-05-27T15:00",
            "Am dritten März um Viertel nach Neunzahnarzt anrufen, abends" to "Zahnarzt anrufen 2027-03-03T21:15",
        )
        for ((sentence, meaning) in expected) {
            val draft = understand(sentence, now)
            assertEquals(sentence, meaning, "${draft.title} ${draft.schedule?.next(now)}")
        }
    }
}
