import AppIntents
import SwiftData
import SwiftUI

@main
struct HearthApp: App {
    private let store: HomeStore
    private let container: ModelContainer

    init() {
        let container: ModelContainer
        do {
            container = try ModelContainer(for: DoorEvent.self)
        } catch {
            // A damaged store must not stop the app from controlling the board.
            container = try! ModelContainer(for: DoorEvent.self, configurations: ModelConfiguration(isStoredInMemoryOnly: true))
        }
        let store = HomeStore()
        store.modelContext = container.mainContext
        self.container = container
        self.store = store
        // Siri and Shortcuts can launch the app without showing it, so the store must be
        // registered here, before any intent runs, not when the first view appears.
        AppDependencyManager.shared.add(dependency: store)
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(store)
                .modelContainer(container)
                .task { store.resume() }
        }
    }
}
