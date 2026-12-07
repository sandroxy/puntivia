import Foundation
import PuntiviaLocation

/// Human-facing pairs use longitude,latitude; named storage and native argument order stay unchanged.
enum InspectorCoordinateText {
    static func systemName(_ identifier: String) -> String {
        CoordinateSystem(rawValue: identifier.lowercased())?.displayName ?? identifier
    }
    static func format(_ point: GeoPoint) -> String {
        String(format: "%.8f,%.8f", locale: Locale(identifier: "en_US_POSIX"), point.longitude, point.latitude)
    }
    static func parse(_ value: String, system: CoordinateSystem) throws -> GeoPoint {
        let pair = value.replacingOccurrences(of: "，", with: ",").components(separatedBy: ",")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        guard pair.count == 2, let longitude = Double(pair[0]), let latitude = Double(pair[1]) else {
            throw LocationProblem("invalidCoordinate", stage: "coordinateInput")
        }
        return try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: system)
    }
}
