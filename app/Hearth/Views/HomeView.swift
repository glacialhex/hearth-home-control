import AppIntents
import Charts
import SwiftData
import SwiftUI

struct HomeView: View {
    @Binding var tab: AppTab
    @Environment(HomeStore.self) private var store
    @State private var showingConnect = false
    @State private var showingLimit = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    if store.linkKind != nil {
                        HStack {
                            ConnectionPill()
                            Spacer()
                        }
                    }
                    if store.linkKind == nil {
                        WelcomeCard(findBoard: { showingConnect = true }, tryDemo: { store.useDemo() })
                    } else {
                        if store.alarm {
                            AlarmBanner(onRaise: { showingLimit = true })
                                .transition(.move(edge: .top).combined(with: .opacity))
                        }
                        if store.gasAlarm {
                            GasBanner().transition(.move(edge: .top).combined(with: .opacity))
                        }
                        NavigationLink(value: "temperature") {
                            TemperatureCard(onLimit: { showingLimit = true })
                        }
                        .buttonStyle(.plain)
                        HStack(spacing: 14) {
                            ApplianceTile(kind: .lamp)
                            ApplianceTile(kind: .plug)
                        }
                        DoorCard(openLog: { tab = .doorLog })
                        if store.hasExtras {
                            SensorGrid()
                        }
                        if !store.status.isConnected {
                            OfflineHint(findBoard: { showingConnect = true })
                        }
                    }
                }
                .padding(.horizontal)
                .padding(.bottom, 24)
                .animation(.snappy, value: store.alarm)
                .animation(.snappy, value: store.gasAlarm)
                .animation(.snappy, value: store.hasExtras)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("Home")
            .navigationDestination(for: String.self) { _ in TemperatureDetailView() }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showingConnect = true
                    } label: {
                        Label("Connect", systemImage: "antenna.radiowaves.left.and.right")
                    }
                }
            }
            .refreshable { store.refresh() }
            .sheet(isPresented: $showingConnect) { ConnectSheet() }
            .sheet(isPresented: $showingLimit) { LimitSheet() }
        }
    }
}

// MARK: - Welcome

private struct WelcomeCard: View {
    let findBoard: () -> Void
    let tryDemo: () -> Void

    var body: some View {
        VStack(spacing: 18) {
            Image("Logo")
                .resizable()
                .frame(width: 96, height: 96)
                .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                .shadow(color: .ember.opacity(0.35), radius: 16, y: 6)
                .padding(.top, 8)
                .accessibilityHidden(true)
            VStack(spacing: 6) {
                Text("Welcome to Hearth").font(.title2.weight(.bold))
                Text("Switch your lamp and plug, watch the door and keep an eye on the room temperature, all from your iPhone.")
                    .font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            }
            VStack(spacing: 10) {
                Button(action: findBoard) {
                    Label("Connect to your board", systemImage: "antenna.radiowaves.left.and.right")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                Button(action: tryDemo) {
                    Label("Explore with the demo board", systemImage: "sparkles")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .controlSize(.large)
            }
            Text("No hardware? The demo board simulates the sensors and relays so you can try every feature.")
                .font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }
        .card()
        .padding(.top, 24)
    }
}

private struct OfflineHint: View {
    @Environment(HomeStore.self) private var store
    let findBoard: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(title, systemImage: "wifi.exclamationmark")
                .font(.subheadline.weight(.semibold))
            Text(detail).font(.footnote).foregroundStyle(.secondary)
            if store.linkKind == .bluetooth {
                Button("Choose a board", action: findBoard).font(.footnote.weight(.semibold))
            }
        }
        .card()
    }

    private var title: String {
        switch store.status {
        case .bluetoothOff: "Bluetooth is off"
        case .unauthorized: "Bluetooth access is off"
        case .connecting: "Waiting for the board"
        default: "Not connected"
        }
    }

    private var detail: String {
        switch store.status {
        case .bluetoothOff: "Turn on Bluetooth in Control Center to reach the board."
        case .unauthorized: "Allow Bluetooth for Hearth in Settings → Privacy & Security → Bluetooth."
        case .connecting: "Hearth reconnects as soon as the board is powered and in range. The values shown are the last ones received."
        default: "Connect to a board to see live values."
        }
    }
}

// MARK: - Alarm banners

