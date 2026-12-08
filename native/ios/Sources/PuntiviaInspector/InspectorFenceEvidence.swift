import BMKLocationKit
import Foundation
import PuntiviaLocation

/// Raw SDK evidence stays separate from the map fix and never changes a recorded transition.
enum InspectorFenceEvidence {
    static func location(_ observation: GeofenceMonitor.LocationObservation?) -> [String: String] {
        guard let observation else { return [:] }
        var fields = ["observationReceivedAt": String(observation.receivedAt.timeIntervalSince1970)]
        if let sample = observation.location {
            fields["observationCoordinate"] = "\(sample.coordinate.longitude),\(sample.coordinate.latitude)"
            fields["observationSampledAt"] = String(sample.timestamp.timeIntervalSince1970)
            if sample.horizontalAccuracy >= 0 { fields["observationAccuracyMeters"] = String(sample.horizontalAccuracy) }
        }
        if let problem = observation.problem {
            fields["observationError"] = [problem.nativeDomain ?? problem.code, problem.nativeCode.map(String.init)]
                .compactMap { $0 }.joined(separator: " · ")
        }
        return fields
    }
    static func geometry(_ region: BMKGeoFenceRegion?) -> [String: String] {
        guard let region else { return [:] }
        var fields = [String: String]()
        switch region.coordinateType {
        case .GCJ02: fields["nativeCoordinateSystem"] = "gcj02"
        case .BMK09LL: fields["nativeCoordinateSystem"] = "bd09ll"
        case .WGS84: fields["nativeCoordinateSystem"] = "wgs84"
        default: fields["nativeCoordinateSystem"] = String(region.coordinateType.rawValue)
        }
        if let polygon = region as? BMKGeoFencePolygonRegion {
            fields["nativeGeometry"] = (0..<polygon.count).map {
                "\(polygon.coordinates[$0].longitude),\(polygon.coordinates[$0].latitude)"
            }.joined(separator: "\n")
        } else if let circle = region as? BMKGeoFenceCircleRegion {
            fields["nativeGeometry"] = "\(circle.center.longitude),\(circle.center.latitude)"
            fields["nativeRadiusMeters"] = String(circle.radius)
        }
        return fields
    }
}
