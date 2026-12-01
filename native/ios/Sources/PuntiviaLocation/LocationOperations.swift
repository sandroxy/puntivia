import BaiduLocationDriver
import CoreLocation
import Foundation
import UIKit

@MainActor public final class LocationOperations {
    public struct NetworkObservation {
        public let providerState: Int
        public let receivedAt: Date
    }
    public struct MercatorPoint {
        public let easting, northing: Double
        public init(easting: Double, northing: Double) throws {
            guard easting.isFinite, northing.isFinite else { throw LocationProblem("invalidCoordinate", stage: "projection") }
            self.easting = easting
            self.northing = northing
        }
    }
    private unowned let runtime: PuntiviaLocation
    private var networkObservers = [UUID: (Result<NetworkObservation, LocationProblem>) -> Void]()
    init(_ runtime: PuntiviaLocation) { self.runtime = runtime }

    public func sdkVersion() throws -> String {
        try runtime.requireConsent()
        return PVLocationDriver.sdkVersion()
    }

    public func covers(_ point: GeoPoint) throws -> Bool {
        try runtime.requireConsent()
        return PVLocationDriver.covers(point.native, system: point.coordinateSystem.rawValue)
    }

    public func convert(_ point: GeoPoint, to target: CoordinateSystem) throws -> GeoPoint {
        try runtime.requireConsent()
        if target == point.coordinateSystem { return point }
        guard target == .bd09ll else { throw LocationProblem("unsupportedConversion", stage: "coordinate") }
        let result = PVLocationDriver.convert(point.native, from: point.coordinateSystem.rawValue, to: target.rawValue)
        return try GeoPoint(latitude: result.latitude, longitude: result.longitude, coordinateSystem: target)
    }

    public func project(_ point: GeoPoint) throws -> MercatorPoint {
        try runtime.requireConsent()
        let result = PVLocationDriver.convert(point.native, from: point.coordinateSystem.rawValue, to: "bd09mc")
        return try MercatorPoint(easting: result.longitude, northing: result.latitude)
    }
    public func unproject(_ point: MercatorPoint) throws -> GeoPoint {
        try runtime.requireConsent()
        let result = PVLocationDriver.convert(.init(latitude: point.northing, longitude: point.easting), from: "bd09mc", to: "bd09ll")
        return try GeoPoint(latitude: result.latitude, longitude: result.longitude, coordinateSystem: .bd09ll)
    }

    /// Queries the active manager and keeps listening for its network-state changes until closed.
    public func observeNetwork(_ observer: @escaping (Result<NetworkObservation, LocationProblem>) -> Void) throws -> Subscription {
        try runtime.requireConsent()
        let id = UUID()
        networkObservers[id] = observer
        guard runtime.driver?.requestNetworkState({ [weak self] state, error, date in
            guard let self else { return }
            let value: Result<NetworkObservation, LocationProblem>
            if let error = error as NSError? {
                value = .failure(LocationProblem("providerFailed", stage: "networkState", nativeCode: error.code, nativeDomain: error.domain))
            } else {
                value = .success(NetworkObservation(providerState: state, receivedAt: date))
            }
            for callback in Array(self.networkObservers.values) { callback(value) }
        }) == true else {
            networkObservers[id] = nil
            throw LocationProblem("noActiveClient", stage: "networkState")
        }
        return Subscription { [weak self] in
            self?.networkObservers[id] = nil
            if self?.networkObservers.isEmpty == true { self?.runtime.driver?.cancelNetworkObservation() }
        }
    }

    /// The host supplies its registered purpose key and initiates this request from the foreground.
    public func requestTemporaryPrecision(purposeKey: String) async throws -> CLAccuracyAuthorization {
        try runtime.requireConsent()
        let descriptions = Bundle.main.object(forInfoDictionaryKey: "NSLocationTemporaryUsageDescriptionDictionary") as? [String: String]
        guard let description = descriptions?[purposeKey], !description.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw LocationProblem("missingPurposeDescription", stage: "temporaryAccuracy")
        }
        let status = CLLocationManager().authorizationStatus
        guard [.authorizedAlways, .authorizedWhenInUse].contains(status) else { throw LocationProblem("permissionDenied", stage: "temporaryAccuracy") }
        return try await withCheckedThrowingContinuation { reply in
            let driver = runtime.driver ?? PVLocationDriver()
            driver.requestTemporaryAccuracy(purposeKey) { error in
                DispatchQueue.main.async {
                    guard self.runtime.hasConsent else { reply.resume(throwing: LocationProblem("consentRequired", stage: "privacy")); return }
                if let error = error as NSError? {
                    reply.resume(throwing: LocationProblem("providerFailed", stage: "temporaryAccuracy", nativeCode: error.code, nativeDomain: error.domain))
                } else { reply.resume(returning: CLLocationManager().accuracyAuthorization) }
                }
            }
        }
    }
    private var background: UUID?

    /// Enables an existing continuous request in the background. Changing the native setting briefly
    /// restarts acquisition without replacing subscriptions. Closing restores the original setting.
    public func startBackground() throws -> Subscription {
        try runtime.requireConsent()
        guard UIApplication.shared.applicationState == .active else { throw LocationProblem("foregroundRequired", stage: "background") }
        guard background == nil else { throw LocationProblem("alreadyActive", stage: "background") }
        guard (Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location") else {
            throw LocationProblem("missingBackgroundMode", stage: "background")
        }
        guard !runtime.isSingle, let driver = runtime.driver else { throw LocationProblem("noActiveWatch", stage: "background") }
        let previous = driver.backgroundEnabled
        guard driver.enableBackground(true) else { throw LocationProblem("noActiveClient", stage: "background") }
        driver.beginBackgroundActivity()
        let id = UUID()
        background = id
        return Subscription { [weak self, weak driver] in
            guard self?.background == id else { return }
            self?.background = nil
            driver?.endBackgroundActivity()
            _ = driver?.enableBackground(previous)
        }
    }
    func providerStopped() {
        background = nil
        networkObservers.removeAll()
    }
}

extension GeoPoint {
    var native: CLLocationCoordinate2D { .init(latitude: latitude, longitude: longitude) }
}
