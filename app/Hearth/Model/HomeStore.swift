import Foundation
import Observation
import SwiftData

struct TemperatureSample: Identifiable, Equatable {
    let date: Date
    let celsius: Double
    var id: Date { date }
}

struct ConsoleEntry: Identifiable, Equatable {
    enum Direction { case sent, received, note }
    let id = UUID()
    let date: Date
    let direction: Direction
    let text: String
}

/// A short message shown at the top of the screen.
struct Notice: Identifiable, Equatable {
    enum Kind { case info, warning, error }
    let id = UUID()
    let kind: Kind
    let text: String
}

enum LinkKind: String {
    case bluetooth, demo
}

/// The app's single source of truth: link state, the board's last reported state,
/// and the commands waiting for an ACK.
@Observable
final class HomeStore {
    static let ackTimeout: Duration = .seconds(3)
    static let historyWindow: TimeInterval = 30 * 60

    // MARK: Link
    private(set) var linkKind: LinkKind?
    private(set) var status: LinkStatus = .disconnected
    @ObservationIgnored private(set) var link: (any BoardLink)?
    @ObservationIgnored private(set) lazy var bluetooth = BluetoothLink()
    @ObservationIgnored private(set) var demo: DemoBoard?

    // MARK: Board state (last reported)
    private(set) var lamp: Bool?
    private(set) var plug: Bool?
    private(set) var doorOpen: Bool?
    private(set) var temperature: Double?
    private(set) var alarm = false
    private(set) var limit: Int?
    private(set) var motion: Bool?
    private(set) var lastMotion: Date?
    private(set) var light: Int?
    private(set) var gas: Int?
    private(set) var gasAlarm = false
    private(set) var lock: Bool?
    private(set) var hasDisplay = false
    private(set) var firmware: String?
    private(set) var lastHeard: Date?
    private(set) var history: [TemperatureSample] = []
    private(set) var console: [ConsoleEntry] = []

    // MARK: UI events
    var notice: Notice?
    /// Set when an alarm starts, for the foreground alert; the view clears it.
    var alarmAlert: Double?
    private(set) var alarmCount = 0
    private(set) var doorEventCount = 0

    /// Commands sent and not yet confirmed, by setting (LAMP, PLUG, LIMIT, LOCK).
    private(set) var pending: [String: BoardCommand] = [:]

    @ObservationIgnored var modelContext: ModelContext?
    /// Door state as first seen on this connection; only a later change is logged.
    @ObservationIgnored private var sessionDoor: Bool?
    @ObservationIgnored private var timeouts: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private var noticeTask: Task<Void, Never>?
    /// Callers of `perform(_:)` waiting for the board to answer.
    @ObservationIgnored private var waiters: [Waiter] = []

    // MARK: - Lifecycle

    /// Reconnects to whatever the app used last time.
    func resume() {
        switch UserDefaults.standard.string(forKey: Pref.lastLink).flatMap(LinkKind.init(rawValue:)) {
        case .demo: useDemo()
        case .bluetooth where bluetooth.rememberedDevice != nil: useBluetooth()
        default: break
        }
    }

    /// Switches to Bluetooth (creating the central manager reconnects a remembered board).
    func useBluetooth() {
        guard linkKind != .bluetooth else { bluetooth.start(); return }
        attach(bluetooth, kind: .bluetooth)
        bluetooth.start()
    }

    func connect(to device: UUID) {
        useBluetooth()
        bluetooth.connect(to: device)
    }

    func useDemo() {
        guard linkKind != .demo else { return }
        let board = demo ?? DemoBoard()
        demo = board
        attach(board, kind: .demo)
        board.start()
    }

    func disconnect() {
        link?.disconnect()
        if linkKind == .demo {
            demo = nil
            detach()
        }
        UserDefaults.standard.removeObject(forKey: Pref.lastLink)
    }

    func forgetBoard() {
        bluetooth.forget()
        if linkKind == .bluetooth { detach() }
        UserDefaults.standard.removeObject(forKey: Pref.lastLink)
    }

    #if DEBUG
    func attachForTesting(_ testLink: any BoardLink) {
        attach(testLink, kind: .bluetooth)
    }
    #endif

    private func attach(_ newLink: any BoardLink, kind: LinkKind) {
        if let link, link !== newLink { link.disconnect() }
        link = newLink
        linkKind = kind
        UserDefaults.standard.set(kind.rawValue, forKey: Pref.lastLink)
        resetBoardState()
        newLink.onLine = { [weak self] line in self?.receive(line) }
        newLink.onStatusChange = { [weak self] status in self?.linkChanged(status) }
        linkChanged(newLink.status)
        Notifier.requestPermission()
    }

    private func detach() {
        link?.onLine = nil
        link?.onStatusChange = nil
        link = nil
        linkKind = nil
        status = .disconnected
        resetBoardState()
    }

