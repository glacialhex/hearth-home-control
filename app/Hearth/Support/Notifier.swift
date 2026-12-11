import Foundation
import UIKit
import UserNotifications

/// Local notifications for alarms that happen while the app is in the background.
/// (The Bluetooth background mode keeps the link alive, so the board's ALARM line
/// still reaches the app.) In the foreground the app shows its own alert instead.
enum Notifier {
    static func requestPermission() {
        Task {
            _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])
        }
    }

    static func post(id: String, title: String, body: String, critical: Bool = false) {
        guard UIApplication.shared.applicationState != .active else { return }
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.interruptionLevel = critical ? .timeSensitive : .active
        let request = UNNotificationRequest(identifier: id, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
    }
}
