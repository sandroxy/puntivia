import Foundation

/// Capture each immutable delivery before dispatch; invalidation must not coalesce adjacent callbacks.
@MainActor final class ProviderObservationStream {
    typealias Observer = (ProviderObservation, ProviderConfiguration?) -> Void
    private var observers = [UUID: Observer]()
    private var revision = 0
    private let enqueue: (@escaping @MainActor () -> Void) -> Void
    init(enqueue: @escaping (@escaping @MainActor () -> Void) -> Void = { action in
        DispatchQueue.main.async { action() }
    }) { self.enqueue = enqueue }
    func observe(_ observer: @escaping Observer) -> Subscription {
        let id = UUID(); observers[id] = observer
        return Subscription { [weak self] in self?.observers[id] = nil }
    }
    func publish(_ observation: ProviderObservation, configuration: ProviderConfiguration?) {
        let token = revision
        for id in observers.keys {
            enqueue { [weak self] in
                guard let self, self.revision == token else { return }
                self.observers[id]?(observation, configuration)
            }
        }
    }
    /// Keep registrations, but discard queued payloads from the previous privacy grant.
    func invalidate() { revision += 1 }
}