    private func linkChanged(_ newStatus: LinkStatus) {
        let wasConnected = status.isConnected
        status = newStatus
        if newStatus.isConnected && !wasConnected {
            sessionDoor = nil
            note("Connected to \(newStatus.deviceName ?? "board")")
            // A bare newline ends any partial line in the board's buffer; EXT:1 turns on
            // the extra sensor lines; STATUS? fills in everything else.
            link?.send("")
            send(.extended(true))
            send(.status)
        } else if !newStatus.isConnected && wasConnected {
            note("Disconnected")
            sessionDoor = nil
            pending.removeAll()
            timeouts.values.forEach { $0.cancel() }
            timeouts.removeAll()
            finishAll(.notConnected)
        }
    }

    private func resetBoardState() {
        lamp = nil; plug = nil; doorOpen = nil; temperature = nil; alarm = false; limit = nil
        motion = nil; light = nil; gas = nil; gasAlarm = false; lock = nil; hasDisplay = false
        firmware = nil; lastHeard = nil; history = []; pending = [:]; sessionDoor = nil
        finishAll(.notConnected)
    }

    // MARK: - Commands

    func setLamp(_ on: Bool) { send(.lamp(on)) }
    func setPlug(_ on: Bool) { send(.plug(on)) }
    func setLock(_ locked: Bool) {
        if locked, doorOpen == true {
            show(.warning, "Close the door before locking it.")
            return
        }
        send(.lock(locked))
    }
    func setLimit(_ celsius: Int) { send(.limit(celsius)) }
    func refresh() { send(.status) }

    func sendRaw(_ text: String) {
        let line = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !line.isEmpty else { return }
        if let command = BoardCommand(text: line) {
            send(command)
        } else {
            transmit(line)
        }
    }

    func send(_ command: BoardCommand) {
        guard status.isConnected else {
            show(.warning, "Not connected to a board.")
            return
        }
        switch command {
        case .lamp, .plug, .limit, .lock:
            let key = command.key
            pending[key] = command
            timeouts[key]?.cancel()
            timeouts[key] = Task { [weak self] in
                try? await Task.sleep(for: Self.ackTimeout)
                guard !Task.isCancelled else { return }
                self?.timedOut(key: key, command: command)
            }
        case .status, .extended:
            break
        }
        transmit(command.text)
    }

    private func transmit(_ line: String) {
        log(.sent, line)
        link?.send(line)
    }

    private func timedOut(key: String, command: BoardCommand) {
        finish(command, .timedOut)
        guard pending[key] == command else { return }
        pending[key] = nil
        timeouts[key] = nil
        show(.error, "The board didn't confirm \(command.text).")
    }

    /// ACKs are broadcast to every link, so an ACK can also report a change made by
    /// another phone (or the USB console). Either way it states the board's new value.
    private func confirm(_ text: String) {
        guard let command = BoardCommand(text: text) else { return }
        let key = command.key
        if pending[key] == command {
            pending[key] = nil
            timeouts[key]?.cancel()
            timeouts[key] = nil
        }
        switch command {
        case .lamp(let on): lamp = on
        case .plug(let on): plug = on
        case .limit(let n): limit = n
        case .lock(let locked): lock = locked
        case .status, .extended: break
        }
        finish(command, .confirmed)
    }

    private func refused(_ text: String) {
        guard let command = BoardCommand(text: text) else { return }
        if case .extended = command { return }  // firmware 1.0 doesn't know EXT; harmless
        finish(command, .refused)
        let key = command.key
        guard pending[key] == command else { return }
        pending[key] = nil
        timeouts[key]?.cancel()
        timeouts[key] = nil
        if case .lock(true) = command {
            show(.warning, "The board won't lock while the door is open.")
        } else {
            show(.error, "The board refused \(command.text).")
        }
    }

    // MARK: - Waiting for an answer (Siri and Shortcuts)

    enum Outcome: Sendable { case confirmed, refused, timedOut, notConnected }

    private struct Waiter {
        let id: UUID
        let command: BoardCommand
        let continuation: CheckedContinuation<Outcome, Never>
    }

    /// Sends a command and waits until the board confirms it, refuses it, or stays quiet
    /// past the ACK timeout. Only for commands the board ACKs (lamp, plug, limit, lock).
    func perform(_ command: BoardCommand) async -> Outcome {
        guard status.isConnected else { return .notConnected }
        let id = UUID()
        return await withCheckedContinuation { continuation in
            waiters.append(Waiter(id: id, command: command, continuation: continuation))
            send(command)
            // A later command for the same setting cancels this one's ACK timer, so keep
            // a backstop of our own.
            Task { [weak self] in
                try? await Task.sleep(for: Self.ackTimeout + .milliseconds(500))
                self?.finish(id: id, .timedOut)
            }
        }
    }

    /// Brings up the link the app used last (Siri can start the app without showing it)
    /// and waits until the board is connected and has said something.
    func waitForBoard(timeout: Duration = .seconds(10)) async -> Bool {
        if linkKind == nil { resume() }
        guard linkKind != nil else { return false }
        let clock = ContinuousClock()
        let deadline = clock.now + timeout
        while clock.now < deadline {
            if status.isConnected, lastHeard != nil { return true }
            try? await Task.sleep(for: .milliseconds(100))
        }
        return status.isConnected
    }

