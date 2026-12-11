import CoreTransferable
import Foundation
import SwiftData
import UniformTypeIdentifiers

/// One door opening or closing, stamped with the phone's clock when the board
/// reported it (the course spec asks the app, not the board, to keep this log).
@Model
final class DoorEvent {
    var date: Date
    var isOpen: Bool
    /// True for events that came from the built-in demo board.
    var isDemo: Bool

    init(date: Date = .now, isOpen: Bool, isDemo: Bool = false) {
        self.date = date
        self.isOpen = isOpen
        self.isDemo = isDemo
    }
}

/// The door log as a CSV file for the share sheet.
nonisolated struct DoorLogCSV: Transferable {
    let text: String

    init(events: [(date: Date, isOpen: Bool, isDemo: Bool)]) {
        let stamp = Date.ISO8601FormatStyle(includingFractionalSeconds: false, timeZone: .current)
        var rows = ["time,event,source"]
        for event in events {
            rows.append("\(stamp.format(event.date)),\(event.isOpen ? "opened" : "closed"),\(event.isDemo ? "demo" : "board")")
        }
        text = rows.joined(separator: "\n") + "\n"
    }

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .commaSeparatedText) { csv in
            Data(csv.text.utf8)
        }
        .suggestedFileName("Door log.csv")
    }
}
