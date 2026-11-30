import BaiduMapAPI_Utils
import BaiduMapDriver
import CoreLocation
import PuntiviaLocation

/// Spatial operations, persistent favorites, and explicit handoff to the Baidu Maps application.
@MainActor public final class MapUtilities {
    private let runtime: PuntiviaLocation
    private let engine = PVMapDriver()
    private var storedFavorites: BMKFavPoiManager?
    private var withdrawal: Subscription?
    private var panoramas: [UUID: PanoramaHandoff] = [:]
    private var closed = false
    public init(runtime: PuntiviaLocation) throws {
        self.runtime = runtime
        try runtime.requireConsent()
        guard let key = runtime.accessKey else { throw LocationProblem("missingKey", stage: "configuration") }
        try PuntiviaMap.preparePrivacy(runtime)
        guard engine.acquire(key, bd09: runtime.coordinateSystem == .bd09ll, authentication: { code in
            if code != 0 { runtime.recordMapFailure(LocationProblem("authenticationFailed", stage: "mapUtilities", nativeCode: Int(code))) }
        }) else { throw LocationProblem("providerFailed", stage: "mapUtilities") }
        withdrawal = try runtime.onConsentWithdrawn { [weak self] in self?.close() }
    }
    private func active() throws {
        try runtime.requireConsent()
        guard !closed else { throw LocationProblem("closed", stage: "mapUtilities") }
    }
    private func coordinates(_ points: [GeoPoint], minimum: Int, system: CoordinateSystem?) throws -> [CLLocationCoordinate2D] {
        try active()
        guard points.count >= minimum else { throw LocationProblem("invalidGeometry", stage: "geometry") }
        return try points.map { point in
            try runtime.requireSupportedPoint(point)
            guard point.coordinateSystem == system else { throw LocationProblem("coordinateSystemMismatch", stage: "geometry") }
            return CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        }
    }
    public func distanceMeters(_ a: GeoPoint, _ b: GeoPoint) throws -> Double {
        let pair = try coordinates([a, b], minimum: 2, system: a.coordinateSystem)
        return BMKMetersBetweenCoordinates(pair[0], pair[1])
    }
    public func areaSquareMeters(_ points: [GeoPoint]) throws -> Double {
        var vertices = try coordinates(points, minimum: 3, system: points.first?.coordinateSystem)
        return BMKAreaForPolygon(&vertices, Int32(vertices.count))
    }
    public func circleContains(center: GeoPoint, radiusMeters: Double, point: GeoPoint) throws -> Bool {
        guard radiusMeters.isFinite, radiusMeters >= 0 else { throw LocationProblem("invalidRadius", stage: "geometry") }
        let pair = try coordinates([center, point], minimum: 2, system: center.coordinateSystem)
        return BMKCircleContainsCoordinate(pair[1], pair[0], radiusMeters)
    }
    /// Explicit map-SDK conversion, independent of the process map input convention.
    public func convert(_ point: GeoPoint, to target: CoordinateSystem) throws -> GeoPoint {
        try active()
        if point.coordinateSystem == target { return point }
        let source: BMK_COORD_TYPE
        switch point.coordinateSystem {
        case .gcj02: source = .COORDTYPE_COMMON
        case .bd09ll: source = .COORDTYPE_BD09LL
        case .wgs84: source = .COORDTYPE_GPS
        }
        guard target != .wgs84, !(point.coordinateSystem == .wgs84 && target == .gcj02) else {
            throw LocationProblem("unsupportedConversion", stage: "coordinate")
        }
        let destination: BMK_COORD_TYPE = target == .gcj02 ? .COORDTYPE_COMMON : .COORDTYPE_BD09LL
        let result = BMKCoordTrans(.init(latitude: point.latitude, longitude: point.longitude), source, destination)
        return try GeoPoint(latitude: result.latitude, longitude: result.longitude, coordinateSystem: target)
    }
    public func contains(_ polygon: [GeoPoint], point: GeoPoint) throws -> Bool {
        var vertices = try coordinates(polygon, minimum: 3, system: point.coordinateSystem)
        let target = try coordinates([point], minimum: 1, system: point.coordinateSystem)[0]
        return BMKPolygonContainsCoordinate(target, &vertices, UInt(vertices.count))
    }
    public func nearest(on line: [GeoPoint], to point: GeoPoint) throws -> GeoPoint {
        var path = try coordinates(line, minimum: 2, system: point.coordinateSystem).map(BMKMapPointForCoordinate)
        let target = try coordinates([point], minimum: 1, system: point.coordinateSystem)[0]
        let snapped = BMKGetNearestMapPointFromPolyline(BMKMapPointForCoordinate(target), &path, UInt(path.count))
        let out = BMKCoordinateForMapPoint(snapped)
        return try GeoPoint(latitude: out.latitude, longitude: out.longitude, coordinateSystem: point.coordinateSystem)
    }
    private func store() throws -> BMKFavPoiManager {
        try active()
        if let storedFavorites { return storedFavorites }
        let service = BMKFavPoiManager()
        storedFavorites = service
        return service
    }
    public func favorites() throws -> [BMKFavPoiInfo] { try store().getAllFavPois() as? [BMKFavPoiInfo] ?? [] }
    public func favorite(_ id: String) throws -> BMKFavPoiInfo? { try store().getFavPoi(id) }
    public func addFavorite(_ value: BMKFavPoiInfo) throws -> Int { try store().addFavPoi(value) }
    public func updateFavorite(_ id: String, value: BMKFavPoiInfo) throws -> Bool { try store().updateFavPoi(id, favPoiInfo: value) }
    public func removeFavorite(_ id: String) throws -> Bool { try store().deleteFavPoi(id) }
    public func clearFavorites() throws -> Bool { try store().clearAllFavPois() }

