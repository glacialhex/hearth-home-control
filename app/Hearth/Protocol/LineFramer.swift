import Foundation

/// Turns a byte stream into text lines.
///
/// Bluetooth LE delivers the board's output in small packets (often 20 bytes), so a
/// line can arrive split across packets, and one packet can carry several lines.
/// Lines end in `\n`; `\r` is ignored, blank lines are dropped, and a line longer
/// than `maxLength` is discarded whole instead of being cut into garbage.
nonisolated struct LineFramer: Sendable {
    let maxLength: Int
    private var buffer: [UInt8] = []
    private var discarding = false

    init(maxLength: Int = 160) {
        self.maxLength = maxLength
    }

    mutating func append(_ bytes: some Sequence<UInt8>) -> [String] {
        var lines: [String] = []
        for byte in bytes {
            switch byte {
            case 0x0A:  // \n
                if !discarding, let line = Self.decode(buffer), !line.isEmpty {
                    lines.append(line)
                }
                buffer.removeAll(keepingCapacity: true)
                discarding = false
            case 0x0D:  // \r
                continue
            default:
                guard !discarding else { continue }
                if buffer.count >= maxLength {
                    buffer.removeAll(keepingCapacity: true)
                    discarding = true
                } else {
                    buffer.append(byte)
                }
            }
        }
        return lines
    }

    mutating func reset() {
        buffer.removeAll()
        discarding = false
    }

    private static func decode(_ bytes: [UInt8]) -> String? {
        // The protocol is ASCII. Anything else is line noise and is replaced, not fatal.
        String(decoding: bytes, as: UTF8.self).trimmingCharacters(in: .whitespaces)
    }
}
