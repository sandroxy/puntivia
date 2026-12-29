import Foundation
import PuntiviaLocation

/// The host shares one native activity. A lease never owns the caller's location subscription.
@MainActor final class InspectorBackgroundDelivery {
    private let start: () throws -> Subscription
    private var service, diagnostics: Subscription?
    private var waiting = [UUID: (Error?) -> Void]()
    private var consumers = Set<UUID>()

    init(start: @escaping () throws -> Subscription) { self.start = start }

    func join(_ result: @escaping (Error?) -> Void) -> Subscription {
        let id = UUID()
        consumers.insert(id)
        waiting[id] = result
        // The final owner may close after the host has released its view hierarchy.
        return Subscription { self.release(id) }
    }

    // Register the caller's lease before a synchronous error can end its watch.
    func activate(_ runtime: PuntiviaLocation) {
        guard !waiting.isEmpty else { return }
        if service != nil || runtime.lastConfiguration?.single == false {
            ready()
        } else if diagnostics == nil {
            diagnostics = runtime.observeDiagnostics { [weak self, weak runtime] in
                if let runtime, runtime.hasConsent, runtime.lastConfiguration?.single == false { self?.ready() }
            }
        }
    }

    func ready() {
        guard !waiting.isEmpty else { return }
        diagnostics?.close()
        diagnostics = nil
        do {
            if service == nil { service = try start() }
            for key in Array(waiting.keys) { waiting.removeValue(forKey:key)?(nil) }
        } catch { fail(error) }
    }

    func enteredBackground() {
        if service == nil { fail(LocationProblem("foregroundRequired",stage:"background")) }
    }

    private func fail(_ error: Error) {
        for key in Array(waiting.keys) {
            let callback = waiting[key]
            release(key)
            callback?(error)
        }
    }

    private func release(_ id: UUID) {
        waiting[id] = nil
        guard consumers.remove(id) != nil, consumers.isEmpty else { return }
        diagnostics?.close()
        diagnostics = nil
        let previous = service
        service = nil
        previous?.close()
    }
}
