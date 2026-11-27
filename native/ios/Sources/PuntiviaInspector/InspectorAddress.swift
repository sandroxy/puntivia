import CoreLocation
import PuntiviaLocation
import PuntiviaMap

/// Each card section owns its query. Only the device section reuses a nearby address.
@MainActor final class InspectorAddress {
    private var anchor: GeoPoint?, request: Subscription?, nextSearch: TimeInterval = 0
    private var generation = 0
    private(set) var result: PlaceAddress?
    private(set) var address: String?, failed = false

    func clear() {
        generation += 1
        request?.close()
        request = nil
        anchor = nil
        address = nil
        result = nil
        failed = false
        nextSearch = 0
    }

    func update(map: PuntiviaMap, point: GeoPoint, device: Bool, changed: @escaping () -> Void) {
        if let anchor {
            if anchor.latitude == point.latitude && anchor.longitude == point.longitude { return }
            if device {
                let from = CLLocation(latitude: anchor.latitude, longitude: anchor.longitude)
                if from.distance(from: CLLocation(latitude: point.latitude, longitude: point.longitude)) <= 50 { return }
            }
        }
        let earliest = nextSearch
        clear()
        nextSearch = earliest
        let now = ProcessInfo.processInfo.systemUptime
        guard now >= earliest else { return }
        anchor = point
        nextSearch = device ? now + 30 : 0
        let expected = generation
        do {
            request = try map.lookupAddress(point) { [weak self] result in
                guard let self, self.generation == expected else { return }
                self.request = nil
                switch result {
                case .success(let value): self.result = value; self.address = value.formatted
                case .failure: self.failed = true
                }
                changed()
            }
        } catch { failed = true }
    }
}
