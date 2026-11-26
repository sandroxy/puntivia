import BaiduMapDriver
import CoreLocation
import PuntiviaLocation
import UIKit

/// The host owns the view's placement and appearance lifecycle.
@MainActor public final class PuntiviaMap {
    private static var privacyBinding: Subscription?
    private static let openMaps = NSHashTable<PuntiviaMap>.weakObjects()
    private let runtime: PuntiviaLocation
    private let driver = PVMapDriver()
    private var addresses = [UUID: PVAddressRequest]()
    private var closed = false
    public let view: UIView
    public var onCameraChanged: (() -> Void)? {
        didSet { driver.cameraChanged = onCameraChanged }
    }
    public var onCameraGesture: (() -> Void)? {
        didSet { driver.cameraGesture = onCameraGesture }
    }

    public init(runtime: PuntiviaLocation, onTap: @escaping (GeoPoint) -> Void,
                onError: @escaping (LocationProblem) -> Void) throws {
        try runtime.requireConsent()
        guard let key = runtime.accessKey else { throw LocationProblem("missingKey", stage: "configuration") }
        self.runtime = runtime
        if Self.privacyBinding == nil {
            PVMapDriver.setConsent(true)
            Self.privacyBinding = try runtime.onConsentWithdrawn {
                Self.openMaps.allObjects.forEach { $0.close() }
                PVMapDriver.setConsent(false)
                Self.privacyBinding?.close()
                Self.privacyBinding = nil
            }
        }
        let opened = driver.open(key, bd09: runtime.coordinateSystem == .bd09ll, tap: { coordinate in
            do {
                let point = try GeoPoint(latitude: coordinate.latitude, longitude: coordinate.longitude, coordinateSystem: runtime.coordinateSystem)
                try runtime.requireSupportedPoint(point)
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
        view = driver.view
        Self.openMaps.add(self)
    }

    public func setPoint(_ point: GeoPoint, center: Bool) throws {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        try runtime.requireSupportedPoint(point)
        driver.show(CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude), center: center)
    }

    /// Device fixes and reference pins occupy independent map layers.
    public func setLocationFix(_ fix: LocationFix, center: Bool) throws {
        guard !closed else { throw LocationProblem("mapClosed", stage: "map") }
        try runtime.requireSupportedPoint(fix.coordinate)
        driver.showLocation(CLLocationCoordinate2D(latitude: fix.coordinate.latitude, longitude: fix.coordinate.longitude),
                            accuracy: fix.horizontalAccuracyMeters ?? -1, center: center)
    }

    public enum LabelLanguage { case chinese, english }

    /// Requests translated basemap labels where supplied by the provider.
    public func setLabelLanguage(_ language: LabelLanguage) {
        if !closed { driver.setEnglishLabels(language == .english) }
    }

    public func setDarkAppearance(_ dark: Bool) { if !closed { driver.setDarkAppearance(dark) } }

    /// Resolves a supplied map point in the session's coordinate system. Closing cancels its reply.
    public func reverseGeocode(_ point: GeoPoint, completion: @escaping (Result<String, LocationProblem>) -> Void) throws -> Subscription {
        guard !closed else { throw LocationProblem("mapClosed", stage: "reverseGeocode") }
        try runtime.requireSupportedPoint(point)
        let id = UUID()
        let coordinate = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        addresses[id] = PVAddressRequest(coordinate: coordinate) { [weak self] address, code in
            guard self?.addresses.removeValue(forKey: id) != nil else { return }
            if let address, !address.isEmpty { completion(.success(address)) }
            else { completion(.failure(LocationProblem("addressUnavailable", stage: "reverseGeocode", nativeCode: code?.intValue))) }
        }
        return Subscription { [weak self] in self?.addresses.removeValue(forKey: id)?.cancel() }
    }

    public func clearPoint() { if !closed { driver.clearPoint() } }
    public var centerPoint: GeoPoint? {
        guard !closed else { return nil }
        let center = driver.centerCoordinate()
        guard let point = try? GeoPoint(latitude: center.latitude, longitude: center.longitude, coordinateSystem: runtime.coordinateSystem),
              (try? runtime.requireSupportedPoint(point)) != nil else { return nil }
        return point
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
        addresses.values.forEach { $0.cancel() }
        addresses.removeAll()
        Self.openMaps.remove(self)
        driver.close()
    }
}
