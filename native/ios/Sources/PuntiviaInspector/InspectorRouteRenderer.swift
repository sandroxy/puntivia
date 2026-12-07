import BaiduMapAPI_Map
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import UIKit

@MainActor enum InspectorRouteRenderer {
    struct Segment {
        let points: [GeoPoint]
        let color: UIColor
        let walking: Bool
    }
    static func clear(_ map: PuntiviaMap) throws {
        try map.removeObjects(map.objectIdentifiers.filter { $0 == "puntivia.route" || $0.hasPrefix("puntivia.route.") })
    }
    static func segments(_ route: InspectorRoutePlan, search: PuntiviaSearch) throws -> [Segment] {
        try route.legs.compactMap { leg in
            guard leg.step.pointsCount >= 2, let shape = BMKPolyline(points: leg.step.points, count: UInt(leg.step.pointsCount)) else { return nil }
            var values = [CLLocationCoordinate2D](repeating: CLLocationCoordinate2D(), count: Int(shape.pointCount))
            shape.getCoordinates(&values, range: NSRange(location: 0, length: values.count))
            return Segment(points: try values.map { try search.coordinate(of: $0) }, color: leg.color, walking: leg.walking)
        }
    }
    static func draw(_ segments: [Segment], on map: PuntiviaMap, t: InspectorText) throws {
        guard let first = segments.first?.points.first, let last = segments.last?.points.last else { throw LocationProblem("missingGeometry", stage: "route") }
        try clear(map)
        for (index, segment) in segments.enumerated() {
            let points = segment.points
            try map.putObject("puntivia.route.case\(index)", .line(points, color: .pvPane, width: 9), order: 4)
            var coords = points.map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) }
            guard let shape = BMKPolyline(coordinates: &coords, count: UInt(coords.count)) else { throw LocationProblem("invalidGeometry", stage: "route") }
            try map.putProviderOverlay(index == 0 ? "puntivia.route" : "puntivia.route.segment\(index)", overlay: shape, order: 5) { overlay in
                let view = BMKPolylineView(overlay: overlay)
                view?.strokeColor = segment.color; view?.lineWidth = segment.walking ? 4 : 6
                view?.lineDashType = segment.walking ? kBMKLineDashTypeDot : kBMKLineDashTypeNone
                return view
            }
        }
        let start = BMKPointAnnotation(); start.coordinate = CLLocationCoordinate2D(latitude: first.latitude, longitude: first.longitude)
        let end = BMKPointAnnotation(); end.coordinate = CLLocationCoordinate2D(latitude: last.latitude, longitude: last.longitude)
        let startImage = marker(t("route_start_marker"), color: .pvSuccess)
        let endImage = marker(t("route_end_marker"), color: .pvBad)
        try map.putProviderAnnotations(["puntivia.route.start": start, "puntivia.route.end": end]) { id, annotation in
            let view = BMKAnnotationView(annotation: annotation, reuseIdentifier: "puntivia.route.endpoint")
            view?.image = id.hasSuffix("start") ? startImage : endImage
            view?.centerOffset = CGPoint(x: 0, y: -20)
            view?.canShowCallout = false
            return view
        }
    }
    private static func marker(_ title: String, color: UIColor) -> UIImage {
        let size = CGSize(width: 44, height: 48)
        return UIGraphicsImageRenderer(size: size).image { context in
            let outline = UIBezierPath(roundedRect: CGRect(x: 3, y: 2, width: 38, height: 38), cornerRadius: 19)
            UIColor.white.setFill(); outline.fill()
            color.setFill(); UIBezierPath(ovalIn: CGRect(x: 6, y: 5, width: 32, height: 32)).fill()
            let tail = UIBezierPath(); tail.move(to: CGPoint(x: 16, y: 37)); tail.addLine(to: CGPoint(x: 22, y: 47)); tail.addLine(to: CGPoint(x: 28, y: 37)); tail.close(); color.setFill(); tail.fill()
            let style = NSMutableParagraphStyle(); style.alignment = .center
            let attrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: title.count > 2 ? 11 : 16, weight: .bold), .foregroundColor: UIColor.white, .paragraphStyle: style]
            (title as NSString).draw(in: CGRect(x: 6, y: title.count > 2 ? 14 : 11, width: 32, height: 24), withAttributes: attrs)
        }
    }
}
