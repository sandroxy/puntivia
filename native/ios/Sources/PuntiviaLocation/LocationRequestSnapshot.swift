import Foundation

/// One logical request can share the same provider attempt and configuration with other requests.
public struct LocationRequestSnapshot {
    public enum Origin { case caller, map }
    public enum State { case waiting, active, completed, cancelled, failed }
    public let id: Int
    public let single: Bool
    public let origin: Origin
    public let startedAt: Date
    public let firstFixTimeoutMs: Int
    public internal(set) var attempt = 0
    public internal(set) var state = State.waiting
    public internal(set) var endedAt: Date?
    public internal(set) var callbackCount = 0, deliveredCount = 0
    public internal(set) var configuration: ProviderConfiguration?
    public internal(set) var lastCallback: ProviderObservation?, lastDelivered: ProviderObservation?
    public internal(set) var error: LocationProblem?
}

@MainActor final class RequestHistory {
    private var nextID = 0
    private var live = [Int: LocationRequestSnapshot]()
    private var finished = [(snapshot: LocationRequestSnapshot, expires: TimeInterval)]()
    private var expiry: Timer?
    private var scheduledExpiry: TimeInterval?
    private var observers = [UUID: (LocationRequestSnapshot) -> Void]()
    private var revision = 0
    func observe(_ observer: @escaping (LocationRequestSnapshot) -> Void) -> Subscription {
        let id = UUID(); observers[id] = observer
        return Subscription { [weak self] in self?.observers[id] = nil }
    }
    private func publish(_ snapshot: LocationRequestSnapshot) {
        let expected = revision
        for id in observers.keys {
            DispatchQueue.main.async { [weak self] in
                guard let self, self.revision == expected else { return }
                self.observers[id]?(snapshot)
            }
        }
    }
    func open(single: Bool, timeoutMs: Int, origin: LocationRequestSnapshot.Origin) -> Int {
        nextID += 1
        live[nextID] = LocationRequestSnapshot(id: nextID, single: single, origin: origin, startedAt: Date(), firstFixTimeoutMs: timeoutMs)
        publish(live[nextID]!)
        return nextID
    }
    func bind(_ id: Int, attempt: Int, configuration: ProviderConfiguration?) {
        live[id]?.attempt = attempt
        live[id]?.configuration = configuration
        if let item = live[id] { publish(item) }
    }
    func bindAll(attempt: Int, configuration: ProviderConfiguration?) {
        for id in Array(live.keys) { bind(id, attempt: attempt, configuration: configuration) }
    }
    func activeIDs(attempt: Int) -> [Int] { live.values.filter { $0.attempt == attempt }.map(\.id).sorted() }
    func observed(_ sample: ProviderObservation) {
        for id in Array(live.keys) where live[id]?.attempt == sample.attempt {
            live[id]?.callbackCount += 1
            live[id]?.lastCallback = sample
            if let item = live[id] { publish(item) }
        }
    }
    func delivered(_ id: Int, sample: ProviderObservation?) {
        guard let single = live[id]?.single else { return }
        live[id]?.deliveredCount += 1
        live[id]?.lastDelivered = sample
        live[id]?.state = .active
        if single { finish(id, state: .completed) }
        else if let item = live[id] { publish(item) }
    }
    @discardableResult func finish(_ id: Int, state: LocationRequestSnapshot.State, error: LocationProblem? = nil) -> Bool {
        guard var item = live.removeValue(forKey: id) else { return false }
        item.state = state; item.error = error; item.endedAt = Date()
        publish(item)
        finished.append((item, ProcessInfo.processInfo.systemUptime + 300))
        if finished.count > 8 { finished.removeFirst() }
        prune()
        return true
    }
    func snapshots() -> [LocationRequestSnapshot] {
        prune()
        return (Array(live.values) + finished.map(\.snapshot)).sorted { $0.id > $1.id }
    }
    private func prune() {
        let now = ProcessInfo.processInfo.systemUptime
        finished.removeAll { $0.expires <= now }
        let next = finished.first?.expires
        guard next != scheduledExpiry else { return }
        expiry?.invalidate(); expiry = nil; scheduledExpiry = next
        guard let next else { return }
        let timer = Timer(timeInterval: max(0.001, next - now), repeats: false) { [weak self] _ in
            MainActor.assumeIsolated { self?.prune() }
        }
        expiry = timer; RunLoop.main.add(timer, forMode: .common)
    }
    func clear() {
        revision += 1
        expiry?.invalidate(); expiry = nil; scheduledExpiry = nil; live.removeAll(); finished.removeAll()
    }
}
