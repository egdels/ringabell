// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Answered by somebody who sees it as it is. */
fun Reminder.done(now: Instant, zone: ZoneId) = finished(now, zone, due)

fun Reminder.put(now: Instant, delay: Duration) = putOff(now, delay, due)
