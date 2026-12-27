// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import java.io.IOException
import java.util.concurrent.TimeUnit

/** A computer has no volume for alarms of its own, so somebody has to be told. */
object Volume {
    private const val LOW = 30

    /** Null if all is well, or if nobody knows. */
    fun problem(): String? {
        val percent = if (MAC) mac(ask("osascript", "-e", "get volume settings")) else linux(ask("wpctl", "get-volume", "@DEFAULT_AUDIO_SINK@"))
        return when {
            percent == null || percent >= LOW -> null
            percent == 0 -> say("Der Ton ist aus. Du hörst nicht, wenn es klingelt.", "The sound is off. You will not hear it ring.")
            else -> say("Der Ton ist sehr leise ($percent %). Vielleicht hörst du nicht, wenn es klingelt.", "The sound is very low ($percent %). You may not hear it ring.")
        }
    }

    /** "output volume:44, input volume:73, alert volume:100, output muted:false"; some devices have no volume. */
    internal fun mac(answer: String): Int? =
        if ("output muted:true" in answer) 0 else Regex("output volume:(\\d+)").find(answer)?.groupValues?.get(1)?.toInt()

    /** "Volume: 0.44 [MUTED]" */
    internal fun linux(answer: String): Int? =
        if ("[MUTED]" in answer) 0
        // "0,44" where the comma is the decimal sign.
        else Regex("Volume: ([\\d.,]+)").find(answer)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()?.let { (it * 100).toInt() }

    private fun ask(vararg question: String): String = try {
        val process = ProcessBuilder(*question).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        if (process.waitFor(5, TimeUnit.SECONDS)) process.inputReader().readText() else "".also { process.destroy() }
    } catch (_: IOException) {
        ""
    }
}
