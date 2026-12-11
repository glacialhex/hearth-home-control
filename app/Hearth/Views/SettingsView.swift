import SwiftUI

struct SettingsView: View {
    @Environment(HomeStore.self) private var store
    @AppStorage(Pref.unit) private var unit: TemperatureUnit = .celsius
    @AppStorage(Pref.temperatureAlerts) private var temperatureAlerts = true
    @AppStorage(Pref.gasAlerts) private var gasAlerts = true
    @AppStorage(Pref.doorAlerts) private var doorAlerts = false
    @AppStorage(Pref.haptics) private var haptics = true
    @State private var showingConnect = false
    @State private var showingLimit = false
    @State private var confirmForget = false

    static let repository = URL(string: "https://github.com/glacialhex/hearth-home-control")!

    var body: some View {
        NavigationStack {
            Form {
                boardSection
                if store.linkKind == .demo, let demo = store.demo {
                    demoSection(demo)
                }
                Section("Temperature") {
                    Picker("Unit", selection: $unit) {
                        Text("Celsius").tag(TemperatureUnit.celsius)
                        Text("Fahrenheit").tag(TemperatureUnit.fahrenheit)
                    }
                    Button {
                        showingLimit = true
                    } label: {
                        LabeledContent("Alarm limit", value: store.limit.map { unit.formatWhole(Double($0), withUnit: true) } ?? "—")
                    }
                    .foregroundStyle(.primary)
                    .disabled(!store.status.isConnected)
                }
                Section {
                    Toggle("Temperature alarm", isOn: $temperatureAlerts)
                    Toggle("Gas alarm", isOn: $gasAlerts)
                    Toggle("Door opened", isOn: $doorAlerts)
                    Toggle("Haptics", isOn: $haptics)
                } header: {
                    Text("Alerts")
                } footer: {
                    Text("Notifications arrive while Hearth is in the background and connected to the board.")
                }
                Section("Tools") {
                    NavigationLink {
                        ConsoleView()
                    } label: {
                        Label("Console", systemImage: "terminal")
                    }
                    Button {
                        store.refresh()
                    } label: {
                        Label("Ask the board for its status", systemImage: "arrow.clockwise")
                    }
                    .disabled(!store.status.isConnected)
                }
                aboutSection
            }
            .navigationTitle("Settings")
            .sheet(isPresented: $showingConnect) { ConnectSheet() }
            .sheet(isPresented: $showingLimit) { LimitSheet() }
            .confirmationDialog("Forget this board?", isPresented: $confirmForget, titleVisibility: .visible) {
                Button("Forget board", role: .destructive) { store.forgetBoard() }
            } message: {
                Text("Hearth stops reconnecting to it. You can pair it again from Connect.")
            }
        }
    }

    private var boardSection: some View {
        Section {
            LabeledContent("Status") { ConnectionPill() }
            if store.linkKind == .bluetooth, store.status.isConnected {
                if let rssi = store.bluetooth.signal {
                    LabeledContent("Signal", value: "\(rssi) dBm")
                }
            }
            if let firmware = store.firmware {
                LabeledContent("Firmware", value: firmware)
            }
            if store.status.isConnected {
                LabeledContent("Status display", value: store.hasDisplay ? "Connected" : "Not fitted")
            }
            Button {
                showingConnect = true
            } label: {
                Label(store.linkKind == .bluetooth ? "Choose another board" : "Connect to a board", systemImage: "antenna.radiowaves.left.and.right")
            }
            if store.linkKind != .demo {
                Button {
                    store.useDemo()
                } label: {
                    Label("Use the demo board", systemImage: "sparkles")
                }
            }
            if store.linkKind != nil {
                Button(role: .destructive) {
                    store.disconnect()
                } label: {
                    Label(store.linkKind == .demo ? "Stop the demo" : "Disconnect", systemImage: "xmark.circle")
                }
            }
            if store.linkKind == .bluetooth, store.bluetooth.rememberedDevice != nil {
                Button(role: .destructive) {
                    confirmForget = true
                } label: {
                    Label("Forget this board", systemImage: "trash")
                }
            }
        } header: {
            Text("Board")
        }
    }

    private func demoSection(_ demo: DemoBoard) -> some View {
        Section {
            Button { demo.toggleDoor() } label: { Label("Open or close the door", systemImage: "door.left.hand.open") }
            Button { demo.heatRoom() } label: { Label("Heat the room past the limit", systemImage: "thermometer.sun") }
            Button { demo.triggerMotion() } label: { Label("Walk past the motion sensor", systemImage: "figure.walk.motion") }
            Button { demo.leakGas() } label: { Label("Simulate a gas leak", systemImage: "aqi.high") }
        } header: {
            Text("Demo board")
        } footer: {
            Text("The demo board follows the same protocol as the real firmware. Door events it creates are marked DEMO in the log.")
        }
    }

    private var aboutSection: some View {
        Section {
            LabeledContent("Version", value: Self.version)
            Link(destination: Self.repository) {
                Label("Source code and wiring guide", systemImage: "chevron.left.forwardslash.chevron.right")
            }
        } header: {
            Text("About")
        } footer: {
            Text("Hearth is the companion app for a TM4C123 LaunchPad home-appliance controller built for CSE322, Introduction to Embedded Systems, Ain Shams University.")
        }
    }

    private static var version: String {
        let info = Bundle.main.infoDictionary
        let short = info?["CFBundleShortVersionString"] as? String ?? "1.0"
        let build = info?["CFBundleVersion"] as? String ?? "1"
        return "\(short) (\(build))"
    }
}
