import AppIntents
import Foundation

// Siri, Shortcuts and Spotlight actions. They run in the app's own process (the app
// may be started in the background), reach the board through the link the app used
// last, and wait for the board's ACK before saying anything happened.
//
// Type names, AppEnum raw values and phrases are saved in people's shortcuts: add new
// ones, but never rename or remove shipped ones.

// MARK: - Appliance

nonisolated enum Appliance: String, AppEnum {
    case lamp = "lamp"
    case plug = "plug"

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Appliance"
    static let caseDisplayRepresentations: [Appliance: DisplayRepresentation] = [
        .lamp: DisplayRepresentation(title: "Lamp", image: .init(systemName: "lightbulb.fill"), synonyms: ["Light"]),
        .plug: DisplayRepresentation(title: "Plug", image: .init(systemName: "powerplug.fill"), synonyms: ["Outlet", "Socket"]),
    ]

    func command(on: Bool) -> BoardCommand {
        self == .lamp ? .lamp(on) : .plug(on)
    }
}

// MARK: - Errors

nonisolated enum HomeIntentError: Error, CustomLocalizedStringResourceConvertible {
    case noBoard, bluetoothOff, unreachable, refused, noAnswer, noLatch, doorOpen, noReading

    var localizedStringResource: LocalizedStringResource {
        switch self {
        case .noBoard: "Hearth isn't connected to a board yet. Open Hearth and connect one, or try the demo board."
        case .bluetoothOff: "Bluetooth is off. Turn it on so Hearth can reach your board."
        case .unreachable: "Hearth couldn't reach your board. Check that it's powered and nearby."
        case .refused: "The board refused that command."
        case .noAnswer: "The board didn't answer. Check that it's powered and nearby."
        case .noLatch: "Your board doesn't have a door latch."
        case .doorOpen: "The door is open. Close it before locking."
        case .noReading: "The board hasn't reported a temperature yet."
        }
    }
}

extension HomeStore {
    /// Gets the board ready for an intent, or says why it can't be reached.
    func readyForIntent() async throws {
        if await waitForBoard() { return }
        switch status {
        case .bluetoothOff: throw HomeIntentError.bluetoothOff
        default: throw linkKind == nil ? HomeIntentError.noBoard : HomeIntentError.unreachable
        }
    }

    /// Sends a command and turns the board's answer into success or a spoken error.
    func runForIntent(_ command: BoardCommand) async throws {
        switch await perform(command) {
        case .confirmed: return
        case .refused: throw HomeIntentError.refused
        case .timedOut: throw HomeIntentError.noAnswer
        case .notConnected: throw HomeIntentError.unreachable
        }
    }
}

// MARK: - Lamp and plug

struct TurnOnApplianceIntent: AppIntent {
    static let title: LocalizedStringResource = "Turn On Appliance"
    static let description = IntentDescription("Switches the lamp or the plug on.")

    @Parameter(title: "Appliance")
    var appliance: Appliance

    @Dependency private var store: HomeStore

    init() {}
    init(appliance: Appliance) { self.appliance = appliance }

    static var parameterSummary: some ParameterSummary {
        Summary("Turn on the \(\.$appliance)")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        try await store.readyForIntent()
        try await store.runForIntent(appliance.command(on: true))
        return .result(dialog: appliance == .lamp ? "The lamp is on." : "The plug is on.")
    }
}

struct TurnOffApplianceIntent: AppIntent {
    static let title: LocalizedStringResource = "Turn Off Appliance"
    static let description = IntentDescription("Switches the lamp or the plug off.")

    @Parameter(title: "Appliance")
    var appliance: Appliance

    @Dependency private var store: HomeStore

    init() {}
    init(appliance: Appliance) { self.appliance = appliance }

    static var parameterSummary: some ParameterSummary {
        Summary("Turn off the \(\.$appliance)")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        try await store.readyForIntent()
        try await store.runForIntent(appliance.command(on: false))
        return .result(dialog: appliance == .lamp ? "The lamp is off." : "The plug is off.")
    }
}

// MARK: - Door latch

struct LockDoorIntent: AppIntent {
    static let title: LocalizedStringResource = "Lock the Door"
    static let description = IntentDescription("Turns the latch to locked. The board won't lock while the door is open.")

    @Dependency private var store: HomeStore

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        try await store.readyForIntent()
        guard await store.waitFor({ store.lock }) != nil else { throw HomeIntentError.noLatch }
        if store.doorOpen == true { throw HomeIntentError.doorOpen }
        try await store.runForIntent(.lock(true))
        return .result(dialog: "The door is locked.")
    }
}

