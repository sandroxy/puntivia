import BaiduMapAPI_Search
import BaiduMapAPI_Map
import BaiduMapDriver
import CoreLocation
import Foundation
import PuntiviaLocation

@MainActor public final class PuntiviaSearch {
    public struct Response<Value> {
        public let value: Value?
        public let providerCode: Int
    }
    private final class Request {
        let start: (Int) -> Void
        var native: PVMapSearch?, deadline: Timer?
        init(_ start: @escaping (Int) -> Void) { self.start = start }
        func close() { deadline?.invalidate(); native?.cancel() }
    }
    private let runtime: PuntiviaLocation
    private let engine = PVMapDriver()
    private var pending = [UUID: Request]()
    private var withdrawal: Subscription?
    private var closed = false
    private var authenticationCode: Int?
    public init(runtime: PuntiviaLocation) throws {
        self.runtime = runtime
        try runtime.requireConsent()
        guard let key = runtime.accessKey else { throw LocationProblem("missingKey", stage: "configuration") }
        try PuntiviaMap.preparePrivacy(runtime)
        guard engine.acquire(key, bd09: runtime.coordinateSystem == .bd09ll, authentication: { [weak self] code in
            guard let self, !self.closed else { return }
            self.authenticationCode = Int(code)
            for request in Array(self.pending.values) where request.native == nil { request.start(Int(code)) }
        }) else { throw LocationProblem("providerFailed", stage: "mapInitialize") }
        withdrawal = try runtime.onConsentWithdrawn { [weak self] in self?.close() }
    }
    /// AOI accepts BD-09LL longitude,latitude strings regardless of the map's process coordinate system.
    public func areaOfInterest(at points: [GeoPoint]) throws -> MapQuery<BMKAOISearchResult> {
        try runtime.requireConsent()
        guard !closed, !points.isEmpty else { throw LocationProblem(closed ? "closed" : "invalidOptions", stage: "areaOfInterest") }
        let options = BMKAOISearchOption()
        options.locations = try points.map { point in
            let converted = try runtime.operations.convert(point, to: .bd09ll)
            return "\(converted.longitude),\(converted.latitude)"
        }.joined(separator: ";")
        return MapQueries.areaOfInterest(options)
    }
    public func coordinate(of value: CLLocationCoordinate2D) throws -> GeoPoint {
        try runtime.mapPoint(latitude: value.latitude, longitude: value.longitude)
    }
    /// Decodes steps returned by MapQueries into the active map coordinate system without mutating SDK results.
    /// The native driving endpoint nodes already use that system; only its projected path needs recovery.
    public func routeCoordinates(of step: BMKRouteStep) throws -> [GeoPoint] {
        guard step.pointsCount != 0 else { return [] }
        guard step.pointsCount > 0,
              let shape = BMKPolyline(points: step.points, count: UInt(step.pointsCount)) else {
            throw LocationProblem("invalidGeometry", stage: "route")
        }
        var values = [CLLocationCoordinate2D](repeating: .init(), count: Int(shape.pointCount))
        shape.getCoordinates(&values, range: NSRange(location: 0, length: values.count))
        return try values.map { value in
            let point = try coordinate(of: value)
            guard step is BMKDrivingStep, point.coordinateSystem == .gcj02 else { return point }
            // The driving parser projects GCJ-02 numbers as BD-09LL. Map decoding then subtracts
            // the BD shift again. Undo that extra shift to recover the original GCJ-02 numbers.
            let recovered = try CoordinateTransforms.convert(point, to: .bd09ll, region: .domestic)
            return try GeoPoint(latitude: recovered.latitude, longitude: recovered.longitude, coordinateSystem: .gcj02)
        }
    }
    public func submit<T>(_ query: MapQuery<T>, timeoutMs: Int,
                          completion: @escaping (Result<Response<T>, LocationProblem>) -> Void) throws -> Subscription {
        try runtime.requireConsent()
        guard !closed else { throw LocationProblem("closed", stage: query.operation) }
        guard timeoutMs > 0 else { throw LocationProblem("invalidTimeout", stage: query.operation) }
        let id = UUID()
        let finish: (Result<Response<T>, LocationProblem>) -> Void = { [weak self] value in
            guard let request = self?.pending.removeValue(forKey: id) else { return }
            request.close()
            completion(value)
        }
        let request = Request { [weak self] auth in
            guard let self, let request = self.pending[id], request.native == nil else { return }
            guard auth == 0 else { finish(.failure(LocationProblem("authenticationFailed", stage: query.operation, nativeCode: auth))); return }
            let client = PVMapSearch()
            request.native = client
            let started = client.start(query.operation, options: query.options) { raw, code in
                finish(.success(Response(value: raw as? T, providerCode: code)))
            }
            if !started { finish(.failure(LocationProblem("requestDeclined", stage: query.operation))) }
        }
        pending[id] = request
        let operation = query.operation
        let timer = Timer(timeInterval: Double(timeoutMs) / 1000, repeats: false) { _ in
            MainActor.assumeIsolated { finish(.failure(LocationProblem("timeout", stage: operation))) }
        }
        request.deadline = timer
        RunLoop.main.add(timer, forMode: .common)
        if let code = authenticationCode { DispatchQueue.main.async { [weak self] in self?.pending[id]?.start(code) } }
        return Subscription { [weak self] in self?.pending.removeValue(forKey: id)?.close() }
    }
    public func close() {
        guard !closed else { return }
        closed = true
        withdrawal?.close(); withdrawal = nil
        pending.values.forEach { $0.close() }
        pending.removeAll()
        engine.close()
    }
}
