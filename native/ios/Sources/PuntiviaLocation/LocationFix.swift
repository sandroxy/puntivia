import Foundation

public enum CoordinateSystem: String, CaseIterable, Sendable {
    case gcj02
    case bd09ll
    case wgs84
}

public struct GeoPoint: Sendable {
    public let latitude: Double
    public let longitude: Double
    public let coordinateSystem: CoordinateSystem

    /// Great-circle distance using the same mean Earth radius as Android.
    public func distance(to other: GeoPoint) throws -> Double {
        guard coordinateSystem == other.coordinateSystem else { throw LocationProblem("coordinateSystemMismatch", stage: "distance") }
        let radians = Double.pi / 180
        let a = sin((other.latitude - latitude) * radians / 2)
        let b = sin((other.longitude - longitude) * radians / 2)
        let h = a*a + cos(latitude*radians) * cos(other.latitude*radians) * b*b
        return 12_742_017.6 * asin(sqrt(min(1, max(0, h))))
    }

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
    public internal(set) var supplement = LocationSupplement()
    public internal(set) var address: String?
    public internal(set) var locationDescription: String?
    public internal(set) var nearbyPlaces: [String] = []
    public internal(set) var poiRegion: String?
    public internal(set) var buildingID: String?
    public internal(set) var buildingName: String?
    public internal(set) var networkState: Int?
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
    var servingSubscription: Subscription?
    var locationRequestID: Int?
    /// Nil for handles that do not acquire a position.
    public var requestID: Int? { servingSubscription?.requestID ?? locationRequestID }
    public internal(set) var configuration: ProviderConfiguration? {
        get { servingSubscription?.configuration ?? effective }
        set { effective = newValue }
    }
    private var effective: ProviderConfiguration?
    private var cancel: (() -> Void)?
    public init(_ cancel: @escaping () -> Void) { self.cancel = cancel }
    public func close() {
        let action = cancel
        cancel = nil
        action?()
    }
}
