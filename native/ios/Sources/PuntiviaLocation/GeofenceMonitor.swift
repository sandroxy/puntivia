import BaiduLocationDriver
import BMKLocationKit
import CoreLocation
import Foundation

@MainActor public final class GeofenceMonitor {
    public struct Fence {
        public let providerValue: BMKGeoFenceRegion
        public let id, requestID, label, shape: String
        public let providerStatus: Int
    }
    public enum Stage: String { case ready, created, state, failed, authorizationRequired }
    /// Independent SDK observation. Its CRS and relationship to a transition are not specified by BMKGeoFenceManager.
    public struct LocationObservation {
        public let location: CLLocation?
        public let problem: LocationProblem?
        public let receivedAt: Date
    }
    public struct Event {
        /// Detached SDK region with geometry, coordinate type and last event time when provided.
        public let providerRegion: BMKGeoFenceRegion?
        public let stage: Stage
        public let requestID, fenceID, label: String?
        public let providerStatus: Int?
        public let problem: LocationProblem?
        public let receivedAt: Date
        /// The latest observation received before this event, not a claimed trigger location.
        public let recentLocation: LocationObservation?
    }
    public struct Actions: OptionSet {
        public let rawValue: UInt
        public init(rawValue: UInt) { self.rawValue = rawValue }
        public static let enter = Actions(rawValue: 1)
        public static let exit = Actions(rawValue: 2)
        public static let stay = Actions(rawValue: 4)
    }
    private let runtime: PuntiviaLocation
    private var listener: ((Event) -> Void)?
    private let authentication = PVLocationDriver()
    private var withdrawal: Subscription?, authDeadline: DispatchWorkItem?
    private var driver: PVFenceDriver?
    private var labels = [String: String]()
    public var isReady: Bool { driver != nil }
    public private(set) var latestLocation: LocationObservation?
    public var onLocation: ((LocationObservation) -> Void)?

