package com.glacialhex.hearth.protocol

import java.io.ByteArrayOutputStream

/**
 * Turns a byte stream into text lines.
 *
 * Bluetooth LE delivers the board's output in small packets (often 20 bytes) and the
 * HC-05's serial stream arrives in arbitrary pieces, so a line can be split across
 * reads and one read can carry several lines. Lines end in `\n`; `\r` is ignored,
 * blank lines are dropped, and a line longer than [maxLength] is discarded whole
 * instead of being cut into garbage.
 */
class LineFramer(private val maxLength: Int = 160) {
    private val buffer = ByteArrayOutputStream()
    private var discarding = false

    /** Adds the first [count] bytes and returns the lines they complete. */
    fun append(bytes: ByteArray, count: Int = bytes.size): List<String> {
        val lines = mutableListOf<String>()
        for (i in 0 until count) {
            when (val byte = bytes[i]) {
                NEWLINE -> {
                    if (!discarding) {
                        // The protocol is ASCII. Anything else is line noise and is replaced, not fatal.
                        val line = buffer.toByteArray().toString(Charsets.UTF_8).trim()
                        if (line.isNotEmpty()) lines += line
                    }
                    reset()
                }

                CARRIAGE_RETURN -> Unit

                else -> when {
                    discarding -> Unit
                    buffer.size() >= maxLength -> {
                        buffer.reset()
                        discarding = true
                    }
                    else -> buffer.write(byte.toInt())
                }
            }
        }
        return lines
    }

    /** Forgets any half-received line, for a new connection. */
    fun reset() {
        buffer.reset()
        discarding = false
    }

    private companion object {
        const val NEWLINE = '\n'.code.toByte()
        const val CARRIAGE_RETURN = '\r'.code.toByte()
    }
}
