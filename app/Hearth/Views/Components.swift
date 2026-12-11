import SwiftUI

// MARK: - Palette

extension Color {
    static let ember = Color("AccentColor")
    static let lampOn = Color(red: 1.0, green: 0.70, blue: 0.20)
    static let plugOn = Color(red: 0.20, green: 0.78, blue: 0.55)
    static let doorOpen = Color(red: 1.0, green: 0.55, blue: 0.20)
    static let doorClosed = Color(red: 0.25, green: 0.72, blue: 0.45)
    static let alarm = Color(red: 0.93, green: 0.26, blue: 0.24)
}

// MARK: - Card

struct CardBackground: ViewModifier {
    var tint: Color? = nil

    func body(content: Content) -> some View {
        content
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                RoundedRectangle(cornerRadius: 24, style: .continuous)
                    .fill(Color(.secondarySystemGroupedBackground))
                    .overlay {
                        if let tint {
                            RoundedRectangle(cornerRadius: 24, style: .continuous)
                                .fill(tint.gradient)
                        }
                    }
            }
    }
}

extension View {
    func card(tint: Color? = nil) -> some View { modifier(CardBackground(tint: tint)) }
}

/// A small coloured circle with a symbol, used at the top of cards and rows.
struct IconBadge: View {
    let systemName: String
    let color: Color
    var filled = true
    var size: CGFloat = 34

    var body: some View {
        Image(systemName: systemName)
            .font(.system(size: size * 0.48, weight: .semibold))
            .foregroundStyle(filled ? .white : color)
            .frame(width: size, height: size)
            .background(filled ? AnyShapeStyle(color.gradient) : AnyShapeStyle(color.opacity(0.15)), in: Circle())
            .accessibilityHidden(true)
    }
}

/// Card heading: icon and title on the left, optional trailing content.
struct CardHeader<Trailing: View>: View {
    let title: LocalizedStringKey
    let systemName: String
    let color: Color
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(spacing: 10) {
            IconBadge(systemName: systemName, color: color, filled: false, size: 30)
            Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
            Spacer(minLength: 0)
            trailing
        }
    }
}

extension CardHeader where Trailing == EmptyView {
    init(title: LocalizedStringKey, systemName: String, color: Color) {
        self.init(title: title, systemName: systemName, color: color) { EmptyView() }
    }
}

// MARK: - Connection pill

struct ConnectionPill: View {
    @Environment(HomeStore.self) private var store

    var body: some View {
        HStack(spacing: 6) {
            Circle().fill(dotColor).frame(width: 8, height: 8)
                .overlay { if isBusy { Circle().stroke(dotColor.opacity(0.4), lineWidth: 4).scaleEffect(1.6) } }
            Text(label).font(.footnote.weight(.medium)).lineLimit(1)
            if store.linkKind == .bluetooth, store.status.isConnected, let rssi = store.bluetooth.signal {
                SignalBars(rssi: rssi)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(.thinMaterial, in: Capsule())
        .accessibilityElement(children: .combine)
    }

    private var isBusy: Bool {
        switch store.status {
        case .connecting, .searching: true
        default: false
        }
    }

    private var dotColor: Color {
        switch store.status {
        case .connected: store.linkKind == .demo ? .blue : .green
        case .connecting, .searching: .orange
        case .bluetoothOff, .unauthorized, .unsupported: .red
        case .disconnected: .gray
        }
    }

    private var label: String {
        switch store.status {
        case .connected(let name): name
        case .connecting(let name): "Connecting to \(name)…"
        case .searching: "Searching…"
        case .bluetoothOff: "Bluetooth is off"
        case .unauthorized: "Bluetooth not allowed"
        case .unsupported: "No Bluetooth LE"
        case .disconnected: "Not connected"
        }
    }
}

struct SignalBars: View {
    let rssi: Int

    private var level: Int {
        switch rssi {
        case (-60)...: 4
        case (-70)...: 3
        case (-80)...: 2
        default: 1
        }
    }

    var body: some View {
        HStack(alignment: .bottom, spacing: 1.5) {
            ForEach(1...4, id: \.self) { bar in
                RoundedRectangle(cornerRadius: 1)
                    .fill(bar <= level ? Color.primary : Color.secondary.opacity(0.3))
                    .frame(width: 3, height: CGFloat(3 + bar * 2))
            }
        }
        .accessibilityLabel("Signal \(rssi) dBm")
    }
}

// MARK: - Notice banner

struct NoticeBanner: View {
    let notice: Notice

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: icon).foregroundStyle(color).font(.body.weight(.semibold))
            Text(notice.text).font(.subheadline.weight(.medium)).multilineTextAlignment(.leading)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .background(.regularMaterial, in: Capsule())
        .shadow(color: .black.opacity(0.12), radius: 12, y: 4)
        .padding(.horizontal)
        .accessibilityAddTraits(.isStaticText)
    }

    private var icon: String {
        switch notice.kind {
        case .info: "info.circle.fill"
        case .warning: "exclamationmark.triangle.fill"
        case .error: "xmark.octagon.fill"
        }
    }

    private var color: Color {
        switch notice.kind {
        case .info: .blue
        case .warning: .orange
        case .error: .red
        }
    }
}
