import Charts
import SwiftUI

struct TemperatureDetailView: View {
    enum Window: Int, CaseIterable, Identifiable {
        case five = 5, fifteen = 15, thirty = 30
        var id: Int { rawValue }
        var label: String { "\(rawValue) min" }
        /// Minutes between x-axis labels: at most six labels, so none are truncated.
        var axisStride: Int { self == .five ? 1 : rawValue / 3 }
    }

    @Environment(HomeStore.self) private var store
    @AppStorage(Pref.unit) private var unit: TemperatureUnit = .celsius
    @State private var window: Window = .five
    @State private var showingLimit = false

    var body: some View {
        let cutoff = Date().addingTimeInterval(-Double(window.rawValue) * 60)
        let samples = store.history.filter { $0.date >= cutoff }
        let values = samples.map { unit.convert($0.celsius) }
        List {
            Section {
                VStack(alignment: .leading, spacing: 16) {
                    Picker("Window", selection: $window) {
                        ForEach(Window.allCases) { Text($0.label).tag($0) }
                    }
                    .pickerStyle(.segmented)

                    chart(samples)
                        .frame(height: 240)

                    HStack {
                        stat("Now", store.temperature.map { unit.convert($0) })
                        Divider()
                        stat("Low", values.min())
                        Divider()
                        stat("Average", values.isEmpty ? nil : values.reduce(0, +) / Double(values.count))
                        Divider()
                        stat("High", values.max())
                    }
                    .frame(height: 44)
                }
                .padding(.vertical, 6)
            }
            Section {
                Button {
                    showingLimit = true
                } label: {
                    LabeledContent("Alarm limit", value: store.limit.map { unit.formatWhole(Double($0), withUnit: true) } ?? "—")
                }
                .foregroundStyle(.primary)
                LabeledContent("Alarm", value: store.alarm ? "Above limit" : "Normal")
                    .foregroundStyle(store.alarm ? Color.alarm : .primary)
            } footer: {
                Text("The LM35 sensor is read 10 times a second and averaged; the board reports once a second. Readings are kept for 30 minutes while the app is connected.")
            }
        }
        .navigationTitle("Temperature")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $showingLimit) { LimitSheet() }
    }

    private func chart(_ samples: [TemperatureSample]) -> some View {
        let color = store.alarm ? Color.alarm : Color.ember
        return Chart {
            ForEach(samples) { sample in
                LineMark(x: .value("Time", sample.date), y: .value("Temperature", unit.convert(sample.celsius)))
                    .foregroundStyle(color)
                    .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round))
                    .interpolationMethod(.monotone)
            }
            if let limit = store.limit {
                RuleMark(y: .value("Limit", unit.convert(Double(limit))))
                    .foregroundStyle(Color.alarm.opacity(0.8))
                    .lineStyle(StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                    .annotation(position: .top, alignment: .leading) {
                        Text("Limit").font(.caption2.weight(.semibold)).foregroundStyle(Color.alarm)
                    }
            }
        }
        .chartYScale(domain: .automatic(includesZero: false))
        .chartYAxisLabel(unit.symbol)
        .chartXAxis {
            AxisMarks(values: .stride(by: .minute, count: window.axisStride)) { _ in
                AxisGridLine()
                AxisTick()
                AxisValueLabel(format: .dateTime.hour(.defaultDigits(amPM: .omitted)).minute())
            }
        }
        .overlay {
            if samples.count < 2 {
                ContentUnavailableView("No readings yet", systemImage: "chart.xyaxis.line",
                                       description: Text("Readings appear here once a second while connected."))
            }
        }
    }

    private func stat(_ title: String, _ value: Double?) -> some View {
        VStack(spacing: 2) {
            Text(title).font(.caption).foregroundStyle(.secondary)
            Text(value.map { $0.formatted(.number.precision(.fractionLength(1))) + "°" } ?? "—")
                .font(.headline).monospacedDigit()
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
    }
}
