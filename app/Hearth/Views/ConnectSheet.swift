import SwiftUI

struct ConnectSheet: View {
    @Environment(HomeStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var showOthers = false

    var body: some View {
        let ble = store.bluetooth
        let boards = ble.devices.filter(\.isLikelyBoard).sorted { $0.rssi > $1.rssi }
        let others = ble.devices.filter { !$0.isLikelyBoard }.sorted { $0.rssi > $1.rssi }
        NavigationStack {
            List {
                if let problem = bluetoothProblem {
                    Section {
                        ContentUnavailableView(problem.title, systemImage: "antenna.radiowaves.left.and.right.slash",
                                               description: Text(problem.detail))
                    }
                }

                Section {
                    if boards.isEmpty {
                        HStack(spacing: 12) {
                            ProgressView()
                            Text("Looking for HM-10 and other BLE serial modules…").foregroundStyle(.secondary)
                        }
                        .font(.subheadline)
                    }
                    ForEach(boards) { device in
                        deviceRow(device)
                    }
                } header: {
                    Text("Boards nearby")
                } footer: {
                    Text("Power the board and keep the iPhone within a few metres. The BLE module's LED blinks until a phone connects.")
                }

                if !others.isEmpty {
                    Section("Other Bluetooth devices", isExpanded: $showOthers) {
                        ForEach(others) { device in deviceRow(device) }
                    }
                }

                Section {
                    Button {
                        store.useDemo()
                        dismiss()
                    } label: {
                        Label("Use the demo board", systemImage: "sparkles")
                    }
                } footer: {
                    Text("iPhones can only use Bluetooth LE, so they can't see the HC-05 module. Hearth talks to the board through an HM-10 (or compatible) BLE module wired to PE4/PE5; the HC-05 stays connected for Android phones.")
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("Connect")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
            .onAppear { ble.startScan() }
            .onDisappear { ble.stopScan() }
            .onChange(of: store.status) { _, status in
                if status.isConnected, store.linkKind == .bluetooth { dismiss() }
            }
        }
    }

    private func deviceRow(_ device: DiscoveredDevice) -> some View {
        let connecting = store.status == .connecting(device.name) && store.linkKind == .bluetooth
        let connected = store.status == .connected(device.name) && store.linkKind == .bluetooth
        return Button {
            store.connect(to: device.id)
        } label: {
            HStack(spacing: 12) {
                IconBadge(systemName: device.isLikelyBoard ? "cpu" : "dot.radiowaves.left.and.right",
                          color: device.isLikelyBoard ? .ember : .gray, filled: device.isLikelyBoard, size: 34)
                VStack(alignment: .leading, spacing: 2) {
                    Text(device.name).font(.body.weight(.medium)).foregroundStyle(.primary)
                    Text("\(device.rssi) dBm").font(.caption).foregroundStyle(.secondary).monospacedDigit()
                }
                Spacer()
                if connecting { ProgressView() }
                else if connected { Image(systemName: "checkmark.circle.fill").foregroundStyle(.green) }
                else { SignalBars(rssi: device.rssi) }
            }
        }
        .accessibilityLabel("\(device.name), signal \(device.rssi) dBm")
    }

    private var bluetoothProblem: (title: String, detail: String)? {
        switch store.bluetooth.status {
        case .bluetoothOff: ("Bluetooth is off", "Turn on Bluetooth in Control Center.")
        case .unauthorized: ("Bluetooth not allowed", "Allow Bluetooth for Hearth in Settings → Privacy & Security → Bluetooth.")
        case .unsupported: ("Bluetooth LE unavailable", "This device can't use Bluetooth LE.")
        default: nil
        }
    }
}
