// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell.desktop

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BOOLEAN
import java.lang.foreign.ValueLayout.JAVA_LONG

/** What Java cannot say to a window of macOS. */
object Mac {
    // On all desktops (1), also beside a program in full screen (256).
    private const val EVERYWHERE = 1L + 256L

    private val linker = Linker.nativeLinker()
    private val objc by lazy { SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global()) }

    /** Whether macOS, not only Java, shows a window called [title]; null if it cannot be asked. */
    fun shows(title: String): Boolean? = try {
        var shown = false
        windows(title) {
            if (send(it, "isVisible", JAVA_BOOLEAN) as Boolean && send(it, "isOnActiveSpace", JAVA_BOOLEAN) as Boolean) {
                shown = true
            }
        }
        shown
    } catch (e: Throwable) {
        System.err.println("cannot ask macOS for the window: $e")
        null
    }

    /** Otherwise a window stays on the desktop where it was made, and nobody sees it from another one. */
    fun showEverywhere(title: String) = try {
        windows(title) {
            val number = send(type("NSNumber"), "numberWithLong:", ADDRESS, JAVA_LONG to EVERYWHERE) as MemorySegment
            val values = send(
                type("NSDictionary"), "dictionaryWithObject:forKey:", ADDRESS,
                ADDRESS to number, ADDRESS to text("collectionBehavior"),
            ) as MemorySegment
            // Windows may only be changed on the main thread, and that is not Swing's.
            onMain(it, "setValuesForKeysWithDictionary:", values)
            onMain(it, "orderFrontRegardless", MemorySegment.NULL)
        }
    } catch (e: Throwable) {
        // The window is there all the same, only perhaps on another desktop.
        System.err.println("window not on all desktops: $e")
    }

    private fun windows(title: String, action: (MemorySegment) -> Unit) {
        val pool = call("objc_autoreleasePoolPush", ADDRESS) as MemorySegment
        try {
            val windows = send(send(type("NSApplication"), "sharedApplication"), "windows")
            val count = send(windows, "count", JAVA_LONG) as Long
            for (i in 0 until count) {
                val window = send(windows, "objectAtIndex:", ADDRESS, JAVA_LONG to i) as MemorySegment
                val name = send(send(window, "title"), "UTF8String").reinterpret(Long.MAX_VALUE).getString(0)
                if (name == title) action(window)
            }
        } finally {
            call("objc_autoreleasePoolPop", null, ADDRESS to pool)
        }
    }

    private fun onMain(target: MemorySegment, message: String, argument: MemorySegment) {
        send(
            target, "performSelectorOnMainThread:withObject:waitUntilDone:", null,
            ADDRESS to selector(message), ADDRESS to argument, JAVA_BOOLEAN to false,
        )
    }

    private fun send(target: MemorySegment, message: String) = send(target, message, ADDRESS) as MemorySegment

    private fun send(
        target: MemorySegment, message: String, result: MemoryLayout?, vararg arguments: Pair<MemoryLayout, Any>,
    ): Any? = call("objc_msgSend", result, ADDRESS to target, ADDRESS to selector(message), *arguments)

    private fun type(name: String) = named("objc_getClass", name)

    private fun selector(name: String) = named("sel_registerName", name)

    private fun named(function: String, name: String) = Arena.ofConfined().use {
        call(function, ADDRESS, ADDRESS to it.allocateFrom(name)) as MemorySegment
    }

    private fun text(text: String) = Arena.ofConfined().use {
        send(type("NSString"), "stringWithUTF8String:", ADDRESS, ADDRESS to it.allocateFrom(text)) as MemorySegment
    }

    private fun call(name: String, result: MemoryLayout?, vararg arguments: Pair<MemoryLayout, Any>): Any? {
        val layouts = arguments.map { it.first }.toTypedArray()
        val shape = if (result == null) FunctionDescriptor.ofVoid(*layouts) else FunctionDescriptor.of(result, *layouts)
        return linker.downcallHandle(objc.findOrThrow(name), shape).invokeWithArguments(arguments.map { it.second })
    }
}
