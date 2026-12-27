// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** 16-bit mono WAV whose header is right after every piece, also if the app is ended. */
class WavFile(file: File, private val rate: Int) : AutoCloseable {
    private val out = RandomAccessFile(file, "rw").apply { setLength(0) }
    private var size = 0

    fun add(pcm: FloatArray) {
        val data = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        pcm.forEach { data.putShort((it.coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt().toShort()) }
        out.seek(HEADER + size.toLong())
        out.write(data.array())
        size += data.capacity()
        val header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(HEADER - 8 + size).put("WAVEfmt ".toByteArray())
        header.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2)
        header.putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
        out.seek(0)
        out.write(header.array())
    }

    override fun close() = out.close()

    companion object {
        const val HEADER = 44

        /** What a [WavFile] wrote: its rate and its samples. Null if [file] is not one. */
        fun read(file: File): Pair<Int, FloatArray>? {
            val bytes = try {
                file.readBytes()
            } catch (_: java.io.IOException) {
                return null
            }
            if (bytes.size <= HEADER || String(bytes, 0, 4, Charsets.ISO_8859_1) != "RIFF") return null
            val all = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val rate = all.getInt(24)
            if (all.getShort(20).toInt() != 1 || all.getShort(22).toInt() != 1 || all.getShort(34).toInt() != 16 || rate <= 0) return null
            return rate to FloatArray((bytes.size - HEADER) / 2) { all.getShort(HEADER + 2 * it) / 32768f }
        }
    }
}
