import Foundation

@MainActor final class FixRequests {
    typealias Callback = (Result<LocationFix, LocationProblem>) -> Void
    private struct Request {
        let handle: Subscription
        let once: Bool
        let callback: Callback
        var deadline: Timer?
        var lastRejection: LocationProblem?
    }
    private var live = [UUID: Request]()
    var hasRequests: Bool { !live.isEmpty }
    var becameEmpty: (() -> Void)?

    func add(once: Bool, timeoutMs: Int, callback: @escaping Callback, cancelled: (() -> Void)? = nil, expired: @escaping () -> Void) -> Subscription {
        let id = UUID()
        let timer = Timer(timeInterval: Double(timeoutMs) / 1000, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self, let request = self.live[id], request.deadline != nil else { return }
                expired()
                let error = request.lastRejection ?? LocationProblem("timeout", stage: "firstFix")
                self.remove(id)?.callback(.failure(error))
            }
        }
        let handle = Subscription { [weak self] in if self?.remove(id) != nil { cancelled?() } }
        live[id] = Request(handle: handle, once: once, callback: callback, deadline: timer)
        RunLoop.main.add(timer, forMode: .common)
        return handle
    }

    func assign(_ configuration: ProviderConfiguration) {
        for request in live.values { request.handle.configuration = configuration }
    }
    private func remove(_ id: UUID) -> Request? {
        guard let request = live.removeValue(forKey: id) else { return nil }
        request.deadline?.invalidate()
        if live.isEmpty { becameEmpty?() }
        return request
    }

    func deliver(_ fix: LocationFix) {
        for id in Array(live.keys) {
            guard let request = live[id] else { continue }
            if request.once {
                _ = remove(id)
            } else {
                request.deadline?.invalidate()
                live[id]?.deadline = nil
                live[id]?.lastRejection = nil
            }
            request.callback(.success(fix))
        }
    }

    func rejectSample(_ error: LocationProblem, endsActiveWatch: Bool) {
        for id in Array(live.keys) {
            guard let request = live[id] else { continue }
            if request.deadline != nil {
                live[id]?.lastRejection = error
            } else if endsActiveWatch {
                remove(id)?.callback(.failure(error))
            }
        }
    }

    func failAll(_ problem: LocationProblem) {
        guard !live.isEmpty else { return }
        let pending = Array(live.values)
        live.removeAll()
        pending.forEach { $0.deadline?.invalidate() }
        becameEmpty?()
        pending.forEach { $0.callback(.failure(problem)) }
    }
}
