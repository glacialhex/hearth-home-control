import Foundation
import SwiftData
import Testing
@testable import Hearth

/// A link the test drives by hand.
final class FakeLink: BoardLink {
    var status: LinkStatus = .disconnected {
        didSet { onStatusChange?(status) }
    }
    var onLine: ((String) -> Void)?
    var onStatusChange: ((LinkStatus) -> Void)?
    var sent: [String] = []

    func send(_ line: String) { sent.append(line) }
    func disconnect() { status = .disconnected }
    func board(_ lines: String...) { lines.forEach { onLine?($0) } }
}

@MainActor
@Suite("Home store")
struct HomeStoreTests {
    let store = HomeStore()
    let link = FakeLink()
    let container: ModelContainer

    init() throws {
        container = try ModelContainer(for: DoorEvent.self, configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        store.modelContext = container.mainContext
        store.attachForTesting(link)
        link.status = .connected("Test board")
    }

    private func doorEvents() throws -> [DoorEvent] {
        try container.mainContext.fetch(FetchDescriptor<DoorEvent>(sortBy: [SortDescriptor(\.date)]))
    }

    @Test func asksForStatusOnConnect() {
        #expect(link.sent.contains("STATUS?"))
        #expect(link.sent.first == "")
    }

    @Test func logsOnlyRealDoorChanges() throws {
        link.board("ACK:STATUS?", "DOOR:CLOSED")        // first state: not an event
        link.board("DOOR:CLOSED")                       // same state again: not an event
        link.board("DOOR:OPEN", "DOOR:CLOSED")          // two real changes
        let events = try doorEvents()
        #expect(events.map(\.isOpen) == [true, false])
        #expect(store.doorOpen == false)
    }

    @Test func reconnectingDoesNotLogTheStatusReply() throws {
        link.board("DOOR:CLOSED")
        link.status = .connecting("Test board")
        link.status = .connected("Test board")
        link.board("ACK:STATUS?", "DOOR:OPEN")          // changed while away: time unknown
        #expect(try doorEvents().isEmpty)
        link.board("DOOR:CLOSED")                       // a real change after that
        #expect(try doorEvents().map(\.isOpen) == [false])
    }

    @Test func commandsWaitForTheirAck() {
        link.board("LAMP:0")
        store.setLamp(true)
        #expect(link.sent.last == "LAMP:1")
        #expect(store.shownLamp == true)        // optimistic
        #expect(store.lamp == false)            // not confirmed yet
        link.board("ACK:LAMP:1")
        #expect(store.lamp == true)
        #expect(store.pending.isEmpty)
    }

    @Test func ackFromAnotherPhoneUpdatesState() {
        link.board("PLUG:0")
        link.board("ACK:PLUG:1")               // someone else switched it
        #expect(store.plug == true)
        #expect(store.pending.isEmpty)
    }

    @Test func refusedLockClearsPending() {
        store.setLock(true)
        link.board("ERR:LOCK:1")
        #expect(store.pending.isEmpty)
        #expect(store.notice != nil)
    }

    @Test func alarmRaisesAlertOnceAndTracksState() {
        link.board("LIMIT:30", "TEMP:30.0", "ALARM:0")
        #expect(store.alarm == false)
        link.board("TEMP:30.1", "ALARM:1", "TEMP:30.4")
        #expect(store.alarm == true)
        #expect(store.alarmCount == 1)
        #expect(store.alarmAlert == 30.1)
        link.board("TEMP:30.0", "ALARM:0")
        #expect(store.alarm == false)
        #expect(store.history.count == 4)
    }

    @Test func extrasAppearOnlyWhenReported() {
        #expect(store.hasExtras == false)
        link.board("MOTION:0")
        #expect(store.hasExtras == true)
    }
}

@MainActor
@Suite("Demo board")
struct DemoBoardTests {
    @Test func answersStatusLikeTheFirmware() async throws {
        let demo = DemoBoard()
        var lines: [String] = []
        demo.onLine = { lines.append($0) }
        demo.start()
        try await Task.sleep(for: .milliseconds(800))
        demo.send("STATUS?")
        try await Task.sleep(for: .milliseconds(400))
        demo.disconnect()
        #expect(lines.contains("ACK:STATUS?"))
        #expect(lines.contains { $0.hasPrefix("DOOR:") })
        #expect(lines.contains("LIMIT:30"))
    }
}

/// The awaitable path Siri and Shortcuts use: send, then wait for ACK or ERR.
@MainActor
@Suite("Waiting for the board")
struct PerformTests {
    let store = HomeStore()
    let link = FakeLink()

    init() {
        store.attachForTesting(link)
        link.status = .connected("Test board")
    }

    /// Starts `perform` and returns once the command is on the wire.
    private func start(_ command: BoardCommand) async -> Task<HomeStore.Outcome, Never> {
        let task = Task { await store.perform(command) }
        while !link.sent.contains(command.text) { await Task.yield() }
        return task
    }

    @Test func ackConfirms() async {
        let task = await start(.lamp(true))
        link.board("ACK:LAMP:1")
        #expect(await task.value == .confirmed)
        #expect(store.lamp == true)
    }

    @Test func errRefuses() async {
        link.board("DOOR:OPEN")
        let task = await start(.lock(true))
        link.board("ERR:LOCK:1")
        #expect(await task.value == .refused)
    }

    @Test func ackForAnotherValueDoesNotConfirm() async {
        let task = await start(.plug(true))
        link.board("ACK:PLUG:0")                 // another phone switched it off
        link.board("ACK:PLUG:1")
        #expect(await task.value == .confirmed)
        #expect(store.plug == true)
    }

    @Test func disconnectEndsTheWait() async {
        let task = await start(.limit(30))
        link.status = .disconnected
        #expect(await task.value == .notConnected)
    }

    @Test func notConnectedReturnsAtOnce() async {
        link.status = .disconnected
        #expect(await store.perform(.lamp(true)) == .notConnected)
        #expect(!link.sent.contains("LAMP:1"))
    }

    @Test func silenceTimesOut() async {
        let task = await start(.lamp(false))
        #expect(await task.value == .timedOut)
    }

    @Test func summaryReadsLikeSpeech() {
        link.board("TEMP:31.5", "ALARM:1", "LIMIT:30", "LAMP:1", "PLUG:0", "DOOR:CLOSED", "LOCK:1")
        #expect(store.spokenSummary(unit: .celsius)
            == "It's 31.5 °C, above your 30 °C limit. The lamp is on and the plug is off. The door is closed and locked.")
    }
}