    public enum ExternalDestination {
        case place(BMKOpenPoiDetailOption), nearby(BMKOpenPoiNearbyOption)
        case walking(BMKOpenWalkingRouteOption), transit(BMKOpenTransitRouteOption), driving(BMKOpenDrivingRouteOption)
        case electricCar(BMKOpenNewEngRouteOption), truck(BMKOpenTruckRouteOption)
        case rideGuidance(BMKNaviPara), walkGuidance(BMKNaviPara), driveGuidance(BMKNaviPara)
        case electricCarGuidance(BMKNaviPara), truckGuidance(BMKTruckNaviPara), motorcycleGuidance(BMKNaviPara), walkARGuidance(BMKNaviPara)
    }
    /// The result describes the handoff. The destination app owns its navigation lifecycle.
    public func open(_ destination: ExternalDestination) throws -> BMKOpenErrorCode {
        try active()
        switch destination {
        case .place(let options): return BMKOpenPoi.openBaiduMapPoiDetailPage(options)
        case .nearby(let options): return BMKOpenPoi.openBaiduMapPoiNearbySearch(options)
        case .walking(let options): return BMKOpenRoute.openBaiduMapWalkingRoute(options)
        case .transit(let options): return BMKOpenRoute.openBaiduMapTransitRoute(options)
        case .driving(let options): return BMKOpenRoute.openBaiduMapDrivingRoute(options)
        case .electricCar(let options): return BMKOpenRoute.openBaiduMapNewEngRoute(options)
        case .truck(let options): return BMKOpenRoute.openBaiduMapTruckRoute(options)
        case .rideGuidance(let options): return BMKNavigation.openBaiduMapRide(options)
        case .walkGuidance(let options): return BMKNavigation.openBaiduMapWalk(options)
        case .driveGuidance(let options): return BMKNavigation.openBaiduMapNavigation(options)
        case .electricCarGuidance(let options): return BMKNavigation.openBaiduMapNewEngNavigation(options)
        case .truckGuidance(let options): return BMKNavigation.openBaiduMapTruckNavigation(options)
        case .motorcycleGuidance(let options): return BMKNavigation.openBaiduMapMotorNavigation(options)
        case .walkARGuidance(let options): return BMKNavigation.openBaiduMapwalkARNavigation(options)
        }
    }
    /// Closing the subscription suppresses the reply. It cannot recall an already issued external launch.
    public func openPanorama(_ options: BMKOpenPanoramaOption,
                            completion: @escaping (BMKOpenErrorCode) -> Void) throws -> Subscription {
        try active()
        let id = UUID()
        let request = PanoramaHandoff { [weak self] status in
            guard let self, !self.closed, self.panoramas.removeValue(forKey: id) != nil else { return }
            completion(status)
        }
        panoramas[id] = request
        request.start(options)
        return Subscription { [weak self] in self?.panoramas.removeValue(forKey: id)?.close() }
    }
    public func close() {
        guard !closed else { return }
        closed = true
        panoramas.values.forEach { $0.close() }
        panoramas.removeAll()
        storedFavorites = nil
        withdrawal?.close(); withdrawal = nil
        engine.close()
    }
}

@MainActor private final class PanoramaHandoff: NSObject, BMKOpenPanoramaDelegate {
    private let service = BMKOpenPanorama()
    private var completion: ((BMKOpenErrorCode) -> Void)?

    init(completion: @escaping (BMKOpenErrorCode) -> Void) {
        self.completion = completion
        super.init()
        service.delegate = self
    }
    func start(_ options: BMKOpenPanoramaOption) { service.openBaiduMapPanorama(options) }
    nonisolated func onGetOpenPanoramaStatus(_ ecode: BMKOpenErrorCode) {
        DispatchQueue.main.async { [weak self] in
            guard let self, let callback = self.completion else { return }
            self.close()
            callback(ecode)
        }
    }
    func close() { completion = nil; service.delegate = nil }
}
