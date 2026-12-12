package com.glacialhex.hearth.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class LineFramerTest {
    private fun LineFramer.append(text: String) = append(text.toByteArray())

    @Test fun splitsLinesAcrossPackets() {
        val framer = LineFramer()
        assertEquals(emptyList<String>(), framer.append("TEMP:2"))
        assertEquals(listOf("TEMP:27.5"), framer.append("7.5\nDOOR:OP"))
        assertEquals(listOf("DOOR:OPEN"), framer.append("EN\n"))
    }

    @Test fun handlesSeveralLinesInOnePacket() {
        assertEquals(
            listOf("ACK:LAMP:1", "LAMP:1", "PLUG:0"),
            LineFramer().append("ACK:LAMP:1\nLAMP:1\nPLUG:0\n"),
        )
    }

    @Test fun ignoresCarriageReturnsAndBlankLines() {
        assertEquals(
            listOf("TEMP:20.0", "ALARM:0"),
            LineFramer().append("TEMP:20.0\r\n\r\n\nALARM:0\r\n"),
        )
    }

    @Test fun dropsOverlongLinesWhole() {
        assertEquals(
            listOf("TEMP:1.0"),
            LineFramer(maxLength = 8).append("THIS-IS-WAY-TOO-LONG\nTEMP:1.0\n"),
        )
    }

    @Test fun readsOnlyTheBytesThatArrived() {
        // A serial read fills part of a reused buffer; the rest is left over from before.
        assertEquals(listOf("ALARM:1"), LineFramer().append("ALARM:1\nTEMP:9.9\n".toByteArray(), count = 8))
    }

    @Test fun resetForgetsAHalfLine() {
        val framer = LineFramer()
        framer.append("TEMP:2")
        framer.reset()
        assertEquals(listOf("DOOR:OPEN"), framer.append("DOOR:OPEN\n"))
    }

    @Test fun noiseDoesNotStopTheNextLine() {
        val framer = LineFramer()
        val noise = byteArrayOf(0xFF.toByte(), 0x00, 0xC3.toByte(), '\n'.code.toByte())
        framer.append(noise)
        assertEquals(listOf("TEMP:21.0"), framer.append("TEMP:21.0\n"))
    }
}
