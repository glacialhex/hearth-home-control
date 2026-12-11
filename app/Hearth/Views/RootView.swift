import SwiftUI

enum AppTab: Hashable {
    case home, doorLog, settings
}

struct RootView: View {
    @Environment(HomeStore.self) private var store
    @AppStorage(Pref.haptics) private var haptics = true
    @AppStorage(Pref.unit) private var unit: TemperatureUnit = .celsius
    @State private var tab: AppTab = .home
    @State private var showingLimit = false

    var body: some View {
        @Bindable var store = store
        TabView(selection: $tab) {
            Tab("Home", systemImage: "house.fill", value: .home) {
                HomeView(tab: $tab)
            }
            Tab("Door Log", systemImage: "door.left.hand.open", value: .doorLog) {
                DoorLogView()
            }
            Tab("Settings", systemImage: "gearshape.fill", value: .settings) {
                SettingsView()
            }
        }
        .overlay(alignment: .top) {
            if let notice = store.notice {
                NoticeBanner(notice: notice)
                    .transition(.move(edge: .top).combined(with: .opacity))
                    .onTapGesture { store.notice = nil }
                    .id(notice.id)
            }
        }
        .animation(.spring(duration: 0.35), value: store.notice)
        .alert("Temperature alarm", isPresented: Binding(
            get: { store.alarmAlert != nil },
            set: { if !$0 { store.alarmAlert = nil } }
        )) {
            Button("OK", role: .cancel) {}
            Button("Raise limit") { tab = .home; showingLimit = true }
        } message: {
            Text(alarmMessage)
        }
        .sheet(isPresented: $showingLimit) { LimitSheet() }
        .sensoryFeedback(.warning, trigger: store.alarmCount) { _, _ in haptics }
        .sensoryFeedback(.impact(weight: .light), trigger: store.doorEventCount) { _, _ in haptics }
    }

    private var alarmMessage: String {
        let reading = store.temperature.map { unit.format($0, withUnit: true) } ?? "—"
        let limit = store.limit.map { unit.formatWhole(Double($0), withUnit: true) } ?? "the limit"
        return "The room is at \(reading), above \(limit)."
    }
}
