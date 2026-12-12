import AppIntents

/// The phrases Siri knows without any setup. Every phrase names the app, or Siri
/// drops it. Phrases are a promise to people who learned them: only ever add.
nonisolated struct HearthShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: GetHomeStatusIntent(),
            phrases: [
                "Check my home in \(.applicationName)",
                "How's my home in \(.applicationName)",
            ],
            shortTitle: "Check Home",
            systemImageName: "house.fill"
        )
        AppShortcut(
            intent: TurnOnApplianceIntent(),
            phrases: [
                "Turn on the \(\.$appliance) in \(.applicationName)",
                "Switch on the \(\.$appliance) with \(.applicationName)",
            ],
            shortTitle: "Turn On",
            systemImageName: "lightswitch.on"
        )
        AppShortcut(
            intent: TurnOffApplianceIntent(),
            phrases: [
                "Turn off the \(\.$appliance) in \(.applicationName)",
                "Switch off the \(\.$appliance) with \(.applicationName)",
            ],
            shortTitle: "Turn Off",
            systemImageName: "lightswitch.off"
        )
        AppShortcut(
            intent: GetTemperatureIntent(),
            phrases: [
                "What's the temperature in \(.applicationName)",
                "How warm is it in \(.applicationName)",
            ],
            shortTitle: "Temperature",
            systemImageName: "thermometer.medium"
        )
        AppShortcut(
            intent: GetDoorStateIntent(),
            phrases: [
                "Is the door open in \(.applicationName)",
                "Check the door in \(.applicationName)",
            ],
            shortTitle: "Door",
            systemImageName: "door.left.hand.closed"
        )
        AppShortcut(
            intent: LockDoorIntent(),
            phrases: ["Lock the door with \(.applicationName)"],
            shortTitle: "Lock Door",
            systemImageName: "lock.fill"
        )
        AppShortcut(
            intent: UnlockDoorIntent(),
            phrases: ["Unlock the door with \(.applicationName)"],
            shortTitle: "Unlock Door",
            systemImageName: "lock.open.fill"
        )
    }

    static let shortcutTileColor: ShortcutTileColor = .orange
}
