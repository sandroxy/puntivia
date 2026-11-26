import Foundation

public enum CoordinateSystem: String, CaseIterable {
    case gcj02
    case bd09ll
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

public struct LocationFix {
    public let coordinate: GeoPoint
    public let sampledAtMs: Int64?
    public let receivedAtMs: Int64
    public let horizontalAccuracyMeters: Double?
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
