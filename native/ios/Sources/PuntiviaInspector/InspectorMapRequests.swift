import PuntiviaLocation

/// Keeps the map's foreground watch independent of one-time camera moves.
@MainActor final class InspectorMapRequests {
    private enum Phase { case idle, watching, failed }
    enum Event {
        case result(Result<LocationFix, LocationProblem>)
        case stale
        case state
    }
    typealias Reply = (Result<LocationFix, LocationProblem>) -> Void
    typealias Watch = (@escaping (PuntiviaLocation.Freshness) -> Void, @escaping Reply) throws -> Subscription

    private let watch: Watch
    private let receive: (Event) -> Void
    private var request: Subscription?
    private var generation = 0
    private var latestSampleTime: Int64?
    private var phase = Phase.idle
    private var initialFocus = true
    private var centerDeadline: Int?
    var running: Bool { phase == .watching }
    var waitingForCenter: Bool { centerDeadline != nil }

    convenience init(runtime: PuntiviaLocation, policy: InspectorRequestPolicy, receive: @escaping (Event) -> Void) {
        self.init(watch: { freshness, reply in
            if let stale = policy.staleAfterMs {
                return try runtime.watch(firstFixTimeoutMs: policy.firstFixTimeoutMs, staleAfterMs: stale, origin: .map,
                                         freshness: freshness, listener: reply)
            }
            return try runtime.watch(firstFixTimeoutMs: policy.firstFixTimeoutMs, origin: .map, listener: reply)
        }, receive: receive)
    }
    init(watch: @escaping Watch, receive: @escaping (Event) -> Void) {
        self.watch = watch; self.receive = receive
    }

    /// Returns true when the visible fix can be centered without waiting for a callback.
    func recenter(current: Bool, nowMs: Int, timeoutMs: Int) -> Bool {
        initialFocus = false
        if running && current {
            centerDeadline = nil
            return true
        }
        if !waitingForCenter { centerDeadline = nowMs + timeoutMs }
        if phase == .failed { phase = .idle }
        resume()
        return false
    }

    func clearSamples() { latestSampleTime = nil }
    func resetCamera() { initialFocus = true; centerDeadline = nil }
    func cancelFocus() { initialFocus = false; centerDeadline = nil }
    func takeFocus(fresh: Bool) -> Bool {
        guard fresh, initialFocus || waitingForCenter else { return false }
        cancelFocus()
        return true
    }
    // Only the camera wait expires. The watch retains its own timeout and recovery policy.
    func expireCenter(nowMs: Int) -> Bool {
        guard let deadline = centerDeadline, nowMs >= deadline else { return false }
        centerDeadline = nil
        return true
    }
    func resume() {
        guard phase == .idle else { return }
        generation += 1
        let token = generation
        // The provider orders each session independently. Keep the retained map from
        // going backwards when Core Location replays a sample on resubscription.
        let previousWatchTime = latestSampleTime
        phase = .watching
        do {
            let handle = try watch({ [weak self] freshness in
                guard let self, self.generation == token, self.running else { return }
                if freshness == .stale { self.receive(.stale) }
            }, { [weak self] result in
                guard let self, self.generation == token, self.running else { return }
                switch result {
                case .success(let fix):
                    if let time = fix.sampledAtMs {
                        if let previousWatchTime, time <= previousWatchTime { return }
                        self.latestSampleTime = time
                    }
                    self.receive(.result(result))
                case .failure(let error): self.fail(error)
                }
            })
            if generation == token, running { request = handle } else { handle.close() }
        } catch let error as LocationProblem {
            if generation == token, running { fail(error) }
        } catch {
            if generation == token, running { fail(LocationProblem("providerFailed", stage: "mapWatch")) }
        }
        if generation == token, running { receive(.state) }
    }
    private func fail(_ error: LocationProblem) {
        request = nil
        phase = .failed
        centerDeadline = nil
        receive(.result(.failure(error)))
        receive(.state)
    }
    func stop() {
        generation += 1
        let handle = request
        request = nil
        phase = .idle
        centerDeadline = nil
        handle?.close()
        receive(.state)
    }
}
