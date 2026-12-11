import SwiftData
import SwiftUI

struct DoorLogView: View {
    enum Filter: String, CaseIterable, Identifiable {
        case all = "All", opened = "Opened", closed = "Closed"
        var id: Self { self }
    }

    @Environment(\.modelContext) private var context
    @Query(sort: \DoorEvent.date, order: .reverse) private var events: [DoorEvent]
    @State private var filter: Filter = .all
    @State private var confirmClear = false

    var body: some View {
        NavigationStack {
            Group {
                if events.isEmpty {
                    ContentUnavailableView {
                        Label("No door events yet", systemImage: "door.left.hand.closed")
                    } description: {
                        Text("Every time the door opens or closes, Hearth saves the time here, even when the app isn't open.")
                    }
                } else {
                    list
                }
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("Door Log")
            .toolbar {
                if !events.isEmpty {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu {
                            ShareLink(item: DoorLogCSV(events: events.map { ($0.date, $0.isOpen, $0.isDemo) }),
                                      preview: SharePreview("Door log", image: Image(systemName: "tablecells"))) {
                                Label("Export as CSV", systemImage: "square.and.arrow.up")
                            }
                            if events.contains(where: \.isDemo) {
                                Button {
                                    deleteAll(demoOnly: true)
                                } label: {
                                    Label("Delete demo events", systemImage: "sparkles")
                                }
                            }
                            Button(role: .destructive) {
                                confirmClear = true
                            } label: {
                                Label("Clear log", systemImage: "trash")
                            }
                        } label: {
                            Label("More", systemImage: "ellipsis")
                        }
                    }
                }
            }
            .confirmationDialog("Delete all \(events.count) door events?", isPresented: $confirmClear, titleVisibility: .visible) {
                Button("Delete all", role: .destructive) { deleteAll(demoOnly: false) }
            } message: {
                Text("This can't be undone. Export the log first if you need it.")
            }
        }
    }

    private var list: some View {
        let shown = events.filter { filter == .all || $0.isOpen == (filter == .opened) }
        let days = Dictionary(grouping: shown) { Calendar.current.startOfDay(for: $0.date) }
            .sorted { $0.key > $1.key }
        return List {
            Section {
                summary
                    .listRowSeparator(.hidden)
                Picker("Show", selection: $filter) {
                    ForEach(Filter.allCases) { Text($0.rawValue).tag($0) }
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            }
            ForEach(days, id: \.key) { day, dayEvents in
                Section(dayTitle(day)) {
                    ForEach(dayEvents) { event in
                        DoorEventRow(event: event, openFor: openDuration(before: event))
                    }
                    .onDelete { offsets in
                        offsets.map { dayEvents[$0] }.forEach(context.delete)
                        try? context.save()
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .animation(.default, value: filter)
    }

    private var summary: some View {
        let start = Calendar.current.startOfDay(for: .now)
        let today = events.prefix(while: { $0.date >= start })
        let openings = today.filter(\.isOpen).count
        return HStack {
            summaryItem("\(openings)", "openings today")
            Divider()
            summaryItem("\(events.count)", "events saved")
            Divider()
            summaryItem(events.first.map { $0.date.formatted(.relative(presentation: .numeric, unitsStyle: .narrow)) } ?? "—", "last event")
        }
        .padding(.vertical, 4)
    }

    private func summaryItem(_ value: String, _ label: String) -> some View {
        VStack(spacing: 2) {
            Text(value).font(.headline).monospacedDigit().lineLimit(1).minimumScaleFactor(0.7)
            Text(label).font(.caption).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
    }

    /// For a "closed" event, how long the door had been open.
    private func openDuration(before event: DoorEvent) -> TimeInterval? {
        guard !event.isOpen, let index = events.firstIndex(where: { $0.id == event.id }),
              index + 1 < events.count, events[index + 1].isOpen else { return nil }
        return event.date.timeIntervalSince(events[index + 1].date)
    }

    private func dayTitle(_ day: Date) -> String {
        if Calendar.current.isDateInToday(day) { return "Today" }
        if Calendar.current.isDateInYesterday(day) { return "Yesterday" }
        return day.formatted(.dateTime.weekday(.wide).day().month(.wide))
    }

    private func deleteAll(demoOnly: Bool) {
        for event in events where !demoOnly || event.isDemo { context.delete(event) }
        try? context.save()
    }
}

private struct DoorEventRow: View {
    let event: DoorEvent
    let openFor: TimeInterval?

    var body: some View {
        HStack(spacing: 12) {
            IconBadge(systemName: event.isOpen ? "door.left.hand.open" : "door.left.hand.closed",
                      color: event.isOpen ? .doorOpen : .doorClosed, size: 34)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(event.isOpen ? "Opened" : "Closed").font(.body.weight(.medium))
                    if event.isDemo {
                        Text("DEMO").font(.caption2.weight(.bold)).foregroundStyle(.blue)
                            .padding(.horizontal, 5).padding(.vertical, 1)
                            .background(.blue.opacity(0.12), in: Capsule())
                    }
                }
                if let openFor {
                    Text("Was open for \(Duration.seconds(openFor).formatted(.units(allowed: [.hours, .minutes, .seconds], width: .abbreviated)))")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            Spacer()
            Text(event.date.formatted(date: .omitted, time: .standard))
                .font(.subheadline).foregroundStyle(.secondary).monospacedDigit()
        }
        .accessibilityElement(children: .combine)
    }
}
