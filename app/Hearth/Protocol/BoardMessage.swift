import Foundation

/// One line sent by the board, parsed.
///
/// The course protocol defines `TEMP`, `DOOR`, `ALARM` and `ACK`. The rest are this
/// project's extensions; the board sends them on the BLE link and over USB, and on
/// the HC-05 link only after the app asks for them with `EXT:1`.
nonisolated enum BoardMessage: Equatable, Sendable {
    case temperature(Double)        // TEMP:27.5   (°C)
    case door(open: Bool)           // DOOR:OPEN | DOOR:CLOSED
    case alarm(Bool)                // ALARM:1 | ALARM:0
    case ack(String)                // ACK:<command as received>
    case error(String)              // ERR:<command>
    case lamp(Bool)                 // LAMP:1     (status reply, or SW1 on the board)
    case plug(Bool)                 // PLUG:1     (status reply, or SW2 on the board)
    case limit(Int)                 // LIMIT:30   (status reply)
    case motion(Bool)               // MOTION:1   PIR sensor
    case light(Int)                 // LIGHT:64   ambient light, 0-100 %
    case gas(Int)                   // GAS:12     gas / smoke level, 0-100 %
    case gasAlarm(Bool)             // GASALARM:1
    case lock(Bool)                 // LOCK:1     servo latch locked
    case display(Bool)              // OLED:1     status screen found on I2C
    case firmware(String)           // FW:1.1.0
    case diagnostic(String)         // # free text (USB console only)
    case unknown(String)

    init(line raw: String) {
        let line = raw.trimmingCharacters(in: .whitespaces)
        if line.hasPrefix("#") {
            self = .diagnostic(String(line.dropFirst()).trimmingCharacters(in: .whitespaces))
            return
        }
        guard let colon = line.firstIndex(of: ":") else {
            self = .unknown(line)
            return
        }
        let key = line[..<colon].uppercased()
        let value = String(line[line.index(after: colon)...]).trimmingCharacters(in: .whitespaces)
        let flag = Self.flag(value)

        switch key {
        case "TEMP":
            if let celsius = Double(value), celsius.isFinite { self = .temperature(celsius) } else { self = .unknown(line) }
        case "DOOR":
            switch value.uppercased() {
            case "OPEN": self = .door(open: true)
            case "CLOSED", "CLOSE": self = .door(open: false)
            default: self = .unknown(line)
            }
        case "ACK": self = .ack(value.uppercased())
        case "ERR": self = .error(value)
        case "ALARM": self = flag.map(BoardMessage.alarm) ?? .unknown(line)
        case "LAMP": self = flag.map(BoardMessage.lamp) ?? .unknown(line)
        case "PLUG": self = flag.map(BoardMessage.plug) ?? .unknown(line)
        case "MOTION": self = flag.map(BoardMessage.motion) ?? .unknown(line)
        case "GASALARM": self = flag.map(BoardMessage.gasAlarm) ?? .unknown(line)
        case "LOCK": self = flag.map(BoardMessage.lock) ?? .unknown(line)
        case "OLED": self = flag.map(BoardMessage.display) ?? .unknown(line)
        case "LIMIT": self = Int(value).map(BoardMessage.limit) ?? .unknown(line)
        case "LIGHT": self = Int(value).map { .light(min(max($0, 0), 100)) } ?? .unknown(line)
        case "GAS": self = Int(value).map { .gas(min(max($0, 0), 100)) } ?? .unknown(line)
        case "FW": self = .firmware(value)
        default: self = .unknown(line)
        }
    }

    private static func flag(_ value: String) -> Bool? {
        switch value {
        case "1": true
        case "0": false
        default: nil
        }
    }
}

/// A command the app sends. `text` is the exact line (without the newline), and the
/// board confirms it with `ACK:<text>`.
nonisolated enum BoardCommand: Hashable, Sendable {
    case lamp(Bool)
    case plug(Bool)
    case limit(Int)
    case status
    case lock(Bool)
    case extended(Bool)

    var text: String {
        switch self {
        case .lamp(let on): "LAMP:\(on ? 1 : 0)"
        case .plug(let on): "PLUG:\(on ? 1 : 0)"
        case .limit(let celsius): "LIMIT:\(celsius)"
        case .status: "STATUS?"
        case .lock(let locked): "LOCK:\(locked ? 1 : 0)"
        case .extended(let on): "EXT:\(on ? 1 : 0)"
        }
    }

    /// Commands that change the same setting share a key, so a newer one replaces an
    /// older one that is still waiting for its ACK.
    var key: String {
        String(text.prefix(while: { $0 != ":" && $0 != "?" }))
    }

    init?(text raw: String) {
        let text = raw.trimmingCharacters(in: .whitespaces).uppercased()
        if text == "STATUS?" { self = .status; return }
        let parts = text.split(separator: ":", maxSplits: 1).map(String.init)
        guard parts.count == 2 else { return nil }
        let on: Bool? = parts[1] == "1" ? true : parts[1] == "0" ? false : nil
        switch parts[0] {
        case "LAMP": guard let on else { return nil }; self = .lamp(on)
        case "PLUG": guard let on else { return nil }; self = .plug(on)
        case "LOCK": guard let on else { return nil }; self = .lock(on)
        case "EXT": guard let on else { return nil }; self = .extended(on)
        case "LIMIT": guard let n = Int(parts[1]) else { return nil }; self = .limit(n)
        default: return nil
        }
    }
}
