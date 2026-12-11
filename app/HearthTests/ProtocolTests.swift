import Testing
@testable import Hearth

@Suite("Line framing")
struct LineFramerTests {
    @Test func splitsLinesAcrossPackets() {
        var framer = LineFramer()
        #expect(framer.append(Array("TEMP:2".utf8)).isEmpty)
        #expect(framer.append(Array("7.5\nDOOR:OP".utf8)) == ["TEMP:27.5"])
        #expect(framer.append(Array("EN\n".utf8)) == ["DOOR:OPEN"])
    }

    @Test func handlesSeveralLinesInOnePacket() {
        var framer = LineFramer()
        #expect(framer.append(Array("ACK:LAMP:1\nLAMP:1\nPLUG:0\n".utf8)) == ["ACK:LAMP:1", "LAMP:1", "PLUG:0"])
    }

    @Test func ignoresCarriageReturnsAndBlankLines() {
        var framer = LineFramer()
        #expect(framer.append(Array("TEMP:20.0\r\n\r\n\nALARM:0\r\n".utf8)) == ["TEMP:20.0", "ALARM:0"])
    }

    @Test func dropsOverlongLinesWhole() {
        var framer = LineFramer(maxLength: 8)
        #expect(framer.append(Array("THIS-IS-WAY-TOO-LONG\nTEMP:1.0\n".utf8)) == ["TEMP:1.0"])
    }
}

@Suite("Board messages")
struct BoardMessageTests {
    @Test(arguments: [
        ("TEMP:27.5", BoardMessage.temperature(27.5)),
        ("TEMP:-3.2", .temperature(-3.2)),
        ("DOOR:OPEN", .door(open: true)),
        ("DOOR:CLOSED", .door(open: false)),
        ("ALARM:1", .alarm(true)),
        ("ALARM:0", .alarm(false)),
        ("ACK:LAMP:1", .ack("LAMP:1")),
        ("ACK:STATUS?", .ack("STATUS?")),
        ("ERR:FOO", .error("FOO")),
        ("LAMP:1", .lamp(true)),
        ("PLUG:0", .plug(false)),
        ("LIMIT:-5", .limit(-5)),
        ("MOTION:1", .motion(true)),
        ("LIGHT:64", .light(64)),
        ("GAS:150", .gas(100)),
        ("GASALARM:1", .gasAlarm(true)),
        ("LOCK:0", .lock(false)),
        ("OLED:1", .display(true)),
        ("FW:1.1.0", .firmware("1.1.0")),
        ("# booted", .diagnostic("booted")),
    ])
    func parses(line: String, expected: BoardMessage) {
        #expect(BoardMessage(line: line) == expected)
    }

    @Test(arguments: ["TEMP:abc", "DOOR:AJAR", "ALARM:2", "LAMP:on", "HELLO", "LIMIT:"])
    func rejectsMalformed(line: String) {
        #expect(BoardMessage(line: line) == .unknown(line))
    }

    @Test func commandTextMatchesTheProtocol() {
        #expect(BoardCommand.lamp(true).text == "LAMP:1")
        #expect(BoardCommand.plug(false).text == "PLUG:0")
        #expect(BoardCommand.limit(30).text == "LIMIT:30")
        #expect(BoardCommand.limit(-4).text == "LIMIT:-4")
        #expect(BoardCommand.status.text == "STATUS?")
        #expect(BoardCommand(text: "limit:28") == .limit(28))
        #expect(BoardCommand(text: "LAMP:2") == nil)
        #expect(BoardCommand.limit(30).key == BoardCommand.limit(31).key)
    }
}
