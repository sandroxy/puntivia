import Foundation
import PuntiviaLocation

/// Validates a simple boundary without reordering vertices or silently changing its area.
enum InspectorGeometryValidation {
    /// Cardinal points bound a metric circle for camera fitting and viewport restoration.
    static func circleBounds(_ center: GeoPoint, radius: Double) -> [GeoPoint] {
        circlePoints(center,radius:radius,count:4)
    }

    static func circlePoints(_ center: GeoPoint, radius: Double, count: Int) -> [GeoPoint] {
        let distance = radius / 6_371_008.8, lat = center.latitude * .pi / 180, lon = center.longitude * .pi / 180
        return (0..<count).map { i in
            let angle = Double(i) * 2 * .pi / Double(count)
            let y = asin(max(-1, min(1, sin(lat) * cos(distance) + cos(lat) * sin(distance) * cos(angle))))
            let x = lon + atan2(sin(angle) * sin(distance) * cos(lat), cos(distance) - sin(lat) * sin(y))
            let longitude = (x * 180 / .pi + 540).truncatingRemainder(dividingBy: 360) - 180
            return try! GeoPoint(latitude: y * 180 / .pi, longitude: longitude, coordinateSystem: center.coordinateSystem)
        }
    }
    static func same(_ a: GeoPoint, _ b: GeoPoint) -> Bool {
        a.latitude == b.latitude && a.longitude == b.longitude && a.coordinateSystem == b.coordinateSystem
    }
    static func valid(_ points: [GeoPoint], polygon: Bool) -> Bool {
        guard points.count >= (polygon ? 3 : 2), let first = points.first else { return false }
        guard points.allSatisfy({ $0.coordinateSystem == first.coordinateSystem }) else { return false }
        for i in 1..<points.count where same(points[i - 1], points[i]) { return false }
        guard polygon else { return true }
        let p = points.map { point -> (Double, Double) in
            var x = point.longitude - first.longitude
            if x > 180 { x -= 360 }; if x < -180 { x += 360 }
            return (x, point.latitude - first.latitude)
        }
        func cross(_ a: (Double, Double), _ b: (Double, Double), _ c: (Double, Double)) -> Double {
            (b.0 - a.0) * (c.1 - a.1) - (b.1 - a.1) * (c.0 - a.0)
        }
        let epsilon = 1e-15
        var area = 0.0
        for i in p.indices { let a = p[i], b = p[(i + 1) % p.count]; area += a.0 * b.1 - b.0 * a.1 }
        if abs(area) <= epsilon { return false }
        func onSegment(_ a: (Double, Double), _ b: (Double, Double), _ c: (Double, Double)) -> Bool {
            abs(cross(a, b, c)) <= epsilon && c.0 >= min(a.0,b.0) && c.0 <= max(a.0,b.0) && c.1 >= min(a.1,b.1) && c.1 <= max(a.1,b.1)
        }
        for i in p.indices {
            let a = p[i], b = p[(i + 1) % p.count]
            for j in (i + 1)..<p.count where j != (i + 1) % p.count && (j + 1) % p.count != i {
                let c = p[j], d = p[(j + 1) % p.count]
                if max(a.0,b.0) < min(c.0,d.0) || max(c.0,d.0) < min(a.0,b.0) || max(a.1,b.1) < min(c.1,d.1) || max(c.1,d.1) < min(a.1,b.1) { continue }
                if cross(a,b,c) * cross(a,b,d) < 0 && cross(c,d,a) * cross(c,d,b) < 0 { return false }
                if onSegment(a,b,c) || onSegment(a,b,d) || onSegment(c,d,a) || onSegment(c,d,b) { return false }
            }
        }
        return true
    }
}
