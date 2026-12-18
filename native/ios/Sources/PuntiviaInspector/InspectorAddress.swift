import CoreLocation
import PuntiviaLocation
import PuntiviaMap

/// One bounded address cache per card context. A throttle wait is never an active query.
@MainActor final class InspectorAddress {
    enum State { case waiting, querying, available, failed }
    private var anchor: GeoPoint?, request: Subscription?, nextSearch: TimeInterval = 0
    private var generation = 0
    private(set) var state = State.waiting
    private(set) var result: PlaceAddress? {
        didSet { region = result.flatMap(InspectorAddressLines.region) }
    }
    private(set) var region: String?
    private(set) var address: String?
    var failed: Bool { state == .failed }
    var statusKey: String {
        switch state {
        case .waiting: return "address_pending"
        case .querying: return "address_loading"
        case .available: return "address_empty"
        case .failed: return "address_missing"
        }
    }
    private func discard() {
        generation += 1
        request?.close(); request = nil
        anchor = nil; address = nil; result = nil; state = .waiting
    }
    func clear() { discard(); nextSearch = 0 }
    func pause() {
        guard state == .querying else { return }
        generation += 1; request?.close(); request = nil; state = .waiting
    }

    func update(map: PuntiviaMap, point: GeoPoint, device: Bool, knownAddress: String?, changed: @escaping () -> Void) {
        update(point: point, device: device, knownAddress: knownAddress,
               now: ProcessInfo.processInfo.systemUptime, lookup: { try map.lookupAddress(point, completion: $0) }, changed: changed)
    }
    func update(point: GeoPoint, device: Bool, knownAddress: String?, now: TimeInterval,
                lookup: (@escaping (Result<PlaceAddress, LocationProblem>) -> Void) throws -> Subscription,
                changed: @escaping () -> Void) {
        let same = anchor.map { $0.coordinateSystem == point.coordinateSystem && $0.latitude == point.latitude && $0.longitude == point.longitude } ?? false
        let nearby = device && (anchor.map {
            $0.coordinateSystem == point.coordinateSystem && CLLocation(latitude: $0.latitude, longitude: $0.longitude)
                .distance(from: CLLocation(latitude: point.latitude, longitude: point.longitude)) <= 50
        } ?? false)
        if !same && !nearby { discard() }
        if let known = knownAddress?.trimmingCharacters(in: .whitespacesAndNewlines), !known.isEmpty {
            // A supplied address belongs to this sample; details can be fetched when opened.
            if !same || state == .querying { discard() }
            anchor = point; address = known; state = .available
            return
        }
        if (same || nearby) && state != .waiting { return }
        guard now >= nextSearch else { return }
        anchor = point; state = .querying
        nextSearch = device ? now + 30 : 0
        let expected = generation
        do {
            let handle = try lookup { [weak self] value in
                guard let self, self.generation == expected else { return }
                self.request = nil
                switch value {
                case .success(let result): self.result = result; self.address = result.formatted; self.state = .available
                case .failure: self.state = .failed
                }
                changed()
            }
            if generation == expected && state == .querying { request = handle } else { handle.close() }
        } catch { state = .failed }
    }
}
