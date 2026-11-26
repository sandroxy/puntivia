import Foundation

public enum CoordinateSystem: String, CaseIterable {
    case gcj02
    case bd09ll
    case wgs84
}

public struct GeoPoint {
    public let latitude: Double
    public let longitude: Double
    public let coordinateSystem: CoordinateSystem

    public init(latitude: Double, longitude: Double, coordinateSystem: CoordinateSystem) throws {
        guard (-90...90).contains(latitude), (-180...180).contains(longitude) else {
            throw LocationProblem("invalidFix", stage: "coordinate")
        }
        self.latitude = latitude
        self.longitude = longitude
        self.coordinateSystem = coordinateSystem
    }
}

public struct LocationDetails {
    public enum Source: String { case gnss, wifi, cellular, network, system, offline, cache, unknown }
    public enum Environment: String { case indoor, outdoor, unknown }
    public enum Signal: String { case good, moderate, weak, unknown }
    public let source: Source
    public let environment: Environment
    public let floor: String?
    public internal(set) var altitudeMeters: Double?
    public internal(set) var speedMetersPerSecond: Double?
    public internal(set) var courseDegrees: Double?
    public internal(set) var satellites: Int? = nil
    public internal(set) var satelliteSignal: Signal = .unknown
}

public struct LocationFix {
    public let coordinate: GeoPoint
    public let sampledAtMs: Int64?
    public let receivedAtMs: Int64
    public let horizontalAccuracyMeters: Double?
    public internal(set) var details = LocationDetails(source: .unknown, environment: .unknown, floor: nil)
}

public struct LocationProblem: Error {
    public let code: String
    public let stage: String
    public let nativeCode: Int?
    public let nativeDomain: String?

    public init(_ code: String, stage: String, nativeCode: Int? = nil, nativeDomain: String? = nil) {
        self.code = code
        self.stage = stage
        self.nativeCode = nativeCode
        self.nativeDomain = nativeDomain
    }
}

/// Close on the main thread. Closing the same subscription twice is safe.
@MainActor public final class Subscription {
    private var cancel: (() -> Void)?
    public init(_ cancel: @escaping () -> Void) { self.cancel = cancel }
    public func close() {
        let action = cancel
        cancel = nil
        action?()
    }
}
