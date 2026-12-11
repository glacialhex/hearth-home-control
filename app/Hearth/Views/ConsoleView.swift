import SwiftUI

/// Every line sent and received, for checking the protocol by hand.
struct ConsoleView: View {
    @Environment(HomeStore.self) private var store
    @State private var draft = ""
    @FocusState private var focused: Bool

    private static let quick = ["STATUS?", "LAMP:1", "LAMP:0", "PLUG:1", "PLUG:0", "LIMIT:30"]

    var body: some View {
        ScrollViewReader { proxy in
            List(store.console) { entry in
                row(entry).id(entry.id)
                    .listRowInsets(EdgeInsets(top: 2, leading: 12, bottom: 2, trailing: 12))
                    .listRowSeparator(.hidden)
            }
            .listStyle(.plain)
            .overlay {
                if store.console.isEmpty {
                    ContentUnavailableView("Nothing yet", systemImage: "terminal",
                                           description: Text("Lines to and from the board appear here."))
                }
            }
            .onChange(of: store.console.last?.id) { _, last in
                if let last { withAnimation { proxy.scrollTo(last, anchor: .bottom) } }
            }
            .onAppear { if let last = store.console.last?.id { proxy.scrollTo(last, anchor: .bottom) } }
        }
        .safeAreaInset(edge: .bottom) { composer }
        .navigationTitle("Console")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button {
                        UIPasteboard.general.string = store.console.map { "\($0.date.formatted(date: .omitted, time: .standard)) \(arrow($0.direction)) \($0.text)" }.joined(separator: "\n")
                    } label: { Label("Copy all", systemImage: "doc.on.doc") }
                    Button(role: .destructive) { store.clearConsole() } label: { Label("Clear", systemImage: "trash") }
                } label: {
                    Label("More", systemImage: "ellipsis")
                }
            }
        }
    }

    private func row(_ entry: ConsoleEntry) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(entry.date.formatted(.dateTime.hour(.twoDigits(amPM: .omitted)).minute(.twoDigits).second(.twoDigits)))
                .foregroundStyle(.tertiary)
            Text(arrow(entry.direction))
                .foregroundStyle(entry.direction == .sent ? Color.ember : entry.direction == .received ? Color.green : Color.secondary)
            Text(entry.text)
                .foregroundStyle(entry.direction == .note ? .secondary : .primary)
                .textSelection(.enabled)
        }
        .font(.system(.footnote, design: .monospaced))
    }

    private func arrow(_ direction: ConsoleEntry.Direction) -> String {
        switch direction {
        case .sent: "→"
        case .received: "←"
        case .note: "•"
        }
    }

    private var composer: some View {
        VStack(spacing: 8) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(Self.quick, id: \.self) { command in
                        Button(command) { store.sendRaw(command) }
                            .font(.system(.caption, design: .monospaced).weight(.semibold))
                            .buttonStyle(.bordered)
                    }
                }
                .padding(.horizontal)
            }
            HStack(spacing: 8) {
                TextField("Command, e.g. LIMIT:28", text: $draft)
                    .font(.system(.body, design: .monospaced))
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled()
                    .focused($focused)
                    .submitLabel(.send)
                    .onSubmit(sendDraft)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .background(Color(.secondarySystemBackground), in: Capsule())
                Button(action: sendDraft) {
                    Image(systemName: "arrow.up.circle.fill").font(.system(size: 34))
                }
                .disabled(draft.trimmingCharacters(in: .whitespaces).isEmpty || !store.status.isConnected)
                .accessibilityLabel("Send")
            }
            .padding(.horizontal)
        }
        .padding(.vertical, 10)
        .background(.bar)
    }

    private func sendDraft() {
        store.sendRaw(draft)
        draft = ""
        focused = true
    }
}
