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
    private var pending = [UUID: PVAddressRequest]()
    private var closed = false

    public init(runtime: PuntiviaLocation) throws {
        self.runtime = runtime
        try runtime.requireConsent()
        guard let key = runtime.accessKey else { throw LocationProblem("missingKey", stage: "configuration") }
        try PuntiviaMap.preparePrivacy(runtime)
        guard engine.acquire(key, bd09: runtime.coordinateSystem == .bd09ll, authentication: { code in
            if code != 0 { runtime.recordMapFailure(LocationProblem("authenticationFailed", stage: "mapAuthentication", nativeCode: Int(code))) }
        }) else { throw LocationProblem("providerFailed", stage: "mapInitialize") }
        Self.openClients.add(self)
    }

    public func lookup(_ point: GeoPoint, completion: @escaping (Result<PlaceAddress, LocationProblem>) -> Void) throws -> Subscription {
        guard !closed else { throw LocationProblem("geocoderClosed", stage: "reverseGeocode") }
        try runtime.requireSupportedPoint(point)
        let id = UUID()
        let coordinate = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        pending[id] = PVAddressRequest(coordinate: coordinate) { [weak self] data, code in
            guard self?.pending.removeValue(forKey: id) != nil else { return }
            if let data, let value = PlaceAddress(data) { completion(.success(value)) }
            else { completion(.failure(LocationProblem("addressUnavailable", stage: "reverseGeocode", nativeCode: code?.intValue))) }
        }
        return Subscription { [weak self] in self?.pending.removeValue(forKey: id)?.cancel() }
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