private struct AlarmBanner: View {
    @Environment(HomeStore.self) private var store
    @AppStorage(Pref.unit) private var unit: TemperatureUnit = .celsius
    let onRaise: () -> Void

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: "thermometer.sun.fill")
                .font(.title2)
                .symbolEffect(.pulse, options: .repeating)
            VStack(alignment: .leading, spacing: 2) {
                Text("Too hot").font(.headline)
                Text(detail).font(.subheadline).opacity(0.9)
            }
            Spacer(minLength: 0)
            Button("Limit", action: onRaise)
                .buttonStyle(.bordered)
                .tint(.white)
        }
        .foregroundStyle(.white)
        .card(tint: .alarm)
        .accessibilityElement(children: .combine)
    }

    private var detail: String {
        let reading = store.temperature.map { unit.format($0, withUnit: true) } ?? "—"
        let limit = store.limit.map { unit.formatWhole(Double($0), withUnit: true) } ?? "the limit"
        return "\(reading) is above \(limit)"
    }
}

private struct GasBanner: View {
    @Environment(HomeStore.self) private var store

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: "aqi.high")
                .font(.title2)
                .symbolEffect(.pulse, options: .repeating)
            VStack(alignment: .leading, spacing: 2) {
                Text("Gas detected").font(.headline)
                Text("Sensor at \(store.gas ?? 0) %. Air the room and check the stove.").font(.subheadline).opacity(0.9)
            }
            Spacer(minLength: 0)
        }
        .foregroundStyle(.white)
        .card(tint: .purple)
        .accessibilityElement(children: .combine)
    }
}

// MARK: - Temperature

private struct TemperatureCard: View {
    @Environment(HomeStore.self) private var store
    @AppStorage(Pref.unit) private var unit: TemperatureUnit = .celsius
    let onLimit: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            CardHeader(title: "Temperature", systemName: "thermometer.medium", color: store.alarm ? .alarm : .ember) {
                Button(action: onLimit) {
                    HStack(spacing: 4) {
                        Image(systemName: "bell.badge")
                        Text(limitText)
                    }
                    .font(.footnote.weight(.semibold))
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(Color(.tertiarySystemFill), in: Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Temperature limit \(limitText). Change")
            }
            HStack(alignment: .firstTextBaseline, spacing: 2) {
                if let celsius = store.temperature {
                    Text(unit.convert(celsius), format: .number.precision(.fractionLength(1)))
                        .contentTransition(.numericText(value: celsius))
                        .animation(.snappy, value: celsius)
                    Text(unit.symbol).font(.title2.weight(.semibold)).foregroundStyle(.secondary)
                } else {
                    Text("—")
                        .foregroundStyle(.tertiary)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
            }
            .font(.system(size: 54, weight: .semibold, design: .rounded))
            .foregroundStyle(store.alarm ? Color.alarm : Color.primary)
            .monospacedDigit()

            MiniChart(samples: store.history.suffix(300), limit: store.limit, unit: unit, alarm: store.alarm)
                .frame(height: 70)
        }
        .card()
        .accessibilityElement(children: .contain)
    }

    private var limitText: String {
        store.limit.map { unit.formatWhole(Double($0)) } ?? "Limit"
    }
}

private struct MiniChart: View {
    let samples: ArraySlice<TemperatureSample>
    let limit: Int?
    let unit: TemperatureUnit
    let alarm: Bool

    var body: some View {
        let values = samples.map { unit.convert($0.celsius) }
        let limitValue = limit.map { unit.convert(Double($0)) }
        let low = min(values.min() ?? 20, limitValue ?? .infinity) - 1
        let high = max(values.max() ?? 30, limitValue ?? -.infinity) + 1
        let color = alarm ? Color.alarm : Color.ember
        Chart {
            ForEach(samples) { sample in
                AreaMark(x: .value("Time", sample.date),
                         yStart: .value("Base", low),
                         yEnd: .value("Temperature", unit.convert(sample.celsius)))
                    .foregroundStyle(LinearGradient(colors: [color.opacity(0.35), color.opacity(0.02)], startPoint: .top, endPoint: .bottom))
                    .interpolationMethod(.monotone)
                LineMark(x: .value("Time", sample.date), y: .value("Temperature", unit.convert(sample.celsius)))
                    .foregroundStyle(color)
                    .lineStyle(StrokeStyle(lineWidth: 2.2, lineCap: .round))
                    .interpolationMethod(.monotone)
            }
            if let limitValue {
                RuleMark(y: .value("Limit", limitValue))
                    .foregroundStyle(Color.alarm.opacity(0.7))
                    .lineStyle(StrokeStyle(lineWidth: 1.2, dash: [4, 4]))
            }
        }
        .chartYScale(domain: low...high)
        .chartXAxis(.hidden)
        .chartYAxis(.hidden)
        .overlay {
            if samples.count < 2 {
                Text("Waiting for readings…").font(.caption).foregroundStyle(.secondary)
            }
        }
        .accessibilityHidden(true)
    }
}

// MARK: - Lamp and plug

private struct ApplianceTile: View {
    enum Kind { case lamp, plug }
    let kind: Kind