    fileprivate init(_ runtime: PuntiviaLocation, timeoutMs: Int, listener: @escaping (Event) -> Void) throws {
        try runtime.requireConsent()
        guard let key = runtime.accessKey else { throw LocationProblem("missingAK", stage: "geofence") }
        let status = CLLocationManager().authorizationStatus
        guard [.authorizedAlways, .authorizedWhenInUse].contains(status) else { throw LocationProblem("permissionDenied", stage: "geofence") }
        guard timeoutMs > 0 else { throw LocationProblem("invalidTimeout", stage: "geofence") }
        self.runtime = runtime
        self.listener = listener
        withdrawal = try runtime.onConsentWithdrawn { [weak self] in self?.close() }
        let timeout = DispatchWorkItem { [weak self] in self?.authFailure(LocationProblem("timeout", stage: "geofenceAuth")) }
        authDeadline = timeout
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(timeoutMs), execute: timeout)
        authentication.authenticate(key) { [weak self] code in
            DispatchQueue.main.async { [weak self] in self?.authenticated(code) }
        }
    }
    private func authenticated(_ code: Int) {
        guard listener != nil, authDeadline != nil, runtime.hasConsent else { return }
        authDeadline?.cancel()
        authDeadline = nil
        guard code == 0 else { authFailure(LocationProblem("authenticationFailed", stage: "geofenceAuth", nativeCode: code)); return }
        let candidate = PVFenceDriver(events: { [weak self] stage, request, fence, state, error, received, region in
            DispatchQueue.main.async { [weak self] in
                self?.receive(stage, request, fence, state?.intValue, error as NSError?, received, region)
            }
        })
        guard candidate.open() else {
            candidate.close()
            authFailure(LocationProblem("providerFailed", stage: "geofence"))
            return
        }
        driver = candidate
        candidate.locationEvents = { [weak self] location, error, received in
            guard let self, self.listener != nil else { return }
            let problem = (error as NSError?).map { LocationProblem("providerFailed", stage: "geofenceLocation", nativeCode: $0.code, nativeDomain: $0.domain) }
            let observation = LocationObservation(location: location, problem: problem, receivedAt: received)
            self.latestLocation = observation
            self.onLocation?(observation)
        }
        emit(.ready)
    }
    private func authFailure(_ problem: LocationProblem) {
        let deliver = listener
        close()
        deliver?(Event(providerRegion: nil, stage: .failed, requestID: nil, fenceID: nil, label: nil, providerStatus: nil, problem: problem, receivedAt: Date(), recentLocation: nil))
    }
    private func receive(_ raw: String, _ request: String?, _ fence: String?, _ state: Int?, _ error: NSError?, _ received: Date, _ region: BMKGeoFenceRegion?) {
        guard let stage = Stage(rawValue: raw), listener != nil else { return }
        if let request, labels[request] == nil { return }
        if let fence, stage == .state, !fences.contains(where: { $0.id == fence }) { return }
        let problem = error.map { LocationProblem(stage == .authorizationRequired ? "permissionDenied" : "providerFailed",
                                                   stage: "geofence", nativeCode: $0.code, nativeDomain: $0.domain) }
        emit(stage, request, fence, state, problem, received, region)
    }
    private func emit(_ stage: Stage, _ request: String? = nil, _ fence: String? = nil, _ status: Int? = nil,
                      _ problem: LocationProblem? = nil, _ received: Date = Date(), _ region: BMKGeoFenceRegion? = nil) {
        listener?(Event(providerRegion: region, stage: stage, requestID: request, fenceID: fence, label: request.flatMap { labels[$0] },
                        providerStatus: status, problem: problem, receivedAt: received,
                        recentLocation: latestLocation.flatMap { $0.receivedAt <= received ? $0 : nil }))
    }
    private func active() throws -> PVFenceDriver {
        try runtime.requireConsent()
        guard let driver else { throw LocationProblem(listener == nil ? "closed" : "awaitingAuthentication", stage: "geofence") }
        return driver
    }
    private func register(_ label: String) throws -> String {
        guard !label.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { throw LocationProblem("invalidLabel", stage: "geofence") }
        let id = UUID().uuidString
        labels[id] = label
        return id
    }
    @discardableResult public func circle(label: String, center: GeoPoint, radiusMeters: Double) throws -> String {
        let driver = try active()
        try runtime.requireSupportedPoint(center)
        guard radiusMeters > 0, radiusMeters.isFinite else { throw LocationProblem("invalidRadius", stage: "geofence") }
        let id = try register(label)
        driver.circle(center.native, radius: radiusMeters, system: center.coordinateSystem.rawValue, request: id)
        return id
    }
    @discardableResult public func polygon(label: String, vertices: [GeoPoint]) throws -> String {
        let driver = try active()
        guard let first = vertices.first, Set(vertices.map { [$0.latitude, $0.longitude] }).count >= 3 else {
            throw LocationProblem("invalidPolygon", stage: "geofence")
        }
        for point in vertices {
            try runtime.requireSupportedPoint(point)
            guard point.coordinateSystem == first.coordinateSystem else { throw LocationProblem("coordinateSystemMismatch", stage: "geofence") }
        }
        let id = try register(label)
        let points = vertices.map(\.native)
        driver.polygon(points, count: points.count, system: first.coordinateSystem.rawValue, request: id)
        return id
    }
    public var fences: [Fence] {
        (driver?.regions() ?? []).compactMap { fields in
            guard let request = fields["request"] as? String, let label = labels[request],
                  let id = fields["id"] as? String, let shape = fields["shape"] as? String,
                  let status = fields["status"] as? Int,
                  let region = fields["nativeRegion"] as? BMKGeoFenceRegion else { return nil }
            return Fence(providerValue: region, id: id, requestID: request, label: label, shape: shape, providerStatus: status)
        }
    }
    @discardableResult public func remove(_ id: String) throws -> Bool {
        let driver = try active()
        return fences.contains(where: { $0.id == id }) && driver.remove(id)
    }
    public func setActions(_ actions: Actions) throws { try active().setActions(actions.rawValue) }
    public func removeRequest(_ requestID: String) throws {
        let driver = try active()
        labels[requestID] = nil
        driver.removeRequest(requestID)
    }
    /// Clears this monitor, including pending registrations, and retains the event listener.
    public func clear() throws {
        let driver = try active()
        labels.removeAll()
        driver.clear()
    }
    public func setBackground(_ enabled: Bool) throws {
        if enabled && !(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location") {
            throw LocationProblem("missingBackgroundMode", stage: "geofence")
        }
        try active().setBackground(enabled)
    }
    public func close() {
        listener = nil
        onLocation = nil
        latestLocation = nil
        labels.removeAll()
        authDeadline?.cancel()
        authDeadline = nil
        authentication.stop()
        driver?.close()
        driver = nil
        withdrawal?.close()
        withdrawal = nil
    }
}

extension PuntiviaLocation {
    /// Observe `.ready` before registration. The host controls system authorization, credentials and foreground/background use.
    public func openGeofences(authenticationTimeoutMs: Int, listener: @escaping (GeofenceMonitor.Event) -> Void) throws -> GeofenceMonitor {
        try GeofenceMonitor(self, timeoutMs: authenticationTimeoutMs, listener: listener)
    }
}
