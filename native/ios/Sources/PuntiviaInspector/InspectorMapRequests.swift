import PuntiviaLocation

/// The map owns one foreground request at a time. Refresh releases only this map's watch.
/// A late callback from a cancelled request must not restart acquisition or update the map.
@MainActor final class InspectorMapRequests {
    enum Phase { case idle, watching, refreshing, failed }
    enum Event {
        case result(Result<LocationFix, LocationProblem>, refreshed: Bool)
        case stale
        case state
    }
    typealias Reply = (Result<LocationFix, LocationProblem>) -> Void
    typealias Watch = (@escaping (PuntiviaLocation.Freshness) -> Void, @escaping Reply) throws -> Subscription
    typealias Locate = (@escaping Reply) throws -> Subscription

    private let watch: Watch, locate: Locate
    private let receive: (Event) -> Void
    private var request: Subscription?
    private var generation = 0
    private(set) var phase = Phase.idle
    var running: Bool { phase == .watching || phase == .refreshing }

    convenience init(runtime: PuntiviaLocation, policy: InspectorRequestPolicy, receive: @escaping (Event) -> Void) {
        self.init(watch: { freshness, reply in
            if let stale = policy.staleAfterMs {
                return try runtime.watch(firstFixTimeoutMs: policy.firstFixTimeoutMs, staleAfterMs: stale, origin: .map,
                                         freshness: freshness, listener: reply)
            }
            return try runtime.watch(firstFixTimeoutMs: policy.firstFixTimeoutMs, origin: .map, listener: reply)
        }, locate: { reply in
            try runtime.locate(timeoutMs: policy.firstFixTimeoutMs, origin: .map, listener: reply)
        }, receive: receive)
    }
    init(watch: @escaping Watch, locate: @escaping Locate, receive: @escaping (Event) -> Void) {
        self.watch = watch; self.locate = locate; self.receive = receive
    }
    func resume() {
        guard phase == .idle else { return }
        generation += 1
        let token = generation
        phase = .watching
        do {
            let handle = try watch({ [weak self] freshness in
                guard let self, self.generation == token, self.phase == .watching else { return }
                if freshness == .stale { self.receive(.stale) }
            }, { [weak self] result in
                guard let self, self.generation == token, self.phase == .watching else { return }
                if case .failure = result { self.request = nil; self.phase = .failed }
                self.receive(.result(result, refreshed: false))
                self.receive(.state)
            })
            if generation == token, phase == .watching { request = handle } else { handle.close() }
        } catch let error as LocationProblem {
            phase = .failed; receive(.result(.failure(error), refreshed: false))
        } catch {
            phase = .failed
            receive(.result(.failure(LocationProblem("providerFailed", stage: "mapWatch")), refreshed: false))
        }
        receive(.state)
    }
    func refresh() {
        guard phase != .refreshing else { return }
        stop()
        let token = generation
        phase = .refreshing
        do {
            let handle = try locate { [weak self] result in self?.finish(result, token: token) }
            if generation == token, phase == .refreshing { request = handle } else { handle.close() }
        } catch let error as LocationProblem {
            finish(.failure(error), token: token)
        } catch {
            finish(.failure(LocationProblem("providerFailed", stage: "mapRefresh")), token: token)
        }
        receive(.state)
    }
    private func finish(_ result: Result<LocationFix, LocationProblem>, token: Int) {
        guard generation == token, phase == .refreshing else { return }
        request = nil
        phase = .idle
        receive(.result(result, refreshed: true))
        if generation == token, phase == .idle { resume() }
    }
    func stop() {
        generation += 1
        let handle = request
        request = nil
        phase = .idle
        handle?.close()
        receive(.state)
    }
}
