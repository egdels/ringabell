// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import de.schliweb.ringabell.core.Language
import de.schliweb.ringabell.core.Transcript
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_FLOAT
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_LONG
import java.lang.invoke.MethodHandle
import java.nio.file.Files
import java.nio.file.Path

/** Speech to text on this computer, in one [language]. Not thread-safe: one thread uses it. */
class Tinyasr(program: Path, val language: Language) : AutoCloseable {
    private val symbols = SymbolLookup.libraryLookup(
        listOf("libtinyasr.dylib", "libtinyasr.so").map(program::resolve).firstOrNull(Files::exists)
            ?: throw IllegalStateException(say("Die Spracherkennung fehlt in $program.", "The speech recognition is missing in $program.")),
        Arena.global(),
    )
    private val new = function("session_new", ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_LONG)
    private val context = function("session_set_context", null, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_FLOAT)
    private val push = function("session_push", ADDRESS, ADDRESS, ADDRESS, JAVA_LONG)
    private val finish = function("session_finish", ADDRESS, ADDRESS)
    private val free = function("session_free", null, ADDRESS)
    private val models: MemorySegment

    init {
        val load = function("load_file", ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_LONG)
        models = Arena.ofConfined().use { arena ->
            val error = arena.allocate(ERROR)
            val loaded = load.invokeWithArguments(
                arena.allocateFrom(program.resolve(language.model).toString()),
                arena.allocateFrom(program.resolve("silero_vad.onnx").toString()), error, ERROR,
            ) as MemorySegment
            check(loaded != MemorySegment.NULL) { error.getString(0) }
            loaded
        }
        function("set_threads", null, ADDRESS, JAVA_INT)
            .invokeWithArguments(models, (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4))
    }

    private fun function(name: String, result: MemoryLayout?, vararg arguments: MemoryLayout): MethodHandle {
        val shape =
            if (result == null) FunctionDescriptor.ofVoid(*arguments) else FunctionDescriptor.of(result, *arguments)
        return Linker.nativeLinker().downcallHandle(symbols.findOrThrow("tinyasr_$name"), shape)
    }

    /** Of what [listen] understood last: [Transcript.times]. */
    var times: String? = null
        private set

    /** Understands [audio], pieces of 16 kHz, until it ends; [onText] gets the text so far. */
    fun listen(audio: Sequence<FloatArray>, words: List<String>, onText: (String) -> Unit): String {
        val session = Arena.ofConfined().use { arena ->
            val error = arena.allocate(ERROR)
            val session = new.invokeWithArguments(
                models, arena.allocateFrom(language.code), MemorySegment.NULL, 0, 0, error, ERROR,
            ) as MemorySegment
            check(session != MemorySegment.NULL) { error.getString(0) }
            val title = arena.allocateFrom(words.joinToString(" "))
            // 0: the library's own strength. With 5 instead of 1.5 it hears these words everywhere.
            context.invokeWithArguments(session, title, MemorySegment.NULL, MemorySegment.NULL, 0f)
            session
        }
        try {
            times = null
            val transcript = Transcript(lead = 0.5)
            fun take(events: Any?) {
                val json = events as MemorySegment
                if (json == MemorySegment.NULL) return
                if (transcript.add(json.reinterpret(Long.MAX_VALUE).getString(0))) onText(transcript.text)
            }
            fun give(pcm: FloatArray) = Arena.ofConfined().use {
                take(push.invokeWithArguments(session, it.allocateFrom(JAVA_FLOAT, *pcm), pcm.size.toLong()))
            }
            // Without quiet at the edges the voice detection misses short sentences.
            val quiet = FloatArray(RATE / 2)
            give(quiet)
            audio.filter { it.isNotEmpty() }.forEach(::give)
            give(quiet)
            take(finish.invokeWithArguments(session))
            times = transcript.times
            return transcript.text
        } finally {
            free.invokeWithArguments(session)
        }
    }

    override fun close() {
        function("free", null, ADDRESS).invokeWithArguments(models)
    }

    companion object {
        const val RATE = 16_000
        private const val ERROR = 512L
    }
}
