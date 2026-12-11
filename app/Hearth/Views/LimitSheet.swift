import SwiftUI

/// Sets the temperature limit. The protocol takes whole degrees Celsius.
struct LimitSheet: View {
    @Environment(HomeStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @AppStorage(Pref.unit) private var unit: TemperatureUnit = .celsius
    @State private var value: Int?

    private static let range = -40...125
    private static let presets = [25, 28, 30, 35, 40]

    var body: some View {
        let current = value ?? store.limit ?? 30
        NavigationStack {
            VStack(spacing: 22) {
                Text("Alert me when the room is warmer than")
                    .font(.subheadline).foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)

                HStack(spacing: 26) {
                    stepButton("minus", delta: -1, current: current)
                    VStack(spacing: 0) {
                        Text("\(current)°")
                            .font(.system(size: 64, weight: .bold, design: .rounded))
                            .monospacedDigit()
                            .contentTransition(.numericText(value: Double(current)))
                        Text(unit == .celsius ? "Celsius" : "Celsius · \(unit.formatWhole(Double(current), withUnit: true))")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    .frame(minWidth: 150)
                    stepButton("plus", delta: 1, current: current)
                }
                .animation(.snappy, value: current)

                HStack(spacing: 8) {
                    ForEach(Self.presets, id: \.self) { preset in
                        Button("\(preset)°") { value = preset }
                            .buttonStyle(.bordered)
                            .tint(preset == current ? .accentColor : .secondary)
                    }
                }

                Button {
                    store.setLimit(current)
                    dismiss()
                } label: {
                    Text("Set limit").frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .disabled(!store.status.isConnected || current == store.limit)
            }
            .padding()
            .navigationTitle("Temperature limit")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel", role: .cancel) { dismiss() }
                }
            }
        }
        .presentationDetents([.height(380)])
        .presentationDragIndicator(.visible)
        .sensoryFeedback(.selection, trigger: current)
    }

    private func stepButton(_ symbol: String, delta: Int, current: Int) -> some View {
        Button {
            value = min(max(current + delta, Self.range.lowerBound), Self.range.upperBound)
        } label: {
            Image(systemName: symbol)
                .font(.title2.weight(.bold))
                .frame(width: 54, height: 54)
                .background(Color(.tertiarySystemFill), in: Circle())
        }
        .buttonStyle(.plain)
        .buttonRepeatBehavior(.enabled)
        .accessibilityLabel(delta > 0 ? "Increase limit" : "Decrease limit")
    }
}