    /// Taps in the app teach Siri what to suggest; it doesn't learn them on its own.
    private static func donate(kind: Kind, on: Bool) {
        let appliance: Appliance = kind == .lamp ? .lamp : .plug
        if on {
            IntentDonationManager.shared.donate(intent: TurnOnApplianceIntent(appliance: appliance))
        } else {
            IntentDonationManager.shared.donate(intent: TurnOffApplianceIntent(appliance: appliance))
        }
    }
    @Environment(HomeStore.self) private var store
    @AppStorage(Pref.haptics) private var haptics = true

    private var isOn: Bool? { kind == .lamp ? store.shownLamp : store.shownPlug }
    private var isPending: Bool { store.pending[kind == .lamp ? "LAMP" : "PLUG"] != nil }
    private var title: String { kind == .lamp ? "Lamp" : "Plug" }
    private var tint: Color { kind == .lamp ? .lampOn : .plugOn }
    private var symbol: String {
        switch (kind, isOn ?? false) {
        case (.lamp, true): "lightbulb.max.fill"
        case (.lamp, false): "lightbulb"
        case (.plug, true): "powerplug.fill"
        case (.plug, false): "powerplug"
        }
    }

    var body: some View {
        let on = isOn ?? false
        Button {
            let next = !on
            kind == .lamp ? store.setLamp(next) : store.setPlug(next)
            Self.donate(kind: kind, on: next)
        } label: {
            VStack(alignment: .leading, spacing: 0) {
                HStack {
                    Image(systemName: symbol)
                        .font(.system(size: 22, weight: .semibold))
                        .foregroundStyle(on ? .white : tint)
                        .frame(width: 44, height: 44)
                        .background(on ? AnyShapeStyle(.white.opacity(0.22)) : AnyShapeStyle(tint.opacity(0.15)), in: Circle())
                        .contentTransition(.symbolEffect(.replace))
                    Spacer()
                    if isPending {
                        ProgressView().tint(on ? .white : .secondary)
                    } else {
                        PowerSwitch(isOn: on, tint: tint)
                    }
                }
                Spacer(minLength: 18)
                Text(title).font(.headline)
                Text(stateText).font(.subheadline).opacity(0.8)
            }
            .foregroundStyle(on ? .white : .primary)
            .frame(maxWidth: .infinity, minHeight: 128, alignment: .leading)
            .card(tint: on ? tint : nil)
            .opacity(store.status.isConnected ? 1 : 0.55)
        }
        .buttonStyle(PressableStyle())
        .disabled(!store.status.isConnected)
        .sensoryFeedback(.impact(weight: .medium), trigger: on) { _, _ in haptics }
        .animation(.snappy, value: on)
        .accessibilityLabel(title)
        .accessibilityValue(isOn == nil ? "Unknown" : on ? "On" : "Off")
        .accessibilityAddTraits(.isToggle)
        .accessibilityHint(on ? "Turns the \(title.lowercased()) off" : "Turns the \(title.lowercased()) on")
    }

    private var stateText: String {
        if isPending { return "Switching…" }
        guard let isOn else { return "—" }
        return isOn ? "On" : "Off"
    }
}

private struct PowerSwitch: View {
    let isOn: Bool
    let tint: Color

    var body: some View {
        Capsule()
            .fill(isOn ? AnyShapeStyle(.white.opacity(0.35)) : AnyShapeStyle(Color(.tertiarySystemFill)))
            .frame(width: 40, height: 24)
            .overlay(alignment: isOn ? .trailing : .leading) {
                Circle().fill(.white).shadow(color: .black.opacity(0.15), radius: 1.5, y: 1).padding(2.5)
            }
            .accessibilityHidden(true)
    }
}

struct PressableStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(.spring(duration: 0.2), value: configuration.isPressed)
    }
}

// MARK: - Door

private struct DoorCard: View {
    @Environment(HomeStore.self) private var store
    @Query(sort: \DoorEvent.date, order: .reverse) private var events: [DoorEvent]
    let openLog: () -> Void