struct UnlockDoorIntent: AppIntent {
    static let title: LocalizedStringResource = "Unlock the Door"
    static let description = IntentDescription("Turns the latch to unlocked. Asks you to unlock your device first.")
    // Opening the door from a locked phone would let anyone holding it in.
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication

    @Dependency private var store: HomeStore

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        try await store.readyForIntent()
        guard await store.waitFor({ store.lock }) != nil else { throw HomeIntentError.noLatch }
        try await store.runForIntent(.lock(false))
        return .result(dialog: "The door is unlocked.")
    }
}

// MARK: - Readings

struct GetTemperatureIntent: AppIntent {
    static let title: LocalizedStringResource = "Get Temperature"
    static let description = IntentDescription("Reads the room temperature from the board, in degrees Celsius.")

    @Dependency private var store: HomeStore

    @MainActor
    func perform() async throws -> some IntentResult & ReturnsValue<Double> & ProvidesDialog {
        try await store.readyForIntent()
        guard let celsius = await store.waitFor({ store.temperature }) else { throw HomeIntentError.noReading }
        let shown = TemperatureUnit.current.format(celsius, withUnit: true)
        let dialog: IntentDialog = store.alarm
            ? "It's \(shown) at home. That's above your limit."
            : "It's \(shown) at home."
        return .result(value: celsius, dialog: dialog)
    }
}

struct GetDoorStateIntent: AppIntent {
    static let title: LocalizedStringResource = "Is the Door Open?"
    static let description = IntentDescription("Checks the door sensor. Returns true when the door is open.")

    @Dependency private var store: HomeStore

    @MainActor
    func perform() async throws -> some IntentResult & ReturnsValue<Bool> & ProvidesDialog {
        try await store.readyForIntent()
        guard let open = await store.waitFor({ store.doorOpen }) else { throw HomeIntentError.noAnswer }
        let dialog: IntentDialog
        if open {
            dialog = "The door is open."
        } else if store.lock == true {
            dialog = "The door is closed and locked."
        } else {
            dialog = "The door is closed."
        }
        return .result(value: open, dialog: dialog)
    }
}

struct GetHomeStatusIntent: AppIntent {
    static let title: LocalizedStringResource = "Check Home"
    static let description = IntentDescription("Sums up the temperature, the lamp, the plug and the door.")

    @Dependency private var store: HomeStore

    @MainActor
    func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
        try await store.readyForIntent()
        _ = await store.waitFor({ store.temperature })
        let summary = store.spokenSummary()
        return .result(value: summary, dialog: "\(summary)")
    }
}

extension HomeStore {
    /// One short paragraph for Siri: alarms first, then the readings.
    func spokenSummary(unit: TemperatureUnit = .current) -> String {
        var sentences: [String] = []
        if gasAlarm { sentences.append("Gas detected!") }
        if let temperature {
            var sentence = "It's \(unit.format(temperature, withUnit: true))"
            if alarm, let limit {
                sentence += ", above your \(unit.formatWhole(Double(limit), withUnit: true)) limit"
            }
            sentences.append(sentence + ".")
        }
        switch (lamp, plug) {
        case let (lamp?, plug?): sentences.append("The lamp is \(lamp ? "on" : "off") and the plug is \(plug ? "on" : "off").")
        case let (lamp?, nil): sentences.append("The lamp is \(lamp ? "on" : "off").")
        case let (nil, plug?): sentences.append("The plug is \(plug ? "on" : "off").")
        case (nil, nil): break
        }
        if let doorOpen {
            if doorOpen {
                sentences.append("The door is open.")
            } else {
                sentences.append(lock == true ? "The door is closed and locked." : "The door is closed.")
            }
        }
        return sentences.isEmpty ? "The board hasn't reported anything yet." : sentences.joined(separator: " ")
    }
}

// MARK: - Settings

struct SetTemperatureLimitIntent: AppIntent {
    static let title: LocalizedStringResource = "Set Temperature Limit"
    static let description = IntentDescription("Sets the temperature that sounds the alarm, in whole degrees Celsius.")

    @Parameter(title: "Limit (°C)", inclusiveRange: (-40, 125))
    var celsius: Int

    @Dependency private var store: HomeStore

    static var parameterSummary: some ParameterSummary {
        Summary("Set the temperature limit to \(\.$celsius) °C")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        try await store.readyForIntent()
        try await store.runForIntent(.limit(celsius))
        let shown = TemperatureUnit.current.formatWhole(Double(celsius), withUnit: true)
        return .result(dialog: "The alarm limit is now \(shown).")
    }
}
