import Foundation

/// A simulated board that speaks the same protocol as the firmware, so the app can be
/// explored (and reviewed) without hardware. Its rules match `firmware/src/main.c`:
/// TEMP every second, ALARM:1 when the temperature is above the limit and ALARM:0
/// when it is back at the limit or below, DOOR on every change, ACK for each command.
final class DemoBoard: BoardLink {
    static let name = "Demo board"

    private(set) var status: LinkStatus = .disconnected {
        didSet { if status != oldValue { onStatusChange?(status) } }
    }
    var onLine: ((String) -> Void)?
    var onStatusChange: ((LinkStatus) -> Void)?

    private var lamp = false
    private var plug = true
    private var doorOpen = false
    private var locked = false
    private var limit = 30
    private var alarm = false
    private var motion = false
    private var gasAlarm = false
    private var tempTenths = 246
    private var heatUntil: Date?
    private var gasUntil: Date?
    private var light = 58
    private var gas = 6
    private var tick = 0
    private var nextDoorChange = Date().addingTimeInterval(14)
    private var motionUntil: Date?
    private var loop: Task<Void, Never>?

    func start() {
        guard loop == nil else { return }
        status = .connecting(Self.name)
        loop = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(600))
            self?.status = .connected(Self.name)
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard let self, !Task.isCancelled else { return }
                self.step()
            }
        }
    }

    func send(_ line: String) {
        let command = line.trimmingCharacters(in: .whitespaces).uppercased()
        guard !command.isEmpty, status.isConnected else { return }
        Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(Int.random(in: 60...140)))
            self?.handle(command)
        }
    }

    func disconnect() {
        loop?.cancel()
        loop = nil
        status = .disconnected
    }

    // MARK: Demo controls (Settings → Demo board)

    func toggleDoor() {
        setDoor(open: !doorOpen)
        nextDoorChange = Date().addingTimeInterval(.random(in: 25...45))
    }

    func heatRoom() { heatUntil = Date().addingTimeInterval(40) }

    func triggerMotion() {
        motionUntil = Date().addingTimeInterval(6)
        if !motion { motion = true; emit("MOTION:1") }
    }

    func leakGas() { gasUntil = Date().addingTimeInterval(15) }

    // MARK: Simulation

    private func handle(_ command: String) {
        if let parsed = BoardCommand(text: command) {
            switch parsed {
            case .lamp(let on): lamp = on
            case .plug(let on): plug = on
            case .limit(let n):
                guard (-999...999).contains(n) else { emit("ERR:\(command)"); return }
                limit = n
            case .lock(let on):
                guard !(on && doorOpen) else { emit("ERR:\(command)"); return }
                locked = on
            case .extended, .status: break
            }
            emit("ACK:\(command)")
            switch parsed {
            case .status: snapshot()
            case .limit: evaluateAlarm()
            case .lock: emit("LOCK:\(locked ? 1 : 0)")
            default: break
            }
        } else {
            emit("ERR:\(command)")
        }
    }

    private func snapshot() {
        emit("LAMP:\(lamp ? 1 : 0)")
        emit("PLUG:\(plug ? 1 : 0)")
        emit("DOOR:\(doorOpen ? "OPEN" : "CLOSED")")
        emit("TEMP:\(Self.format(tempTenths))")
        emit("ALARM:\(alarm ? 1 : 0)")
        emit("LIMIT:\(limit)")
        emit("MOTION:\(motion ? 1 : 0)")
        emit("LIGHT:\(light)")
        emit("GAS:\(gas)")
        emit("GASALARM:\(gasAlarm ? 1 : 0)")
        emit("LOCK:\(locked ? 1 : 0)")
        emit("OLED:1")
        emit("FW:demo")
    }

    private func step() {
        tick += 1
        let now = Date()

        // Temperature: a slow drift around 24-26 °C, pushed up while the room is "heated".
        let heating = heatUntil.map { now < $0 } ?? false
        let target = heating ? limit * 10 + 22 : 246 + Int(14 * sin(Double(tick) / 40))
        if tempTenths < target { tempTenths += heating ? Int.random(in: 3...6) : Int.random(in: 0...1) }
        else if tempTenths > target { tempTenths -= heating ? 1 : Int.random(in: 0...2) }
        tempTenths += Int.random(in: -1...1)
        emit("TEMP:\(Self.format(tempTenths))")
        evaluateAlarm()

        if now >= nextDoorChange {
            setDoor(open: !doorOpen)
            nextDoorChange = now.addingTimeInterval(doorOpen ? .random(in: 4...9) : .random(in: 30...60))
        }

        let moving = (motionUntil.map { now < $0 } ?? false) || doorOpen
        if moving != motion { motion = moving; emit("MOTION:\(motion ? 1 : 0)") }

        if tick % 3 == 0 {
            light = min(100, max(0, 58 + Int(20 * sin(Double(tick) / 90)) + Int.random(in: -2...2)))
            emit("LIGHT:\(light)")
        }
        let leaking = gasUntil.map { now < $0 } ?? false
        let gasTarget = leaking ? 72 : 6
        gas += gas < gasTarget ? min(9, gasTarget - gas) : -min(4, gas - gasTarget)
        if tick % 3 == 0 || leaking { emit("GAS:\(gas)") }
        let gasHigh = gasAlarm ? gas > 30 : gas >= 40
        if gasHigh != gasAlarm { gasAlarm = gasHigh; emit("GASALARM:\(gasAlarm ? 1 : 0)") }
    }

    private func setDoor(open: Bool) {
        guard open != doorOpen else { return }
        doorOpen = open
        if open && locked { locked = false; emit("LOCK:0") }
        emit("DOOR:\(open ? "OPEN" : "CLOSED")")
    }

    private func evaluateAlarm() {
        let above = tempTenths > limit * 10
        if above != alarm {
            alarm = above
            emit("ALARM:\(alarm ? 1 : 0)")
        }
    }

    private func emit(_ line: String) {
        guard status.isConnected else { return }
        onLine?(line)
    }

    private static func format(_ tenths: Int) -> String {
        let sign = tenths < 0 ? "-" : ""
        let value = abs(tenths)
        return "\(sign)\(value / 10).\(value % 10)"
    }
}
