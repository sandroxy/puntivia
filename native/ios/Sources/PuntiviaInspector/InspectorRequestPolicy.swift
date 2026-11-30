import Combine

/// Presentation-owned timing. New requests capture these values; existing subscribers keep their timers.
@MainActor final class InspectorRequestPolicy: ObservableObject {
    @Published var firstFixTimeoutMs = 90_000
    @Published var staleAfterMs: Int? = 30_000

    func acceptsAge(seconds: Int64) -> Bool {
        staleAfterMs.map { seconds * 1_000 < Int64($0) } ?? true
    }
}
