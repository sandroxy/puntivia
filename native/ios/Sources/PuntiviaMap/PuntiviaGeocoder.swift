import BaiduMapDriver
import CoreLocation
import PuntiviaLocation

public struct PlaceAddress {
    public struct Place {
        public let id: String?, name: String, address: String?
    }
    public let formatted: String
    public let country, province, city, district, street, streetNumber, description: String?
    public let nearby: [Place]

    fileprivate init?(_ data: [String: Any]) {
        func text(_ value: Any?) -> String? {
            guard let value = value as? String else { return nil }
            let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? nil : trimmed
        }
        guard let line = text(data["formatted"]) else { return nil }
        formatted = line
        country = text(data["country"])
        province = text(data["province"])
        city = text(data["city"])
        district = text(data["district"])
        street = text(data["street"])
        streetNumber = text(data["streetNumber"])
        description = text(data["description"])
        nearby = (data["nearby"] as? [[String: Any]] ?? []).compactMap { item in
            guard let name = text(item["name"]) else { return nil }
            return Place(id: text(item["id"]), name: name, address: text(item["address"]))
        }
    }
}

/// A viewless search session shares the process map engine and does not start device positioning.
@MainActor public final class PuntiviaGeocoder {
    static let openClients = NSHashTable<PuntiviaGeocoder>.weakObjects()
    private let runtime: PuntiviaLocation
    private let engine = PVMapDriver()
    private final class Lookup {
        let coordinate: CLLocationCoordinate2D
        let completion: (Result<PlaceAddress, LocationProblem>) -> Void
        var search: PVAddressRequest?
        var timeout: Timer?
        init(_ point: GeoPoint, _ completion: @escaping (Result<PlaceAddress, LocationProblem>) -> Void) {
            coordinate = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
            self.completion = completion
        }
        func cancel() { timeout?.invalidate(); search?.cancel() }
    }
    private var pending = [UUID: Lookup]()
    private var engineResponded = false
    private var closed = false

    public init(runtime: PuntiviaLocation) throws {
        self.runtime = runtime
        try runtime.requireConsent()
        guard let key = runtime.accessKey else { throw LocationProblem("missingKey", stage: "configuration") }
        try PuntiviaMap.preparePrivacy(runtime)
        guard engine.acquire(key, bd09: runtime.coordinateSystem == .bd09ll, authentication: { [weak self] code in
            guard let self, !self.closed else { return }
            self.engineResponded = true
            if code != 0 {
                runtime.recordMapFailure(LocationProblem("authenticationFailed", stage: "reverseGeocodeAuthentication", nativeCode: Int(code)))
            }
            for id in Array(self.pending.keys) { self.begin(id, status: Int(code)) }
        }) else { throw LocationProblem("providerFailed", stage: "mapInitialize") }
        Self.openClients.add(self)
    }

    public func lookup(_ point: GeoPoint, completion: @escaping (Result<PlaceAddress, LocationProblem>) -> Void) throws -> Subscription {
        guard !closed else { throw LocationProblem("geocoderClosed", stage: "reverseGeocode") }
        try runtime.requireSupportedPoint(point)
        let id = UUID()
        let lookup = Lookup(point, completion)
        pending[id] = lookup
        let timer = Timer(timeInterval: 15, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated {
                self?.finish(id, .failure(LocationProblem("addressUnavailable", stage: "reverseGeocode")))
            }
        }
        lookup.timeout = timer
        RunLoop.main.add(timer, forMode: .common)
        // A previous attempt's error stays in diagnostics. An explicit new query gets its own SDK result.
        if engineResponded { DispatchQueue.main.async { [weak self] in self?.begin(id, status: 0) } }
        return Subscription { [weak self] in self?.pending.removeValue(forKey: id)?.cancel() }
    }

    private func begin(_ id: UUID, status: Int) {
        guard let lookup = pending[id], lookup.search == nil else { return }
        if status != 0 {
            finish(id, .failure(LocationProblem("authenticationFailed", stage: "reverseGeocodeAuthentication", nativeCode: status)))
            return
        }
        lookup.search = PVAddressRequest(coordinate: lookup.coordinate) { [weak self] data, code in
            if let data, let value = PlaceAddress(data) { self?.finish(id, .success(value)) }
            else { self?.finish(id, .failure(LocationProblem("addressUnavailable", stage: "reverseGeocode", nativeCode: code?.intValue))) }
        }
    }
    private func finish(_ id: UUID, _ result: Result<PlaceAddress, LocationProblem>) {
        guard let lookup = pending.removeValue(forKey: id) else { return }
        lookup.cancel()
        lookup.completion(result)
    }
    public func close() {
        guard !closed else { return }
        closed = true
        pending.values.forEach { $0.cancel() }
        pending.removeAll()
        Self.openClients.remove(self)
        engine.close()
    }
}