    var body: some View {
        let open = store.doorOpen
        Button(action: openLog) {
            HStack(spacing: 14) {
                IconBadge(systemName: open == true ? "door.left.hand.open" : "door.left.hand.closed",
                          color: open == true ? .doorOpen : .doorClosed, size: 50)
                    .contentTransition(.symbolEffect(.replace))
                VStack(alignment: .leading, spacing: 3) {
                    Text("Door").font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
                    Text(open == nil ? "—" : open! ? "Open" : "Closed")
                        .font(.title2.weight(.bold))
                        .foregroundStyle(open == true ? Color.doorOpen : .primary)
                    Text(detail).font(.footnote).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.85)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 2) {
                    Text("\(todayCount)").font(.title3.weight(.semibold)).monospacedDigit()
                    Text("events today").font(.caption2).foregroundStyle(.secondary)
                }
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
            }
            .card()
        }
        .buttonStyle(PressableStyle())
        .animation(.snappy, value: open)
        .accessibilityElement(children: .combine)
        .accessibilityHint("Shows the door log")
    }

    private var todayCount: Int {
        let start = Calendar.current.startOfDay(for: .now)
        return events.prefix(while: { $0.date >= start }).count
    }

    private var detail: String {
        guard let open = store.doorOpen else { return "Waiting for the board" }
        if let last = events.first, last.isOpen == open {
            return "\(open ? "Opened" : "Closed") at \(last.date.formatted(date: .omitted, time: .shortened))"
        }
        return events.isEmpty ? "No changes logged yet" : "No change this session"
    }
}

// MARK: - Extra sensors

private struct SensorGrid: View {
    @Environment(HomeStore.self) private var store

    var body: some View {
        LazyVGrid(columns: [GridItem(.flexible(), spacing: 14), GridItem(.flexible(), spacing: 14)], spacing: 14) {
            if let motion = store.motion {
                SensorTile(title: "Motion", value: motion ? "Detected" : "Still",
                           detail: store.lastMotion.map { "Last \($0.formatted(.relative(presentation: .named)))" } ?? "No motion yet",
                           systemName: motion ? "figure.walk.motion" : "figure.stand", color: .teal, highlighted: motion)
            }
            if let light = store.light {
                SensorTile(title: "Light", value: "\(light) %", detail: light < 25 ? "Dark" : light < 60 ? "Dim" : "Bright",
                           systemName: light < 25 ? "moon.fill" : "sun.max.fill", color: .yellow, highlighted: false,
                           gauge: Double(light) / 100)
            }
            if let gas = store.gas {
                SensorTile(title: "Gas", value: "\(gas) %", detail: store.gasAlarm ? "Leak alarm" : "Air is clear",
                           systemName: store.gasAlarm ? "aqi.high" : "aqi.low", color: .purple, highlighted: store.gasAlarm,
                           gauge: Double(gas) / 100)
            }
            if let locked = store.shownLock {
                LockTile(locked: locked)
            }
        }
    }
}

private struct SensorTile: View {
    let title: String
    let value: String
    let detail: String
    let systemName: String
    let color: Color
    let highlighted: Bool
    var gauge: Double? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                IconBadge(systemName: systemName, color: color, filled: highlighted, size: 34)
                    .contentTransition(.symbolEffect(.replace))
                Spacer()
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.caption.weight(.semibold)).foregroundStyle(.secondary)
                Text(value).font(.title3.weight(.bold)).contentTransition(.numericText())
                Text(detail).font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }
            if let gauge {
                ProgressView(value: min(max(gauge, 0), 1))
                    .tint(color)
                    .animation(.snappy, value: gauge)
            }
        }
        .card()
        .animation(.snappy, value: value)
        .accessibilityElement(children: .combine)
    }
}

private struct LockTile: View {
    let locked: Bool
    @Environment(HomeStore.self) private var store

    var body: some View {
        Button {
            store.setLock(!locked)
            // Only locking is suggested; Siri shouldn't offer to open the door.
            if !locked { IntentDonationManager.shared.donate(intent: LockDoorIntent()) }
        } label: {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    IconBadge(systemName: locked ? "lock.fill" : "lock.open.fill", color: .indigo, filled: locked, size: 34)
                        .contentTransition(.symbolEffect(.replace))
                    Spacer()
                    if store.pending["LOCK"] != nil { ProgressView() }
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text("Door lock").font(.caption.weight(.semibold)).foregroundStyle(.secondary)
                    Text(locked ? "Locked" : "Unlocked").font(.title3.weight(.bold))
                    Text(locked ? "Tap to unlock" : "Tap to lock").font(.caption).foregroundStyle(.secondary)
                }
            }
            .card()
        }
        .buttonStyle(PressableStyle())
        .disabled(!store.status.isConnected)
        .accessibilityLabel("Door lock")
        .accessibilityValue(locked ? "Locked" : "Unlocked")
        .accessibilityAddTraits(.isToggle)
    }
}