    /// Waits a little for a value the board reports on its own (STATUS? asks for all of them).
    func waitFor<Value>(_ read: () -> Value?, timeout: Duration = .seconds(3)) async -> Value? {
        let clock = ContinuousClock()
        let deadline = clock.now + timeout
        while clock.now < deadline {
            if let value = read() { return value }
            try? await Task.sleep(for: .milliseconds(100))
        }
        return read()
    }

    private func finish(_ command: BoardCommand, _ outcome: Outcome) {
        let done = waiters.filter { $0.command == command }
        guard !done.isEmpty else { return }
        waiters.removeAll { $0.command == command }
        done.forEach { $0.continuation.resume(returning: outcome) }
    }

    private func finish(id: UUID, _ outcome: Outcome) {
        guard let index = waiters.firstIndex(where: { $0.id == id }) else { return }
        waiters.remove(at: index).continuation.resume(returning: outcome)
    }

    private func finishAll(_ outcome: Outcome) {
        let done = waiters
        waiters.removeAll()
        done.forEach { $0.continuation.resume(returning: outcome) }
    }

    // MARK: - Shown values (pending command wins, so toggles respond instantly)

    var shownLamp: Bool? {
        if case .lamp(let on) = pending["LAMP"] { return on }
        return lamp
    }

    var shownPlug: Bool? {
        if case .plug(let on) = pending["PLUG"] { return on }
        return plug
    }

    var shownLock: Bool? {
        if case .lock(let locked) = pending["LOCK"] { return locked }
        return lock
    }

    var hasExtras: Bool {
        motion != nil || light != nil || gas != nil || lock != nil
    }

    // MARK: - Incoming

    func receive(_ line: String) {
        log(.received, line)
        let now = Date()
        lastHeard = now
        switch BoardMessage(line: line) {
        case .temperature(let celsius):
            temperature = celsius
            history.append(TemperatureSample(date: now, celsius: celsius))
            if let first = history.first, now.timeIntervalSince(first.date) > Self.historyWindow {
                history.removeAll { now.timeIntervalSince($0.date) > Self.historyWindow }
            }
        case .door(let open):
            doorOpen = open
            if let previous = sessionDoor, previous != open {
                recordDoor(open: open, at: now)
            }
            sessionDoor = open
        case .alarm(let on):
            if on && !alarm {
                alarmCount += 1
                alarmAlert = temperature ?? Double(limit ?? 0)
                if UserDefaults.standard.isOn(Pref.temperatureAlerts) {
                    let unit = TemperatureUnit.current
                    let reading = temperature.map { unit.format($0, withUnit: true) } ?? "above the limit"
                    let limitText = limit.map { " (limit \(unit.formatWhole(Double($0), withUnit: true)))" } ?? ""
                    Notifier.post(id: "alarm", title: "Temperature alarm",
                                  body: "The room is at \(reading)\(limitText).", critical: true)
                }
            }
            alarm = on
        case .ack(let text): confirm(text)
        case .error(let text): refused(text)
        case .lamp(let on): if pending["LAMP"] == nil { lamp = on }
        case .plug(let on): if pending["PLUG"] == nil { plug = on }
        case .limit(let n): if pending["LIMIT"] == nil { limit = n }
        case .lock(let locked): if pending["LOCK"] == nil { lock = locked }
        case .motion(let on):
            motion = on
            if on { lastMotion = now }
        case .light(let percent): light = percent
        case .gas(let percent): gas = percent
        case .gasAlarm(let on):
            if on && !gasAlarm, UserDefaults.standard.isOn(Pref.gasAlerts) {
                Notifier.post(id: "gas", title: "Gas detected", body: "The gas sensor reads \(gas ?? 0) %. Air the room.", critical: true)
            }
            gasAlarm = on
        case .display(let present): hasDisplay = present
        case .firmware(let version): firmware = version
        case .diagnostic, .unknown: break
        }
    }

    private func recordDoor(open: Bool, at date: Date) {
        doorEventCount += 1
        let event = DoorEvent(date: date, isOpen: open, isDemo: linkKind == .demo)
        if let modelContext {
            modelContext.insert(event)
            try? modelContext.save()
        }
        if open, UserDefaults.standard.object(forKey: Pref.doorAlerts) as? Bool ?? false {
            Notifier.post(id: "door-\(date.timeIntervalSince1970)", title: "Door opened",
                          body: date.formatted(date: .omitted, time: .standard))
        }
    }

    // MARK: - Console and notices

    private func log(_ direction: ConsoleEntry.Direction, _ text: String) {
        console.append(ConsoleEntry(date: .now, direction: direction, text: text.isEmpty ? "⏎" : text))
        if console.count > 600 { console.removeFirst(console.count - 500) }
    }

    private func note(_ text: String) { log(.note, text) }

    func clearConsole() { console.removeAll() }

    func show(_ kind: Notice.Kind, _ text: String) {
        let notice = Notice(kind: kind, text: text)
        self.notice = notice
        noticeTask?.cancel()
        noticeTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(3.5))
            guard !Task.isCancelled, self?.notice?.id == notice.id else { return }
            self?.notice = nil
        }
    }
}
