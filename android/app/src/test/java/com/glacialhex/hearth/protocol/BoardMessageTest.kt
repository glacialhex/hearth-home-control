package com.glacialhex.hearth.protocol

import com.glacialhex.hearth.protocol.BoardMessage.Ack
import com.glacialhex.hearth.protocol.BoardMessage.Alarm
import com.glacialhex.hearth.protocol.BoardMessage.Diagnostic
import com.glacialhex.hearth.protocol.BoardMessage.Display
import com.glacialhex.hearth.protocol.BoardMessage.Door
import com.glacialhex.hearth.protocol.BoardMessage.Firmware
import com.glacialhex.hearth.protocol.BoardMessage.Gas
import com.glacialhex.hearth.protocol.BoardMessage.GasAlarm
import com.glacialhex.hearth.protocol.BoardMessage.Lamp
import com.glacialhex.hearth.protocol.BoardMessage.Light
import com.glacialhex.hearth.protocol.BoardMessage.Limit
import com.glacialhex.hearth.protocol.BoardMessage.Lock
import com.glacialhex.hearth.protocol.BoardMessage.Motion
import com.glacialhex.hearth.protocol.BoardMessage.Plug
import com.glacialhex.hearth.protocol.BoardMessage.Refused
import com.glacialhex.hearth.protocol.BoardMessage.Temperature
import com.glacialhex.hearth.protocol.BoardMessage.Unknown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardMessageTest {
    @Test fun parsesEveryMessage() {
        val cases = mapOf(
            "TEMP:27.5" to Temperature(27.5),
            "TEMP:-3.2" to Temperature(-3.2),
            "TEMP:30" to Temperature(30.0),
            "DOOR:OPEN" to Door(open = true),
            "DOOR:CLOSED" to Door(open = false),
            "ALARM:1" to Alarm(true),
            "ALARM:0" to Alarm(false),
            "ACK:LAMP:1" to Ack("LAMP:1"),
            "ACK:STATUS?" to Ack("STATUS?"),
            "ACK:limit:28" to Ack("LIMIT:28"),
            "ERR:FOO" to Refused("FOO"),
            "LAMP:1" to Lamp(true),
            "PLUG:0" to Plug(false),
            "LIMIT:-5" to Limit(-5),
            "MOTION:1" to Motion(true),
            "LIGHT:64" to Light(64),
            "GAS:150" to Gas(100),
            "GASALARM:1" to GasAlarm(true),
            "LOCK:0" to Lock(false),
            "OLED:1" to Display(true),
            "FW:1.1.0" to Firmware("1.1.0"),
            "# booted" to Diagnostic("booted"),
            " temp: 21.0 " to Temperature(21.0),
        )
        for ((line, expected) in cases) assertEquals(line, expected, BoardMessage.parse(line))
    }

    @Test fun rejectsMalformedLines() {
        val lines = listOf(
            "TEMP:abc", "DOOR:AJAR", "ALARM:2", "LAMP:on", "HELLO", "LIMIT:",
            // Kotlin's own number parsing would accept all of these.
            "TEMP:NaN", "TEMP:27.5f", "TEMP:1e9", "TEMP:0x1p3", "TEMP:Infinity", "LIMIT:٣٠",
        )
        for (line in lines) assertEquals(line, Unknown(line), BoardMessage.parse(line))
    }

    @Test fun commandTextMatchesTheProtocol() {
        assertEquals("LAMP:1", BoardCommand.Lamp(true).text)
        assertEquals("PLUG:0", BoardCommand.Plug(false).text)
        assertEquals("LIMIT:30", BoardCommand.Limit(30).text)
        assertEquals("LIMIT:-4", BoardCommand.Limit(-4).text)
        assertEquals("STATUS?", BoardCommand.Status.text)
        assertEquals("LOCK:1", BoardCommand.Lock(true).text)
        assertEquals("EXT:1", BoardCommand.Extended(true).text)
    }

    @Test fun commandsParseBackFromTheirText() {
        assertEquals(BoardCommand.Limit(28), BoardCommand.parse("limit:28"))
        assertEquals(BoardCommand.Status, BoardCommand.parse(" status? "))
        assertNull(BoardCommand.parse("LAMP:2"))
        assertNull(BoardCommand.parse("LIMIT:"))
        assertNull(BoardCommand.parse("FOO"))
        assertEquals(BoardCommand.Limit(30).key, BoardCommand.Limit(31).key)
        assertEquals("STATUS", BoardCommand.Status.key)
    }
}
