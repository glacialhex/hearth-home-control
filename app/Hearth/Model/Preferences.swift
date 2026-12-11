import Foundation

/// Keys for settings kept in UserDefaults (read with @AppStorage in views).
enum Pref {
    static let unit = "unit"
    static let temperatureAlerts = "alerts.temperature"
    static let doorAlerts = "alerts.door"
    static let gasAlerts = "alerts.gas"
    static let haptics = "haptics"
    static let lastLink = "link.last"
}

enum TemperatureUnit: String, CaseIterable, Identifiable {
    case celsius, fahrenheit
    var id: Self { self }

    var symbol: String { self == .celsius ? "°C" : "°F" }

    func convert(_ celsius: Double) -> Double {
        self == .celsius ? celsius : celsius * 9 / 5 + 32
    }

    /// "27.5°" style, one decimal.
    func format(_ celsius: Double, withUnit: Bool = false) -> String {
        let value = convert(celsius).formatted(.number.precision(.fractionLength(1)))
        return withUnit ? "\(value) \(symbol)" : "\(value)°"
    }

    /// "30°" style, for limits (whole degrees).
    func formatWhole(_ celsius: Double, withUnit: Bool = false) -> String {
        let value = convert(celsius).formatted(.number.precision(.fractionLength(0)))
        return withUnit ? "\(value) \(symbol)" : "\(value)°"
    }

    static var current: TemperatureUnit {
        TemperatureUnit(rawValue: UserDefaults.standard.string(forKey: Pref.unit) ?? "") ?? .celsius
    }
}

extension UserDefaults {
    /// Bool settings that default to on.
    func isOn(_ key: String) -> Bool {
        object(forKey: key) as? Bool ?? true
    }
}
