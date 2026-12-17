import BaiduMapDriver
import CoreLocation
import PuntiviaLocation
import UIKit

/// The host owns the view's placement and appearance lifecycle.
@MainActor public final class PuntiviaMap {
    private static var privacyBinding: Subscription?
    private static let openMaps = NSHashTable<PuntiviaMap>.weakObjects()
    let runtime: PuntiviaLocation
    let driver = PVMapDriver()
    private var geocoder: PuntiviaGeocoder?
    private(set) var closed = false
    func requireOpen() throws {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        try runtime.requireConsent()
    }
    public var onPlace: ((BasemapPlace) -> Void)?
    public var onObject: ((String) -> Void)? { didSet { driver.objectTap = onObject } }
    /// After close, this is an empty view so retaining the closed owner does not retain its native renderer.
    public private(set) var view: UIView
    /// Install before showing a fix. The annotation may leave the window or be replaced.
    package var onDeviceViewPositioned: ((UIView) -> Void)? {
        didSet { driver.deviceViewPositioned = onDeviceViewPositioned }
    }
    public var onCameraChanged: (() -> Void)? {
        didSet { driver.cameraChanged = onCameraChanged }
    }
    public var onCameraGesture: (() -> Void)? {
        didSet { driver.cameraGesture = onCameraGesture }
    }

    /// Initial camera values are set before the view can be attached. Nil keeps the SDK's initial value.
    public init(runtime: PuntiviaLocation, initialCenter: GeoPoint? = nil, initialZoom: Double? = nil, onTap: @escaping (GeoPoint) -> Void,
                onError: @escaping (LocationProblem) -> Void) throws {
        try runtime.requireConsent()
        if let initialCenter { try runtime.requireSupportedPoint(initialCenter) }
        if let initialZoom, !initialZoom.isFinite || !(4...22).contains(initialZoom) {
            throw LocationProblem("invalidZoom", stage: "camera")
        }
        guard let key = runtime.accessKey else { throw LocationProblem("missingKey", stage: "configuration") }
        self.runtime = runtime
        try Self.preparePrivacy(runtime)
        let opened = driver.open(key, bd09: runtime.coordinateSystem == .bd09ll, tap: { coordinate in
            do {
                let point = try runtime.mapPoint(latitude: coordinate.latitude, longitude: coordinate.longitude)
                onTap(point)
            } catch let error as LocationProblem { onError(error) }
            catch { onError(LocationProblem("invalidFix", stage: "map")) }
        }, authentication: { code in
            if code != 0 {
                let error = LocationProblem("authenticationFailed", stage: "mapAuthentication", nativeCode: Int(code))
                runtime.recordMapFailure(error)
                onError(error)
            }
        })
        guard opened else { throw LocationProblem("providerFailed", stage: "mapInitialize") }
        driver.initializeCamera(CLLocationCoordinate2D(latitude: initialCenter?.latitude ?? 0,
            longitude: initialCenter?.longitude ?? 0), hasCenter: initialCenter != nil,
            zoom: initialZoom.map(NSNumber.init(value:)))
        view = driver.view
        Self.openMaps.add(self)
        driver.placeTap = { [weak self] coordinate, name, id, traffic in
            guard let self, !self.closed else { return }
            do {
                let point = try runtime.mapPoint(latitude: coordinate.latitude, longitude: coordinate.longitude)
                if let callback = self.onPlace {
                    callback(BasemapPlace(coordinate: point, name: name?.isEmpty == false ? name : nil, id: id?.isEmpty == false ? id : nil, trafficEventCode: traffic == 0 ? nil : traffic))
                } else { onTap(point) }
            } catch let error as LocationProblem { onError(error) }
            catch { onError(LocationProblem("invalidFix", stage: "map")) }
        }
        driver.longPress = { [weak self] coordinate in
            guard let self else { return }
            do { onLongPress?(try runtime.mapPoint(latitude: coordinate.latitude, longitude: coordinate.longitude)) }
            catch let error as LocationProblem { onError(error) }
            catch { onError(LocationProblem("invalidFix", stage: "map")) }
        }
    }

    static func preparePrivacy(_ runtime: PuntiviaLocation) throws {
        if Self.privacyBinding == nil {
            PVMapDriver.setConsent(true)
            Self.privacyBinding = try runtime.onConsentWithdrawn {
                Self.openMaps.allObjects.forEach { $0.close() }
                PuntiviaGeocoder.openClients.allObjects.forEach { $0.close() }
                PVMapDriver.setConsent(false)
                Self.privacyBinding?.close()
                Self.privacyBinding = nil
            }
        }
    }

    public var isReady: Bool { !closed && driver.ready }
    public var onReady: (() -> Void)? { didSet { driver.loaded = onReady } }
    public var onLongPress: ((GeoPoint) -> Void)?

