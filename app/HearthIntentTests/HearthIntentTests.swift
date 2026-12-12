import AppIntentsTesting
import XCTest

/// Runs Hearth's intents the way Siri and Shortcuts do: out of process, against the
/// installed app, here talking to the built-in demo board.
final class HearthIntentTests: XCTestCase {
    let definitions = IntentDefinitions(bundleIdentifier: "com.glacialhex.hearth")

    override func setUp() async throws {
        try await super.setUp()
        continueAfterFailure = false
        await MainActor.run {
            let app = XCUIApplication()
            // "link.last" is the app's own preference: start on the demo board.
            app.launchArguments += ["-link.last", "demo"]
            app.launch()
        }
    }

    func testLampAndPlugSwitch() async throws {
        try await definitions.intents["TurnOnApplianceIntent"].makeIntent(appliance: "lamp").run()
        try await definitions.intents["TurnOffApplianceIntent"].makeIntent(appliance: "lamp").run()
        try await definitions.intents["TurnOnApplianceIntent"].makeIntent(appliance: "plug").run()
        try await definitions.intents["TurnOffApplianceIntent"].makeIntent(appliance: "plug").run()
    }

    func testTemperatureIsPlausible() async throws {
        let result = try await definitions.intents["GetTemperatureIntent"].makeIntent().run()
        let celsius: Double = try result.value
        XCTAssert((10...60).contains(celsius), "demo board said \(celsius) °C")
    }

    func testHomeStatusMentionsEverything() async throws {
        let result = try await definitions.intents["GetHomeStatusIntent"].makeIntent().run()
        let summary: String = try result.value
        XCTAssert(summary.contains("°"), summary)
        XCTAssert(summary.contains("lamp"), summary)
        XCTAssert(summary.contains("door"), summary)
    }

    func testLatchLocksAndUnlocks() async throws {
        let door = try await definitions.intents["GetDoorStateIntent"].makeIntent().run()
        let open: Bool = try door.value
        XCTAssertFalse(open, "the demo board starts with the door closed")
        try await definitions.intents["LockDoorIntent"].makeIntent().run()
        try await definitions.intents["UnlockDoorIntent"].makeIntent().run()
    }

    func testLimitOutsideTheRangeIsRejected() async throws {
        try await definitions.intents["SetTemperatureLimitIntent"].makeIntent(celsius: 35).run()
        do {
            try await definitions.intents["SetTemperatureLimitIntent"].makeIntent(celsius: 500).run()
            XCTFail("a 500 °C limit should not be accepted")
        } catch {
            // expected: outside the parameter's range
        }
        try await definitions.intents["SetTemperatureLimitIntent"].makeIntent(celsius: 30).run()
    }
}
