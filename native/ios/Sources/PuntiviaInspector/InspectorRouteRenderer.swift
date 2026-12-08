import BaiduMapAPI_Map
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import UIKit

@MainActor final class InspectorRouteRenderer {
    private struct Station { let point: GeoPoint; let dot, label: UIImage; var view: BMKAnnotationView?; var labeled = false }
    private var stations: [String: Station] = [:]
    func release() { stations.removeAll() }
    struct Segment {
        let sourceIndex: Int
        let points: [GeoPoint]
        let color: UIColor
        let walking, walkingConnection: Bool
        let departure, arrival: String
    }
    func clear(_ map: PuntiviaMap) throws {
        release()
        try map.removeObjects(map.objectIdentifiers.filter { $0 == "puntivia.route" || $0.hasPrefix("puntivia.route.") })
    }
    static func segments(_ route: InspectorRoutePlan, search: PuntiviaSearch) throws -> [Segment] {
        try route.legs.compactMap { leg in
            let points = try search.routeCoordinates(of: leg.step)
            // A one-point walking step is a real route anchor, not missing geometry.
            guard points.count >= 2 || (route.mode == "plan_walk" && points.count == 1) else { return nil }
            // Provider walking legs use dots only within public transport routes.
            return Segment(sourceIndex: leg.id, points: points, color: leg.color,
                           walking: leg.walking, walkingConnection: route.publicTransport && leg.walking,
                           departure: leg.departure, arrival: leg.arrival)
        }
    }
    /// A dotted connector describes the gap between adjacent walking steps, never a missing step.
    static func walkingConnections(_ segments: [Segment]) -> [Segment] {
        zip(segments, segments.dropFirst()).compactMap { before, after in
            guard before.walking, after.walking, !before.walkingConnection, !after.walkingConnection,
                  after.sourceIndex == before.sourceIndex + 1,
                  let from = before.points.last, let to = after.points.first,
                  from.latitude != to.latitude || from.longitude != to.longitude else { return nil }
            return Segment(sourceIndex: before.sourceIndex, points: [from, to], color: before.color,
                           walking: true, walkingConnection: true, departure: "", arrival: "")
        }
    }
    func draw(_ segments: [Segment], on map: PuntiviaMap, t: InspectorText) throws {
        guard let first = segments.first?.points.first, let last = segments.last?.points.last else { throw LocationProblem("missingGeometry", stage: "route") }
        try clear(map)
        let arrows = Self.arrowTexture()
        var annotations: [String: BMKPointAnnotation] = [:]
        for (index, segment) in (segments + Self.walkingConnections(segments)).enumerated() {
            let points = segment.points
            guard points.count >= 2 else { continue }
            var coords = points.map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) }
            if !segment.walkingConnection {
                for outline in [true, false] {
                    guard let shape = BMKPolyline(coordinates: &coords, count: UInt(coords.count)) else { throw LocationProblem("invalidGeometry", stage: "route") }
                    let id = outline ? "puntivia.route.case\(index)" : index == 0 ? "puntivia.route" : "puntivia.route.segment\(index)"
                    try map.putProviderOverlay(id, overlay: shape, order: outline ? 4 : 5) { overlay in
                        let view = BMKPolylineView(overlay: overlay)
                        view?.strokeColor = outline ? .pvPane : segment.color
                        view?.lineWidth = outline ? 12 : 9
                        view?.lineJoinType = kBMKLineJoinRound; view?.lineCapType = kBMKLineCapRound
                        return view
                    }
                }
            }
            let texture = segment.walkingConnection ? Self.walkingTexture(color: segment.color) : arrows
            let textureID = segment.walkingConnection ? (index == 0 ? "puntivia.route" : "puntivia.route.segment\(index)") : "puntivia.route.arrows\(index)"
            guard let shape = BMKMultiPolyline(coordinates: &coords, count: UInt(coords.count), drawIndexs: Array(repeating: NSNumber(value: 0), count: coords.count - 1)) else { throw LocationProblem("invalidGeometry", stage: "route") }
            // Gap dots sit beneath solid-step caps so their halos cannot punch white holes into the line.
            let order = index >= segments.count ? 3 : segment.walkingConnection ? 5 : 6
            try map.putProviderOverlay(textureID, overlay: shape, order: order) { overlay in
                guard let shape = overlay as? BMKMultiPolyline else { return nil }
                let view = BMKMultiTexturePolylineView(multiPolyline: shape)
                view?.textureImages = [texture]; view?.lineWidth = segment.walkingConnection ? 7 : 9
                view?.lineJoinType = kBMKLineJoinRound; view?.lineCapType = kBMKLineCapRound
                return view
            }
            if !segment.walking {
                for (suffix, point, name) in [("departure", points.first!, segment.departure), ("arrival", points.last!, segment.arrival)] where !name.isEmpty {
                    let id = "puntivia.route.station\(index)." + suffix
                    let annotation = BMKPointAnnotation(); annotation.coordinate = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude); annotation.title = name
                    annotations[id] = annotation
                    stations[id] = Station(point: point, dot: Self.stationImage("", color: segment.color), label: Self.stationImage(name, color: segment.color))
                }
            }
        }
        try map.putProviderAnnotations(annotations) { [weak self] id, annotation in
            guard let self, var station = self.stations[id] else { return nil }
            let view = BMKAnnotationView(annotation: annotation, reuseIdentifier: "puntivia.route.station")
            view?.image = station.dot; view?.canShowCallout = true
            station.view = view; self.stations[id] = station
            return view
        }
        let start = BMKPointAnnotation(); start.coordinate = CLLocationCoordinate2D(latitude: first.latitude, longitude: first.longitude)
        let end = BMKPointAnnotation(); end.coordinate = CLLocationCoordinate2D(latitude: last.latitude, longitude: last.longitude)
        let startImage = Self.marker(t("route_start_marker"), color: .pvSuccess)
        let endImage = Self.marker(t("route_end_marker"), color: .pvBad)
        try map.putProviderAnnotations(["puntivia.route.start": start, "puntivia.route.end": end]) { id, annotation in
            let view = BMKAnnotationView(annotation: annotation, reuseIdentifier: "puntivia.route.endpoint")
            view?.image = id.hasSuffix("start") ? startImage : endImage
            view?.centerOffset = CGPoint(x: 0, y: -20)
            view?.canShowCallout = false
            return view
        }
    }
    func updateLabels(_ map: PuntiviaMap) {
        var occupied: [CGRect] = []
        for id in stations.keys.sorted() {
            guard var station = stations[id], let view = station.view else { continue }
            let position = try? map.screenPosition(of: station.point)
            let rect = position.map { CGRect(x: $0.x + 12, y: $0.y - 14, width: station.label.size.width, height: 28) }
            let visible = (map.zoomLevel ?? 0) >= 15 && rect.map { bounds in map.view.bounds.intersects(bounds) && !occupied.contains(where: { $0.intersects(bounds) }) } == true
            if visible, let rect { occupied.append(rect) }
            if visible != station.labeled {
                station.labeled = visible
                view.image = visible ? station.label : station.dot
                view.centerOffset = CGPoint(x: visible ? station.label.size.width / 2 - 8 : 0, y: 0)
                stations[id] = station
            }
        }
    }
    // Texture aspect ratio controls screen-space pitch: 9 pt × 4 = 36 pt.
    private static func arrowTexture() -> UIImage {
        let format = UIGraphicsImageRendererFormat(); format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: 64, height: 256), format: format).image { _ in
            let path = UIBezierPath(); path.move(to: CGPoint(x: 18, y: 121)); path.addLine(to: CGPoint(x: 32, y: 135)); path.addLine(to: CGPoint(x: 46, y: 121))
            path.lineWidth = 7; path.lineJoinStyle = .round; path.lineCapStyle = .round
            UIColor.white.withAlphaComponent(0.95).setStroke(); path.stroke()
        }
    }
    // One texture keeps the 7 pt halo and 4.5 pt dot in phase, with a 14 pt pitch.
    private static func walkingTexture(color: UIColor) -> UIImage {
        let format = UIGraphicsImageRendererFormat(); format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: 64, height: 128), format: format).image { _ in
            UIColor.pvPane.setFill(); UIBezierPath(ovalIn: CGRect(x: 0, y: 32, width: 64, height: 64)).fill()
            let diameter = CGFloat(64 * 4.5 / 7)
            color.setFill(); UIBezierPath(ovalIn: CGRect(x: 32 - diameter / 2, y: 64 - diameter / 2, width: diameter, height: diameter)).fill()
        }
    }
    private static func stationImage(_ title: String, color: UIColor) -> UIImage {
        let font = InspectorStyle.text(12, .semibold)
        let width = title.isEmpty ? CGFloat(16) : min(200, (title as NSString).size(withAttributes: [.font: font]).width + 30)
        return UIGraphicsImageRenderer(size: CGSize(width: width, height: 26)).image { _ in
            if !title.isEmpty {
                UIColor.pvPane.setFill(); UIBezierPath(roundedRect: CGRect(x: 15, y: 0, width: width - 15, height: 26), cornerRadius: 5).fill()
                let style = NSMutableParagraphStyle(); style.lineBreakMode = .byTruncatingTail
                (title as NSString).draw(in: CGRect(x: 21, y: 5, width: width - 26, height: 20), withAttributes: [.font: font, .foregroundColor: UIColor.pvInk, .paragraphStyle: style])
            }
            UIColor.white.setFill(); let ring = UIBezierPath(ovalIn: CGRect(x: 2, y: 7, width: 12, height: 12)); ring.fill()
            color.setStroke(); ring.lineWidth = 2; ring.stroke()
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