    /// View-local points for positioning host overlays and accessibility elements.
    public func screenPosition(of point: GeoPoint) throws -> CGPoint? {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        try runtime.requireSupportedPoint(point)
        guard isReady else { return nil }
        return driver.screenPosition(CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude))
    }
    public func setDeviceHeading(_ degrees: Double?) throws {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        if let degrees, !(0..<360).contains(degrees) { throw LocationProblem("invalidHeading", stage: "map") }
        driver.setDeviceHeading(degrees.map(NSNumber.init(value:)))
    }
    public enum Basemap { case standard, satellite, blank }
    public func setBasemap(_ type: Basemap) throws {
        try requireOpen()
        switch type {
        case .standard: driver.setBasemap(.standard)
        case .satellite: driver.setBasemap(.satellite)
        case .blank: driver.setBasemap(.none)
        }
    }

    /// Anchor is in map-view points. Omitting it uses the physical center of the view.
    public func moveCamera(to point: GeoPoint, zoom: Double? = nil, anchor: CGPoint? = nil, animated: Bool = false) throws {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        try runtime.requireSupportedPoint(point)
        if let zoom, !(4...22).contains(zoom) { throw LocationProblem("invalidZoom", stage: "camera") }
        driver.move(CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude),
                    zoom: zoom.map(NSNumber.init(value:)), anchor: anchor.map(NSValue.init(cgPoint:)), animated: animated)
    }

    public func setTargetArea(center: GeoPoint, radiusMeters: Double) throws {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        try runtime.requireSupportedPoint(center)
        guard (1...Double(Int32.max)).contains(radiusMeters) else { throw LocationProblem("invalidRadius", stage: "map") }
        driver.targetArea(CLLocationCoordinate2D(latitude: center.latitude, longitude: center.longitude), radius: radiusMeters)
    }
    public func clearTargetArea() { if !closed { driver.clearTargetArea() } }

    public func setPoint(_ point: GeoPoint, center: Bool) throws {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        try runtime.requireSupportedPoint(point)
        driver.show(CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude), center: center)
    }

    /// Device fixes and reference pins occupy independent map layers.
    public func setLocationFix(_ fix: LocationFix, center: Bool) throws {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        try setDevicePoint(fix.coordinate, accuracyMeters: fix.horizontalAccuracyMeters, center: center)
    }

    public func setDevicePoint(_ point: GeoPoint, accuracyMeters: Double?, center: Bool = false) throws {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        try runtime.requireSupportedPoint(point)
        if let accuracyMeters, !accuracyMeters.isFinite || accuracyMeters < 0 {
            throw LocationProblem("invalidAccuracy", stage: "map")
        }
        driver.showLocation(CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude),
                            accuracy: accuracyMeters ?? -1, center: center)
    }

    public enum LabelLanguage { case chinese, english }

    /// Requests translated basemap labels where supplied by the provider.
    public func setLabelLanguage(_ language: LabelLanguage) {
        if !closed { driver.setEnglishLabels(language == .english) }
    }

    /// Reserves space for the provider's scale and attribution without moving the camera.
    public func positionControls(above bottomInset: CGFloat) {
        if !closed { driver.positionControls(above: max(0, bottomInset)) }
    }
    public func setDarkAppearance(_ dark: Bool) { if !closed { driver.setDarkAppearance(dark) } }

    /// Resolves a supplied map point in the session's coordinate system. Closing cancels its reply.
    public func reverseGeocode(_ point: GeoPoint, completion: @escaping (Result<String, LocationProblem>) -> Void) throws -> Subscription {
        try lookupAddress(point) { completion($0.map(\.formatted)) }
    }

    /// Resolves the structured address and nearby places for one supplied point.
    public func lookupAddress(_ point: GeoPoint, completion: @escaping (Result<PlaceAddress, LocationProblem>) -> Void) throws -> Subscription {
        guard !closed else { throw LocationProblem("mapClosed", stage: "reverseGeocode") }
        if geocoder == nil { geocoder = try PuntiviaGeocoder(runtime: runtime) }
        return try geocoder!.lookup(point,completion:completion)
    }

    public func clearPoint() { if !closed { driver.clearPoint() } }
    public var centerPoint: GeoPoint? {
        guard !closed else { return nil }
        let center = driver.centerCoordinate()
        return try? runtime.mapPoint(latitude: center.latitude, longitude: center.longitude)
    }

    public func resetNorth() { if !closed { driver.resetNorth() } }
    /// Clockwise screen angle of geographic north.
    public var northAngle: Double { closed ? 0 : driver.northAngle() }

    public func clearLocation() { if !closed { driver.clearLocation() } }

    public func appear() { if !closed { driver.appear() } }
    public func disappear() { if !closed { driver.disappear() } }

    public func close() {
        guard !closed else { return }
        closed = true
        geocoder?.close()
        geocoder = nil
        Self.openMaps.remove(self)
        onDeviceViewPositioned = nil
        driver.close()
        view = UIView()
    }
}
