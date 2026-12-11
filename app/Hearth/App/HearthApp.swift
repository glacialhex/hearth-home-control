import SwiftData
import SwiftUI

@main
struct HearthApp: App {
    @State private var store = HomeStore()
    private let container: ModelContainer

    init() {
        do {
            container = try ModelContainer(for: DoorEvent.self)
        } catch {
            // A damaged store must not stop the app from controlling the board.
            container = try! ModelContainer(for: DoorEvent.self, configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        }
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(store)
                .modelContainer(container)
                .task {
                    store.modelContext = container.mainContext
                    store.resume()
                }
        }
    }
}
