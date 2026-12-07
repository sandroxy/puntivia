import PuntiviaLocation
import PuntiviaMap

/// The card describes the map task. A recorded point never borrows live accuracy or freshness.
enum InspectorMapContext {
    case device
    case point(GeoPoint, name: String?, identifier: String?, address: String?, place: BasemapPlace?, star: InspectorStar? = nil)
    case history(InspectorHistoryRecord, original: GeoPoint, display: GeoPoint)
    case route(title: String, summary: String, plan: InspectorRoutePlan)

    var point: GeoPoint? {
        switch self { case .point(let point, _, _, _, _, _): return point; case .history(_, _, let point): return point; default: return nil }
    }
    var place: BasemapPlace? { if case .point(_, _, _, _, let place, _) = self { return place }; return nil }
    var name: String? { if case .point(_, let name, _, _, _, _) = self { return name }; return nil }
    var address: String? { if case .point(_, _, _, let address, _, _) = self { return address }; return nil }
    var identifier: String? { if case .point(_, _, let id, _, _, _) = self { return id }; return nil }
    var record: InspectorHistoryRecord? { if case .history(let record, _, _) = self { return record }; return nil }
    var original: GeoPoint? { if case .history(_, let original, _) = self { return original }; return try? star?.points.first?.point() }
    var star: InspectorStar? { if case .point(_, _, _, _, _, let star) = self { return star }; return nil }
    var routePlan: InspectorRoutePlan? { if case .route(_, _, let plan) = self { return plan }; return nil }
    var routeSummary: String? { if case .route(_, let summary, _) = self { return summary }; return nil }
    var routeTitle: String? { if case .route(let title, _, _) = self { return title }; return nil }
}

extension InspectorHistoryRecord {
    func coordinate() throws -> GeoPoint {
        guard let latitude = fields["latitude"].flatMap(Double.init), let longitude = fields["longitude"].flatMap(Double.init),
              let system = fields["coordinateSystem"].flatMap(CoordinateSystem.init(rawValue:)) else {
            throw LocationProblem("missingCoordinate", stage: "history")
        }
        return try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: system)
    }
    /// Conversion uses local algorithms within domestic coverage. The stored record stays unchanged.
    @MainActor func mapCoordinate(in runtime: PuntiviaLocation) throws -> (original: GeoPoint, display: GeoPoint) {
        let original = try coordinate()
        do { try runtime.requireSupportedPoint(original); return (original, original) }
        catch let error as LocationProblem {
            guard error.code == "coordinateSystemMismatch", original.coordinateSystem != runtime.coordinateSystem,
                  try runtime.operations.covers(original) else { throw error }
            let display = try CoordinateTransforms.convert(original, to: runtime.coordinateSystem, region: .domestic)
            try runtime.requireSupportedPoint(display)
            return (original, display)
        }
    }
}
