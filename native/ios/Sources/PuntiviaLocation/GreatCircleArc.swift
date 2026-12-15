import Foundation

/// A minor arc in the local frame (start, forward, normal), on GeoPoint's sphere.
struct GreatCircleArc: Sendable {
    static let radius = 6_371_008.8
    private static let angularEpsilon = 1e-14
    struct Vector: Sendable {
        let x, y, z: Double
        init(_ point: GeoPoint) {
            let lat = point.latitude * .pi / 180, lon = point.longitude * .pi / 180
            self.init(cos(lat) * cos(lon), cos(lat) * sin(lon), sin(lat))
        }
        init(_ x: Double, _ y: Double, _ z: Double) { self.x = x; self.y = y; self.z = z }
        func dot(_ b: Vector) -> Double { x * b.x + y * b.y + z * b.z }
        func cross(_ b: Vector) -> Vector { Vector(y*b.z - z*b.y, z*b.x - x*b.z, x*b.y - y*b.x) }
    }

    private let from, to: GeoPoint
    private let start, forward: Vector
    let length: Double

    init(_ from: GeoPoint, _ to: GeoPoint) throws {
        self.from = from
        self.to = to
        start = Vector(from)
        let end = Vector(to), normal = start.cross(end)
        let sine = sqrt(normal.dot(normal)), cosine = start.dot(end)
        if sine <= Self.angularEpsilon {
            guard cosine >= 0 else { throw LocationProblem("ambiguousArc", stage: "geometry") }
            length = 0
            forward = start
        } else {
            length = Self.radius * atan2(sine, cosine)
            forward = Vector(normal.x / sine, normal.y / sine, normal.z / sine).cross(start)
        }
    }

    func point(_ metres: Double) throws -> GeoPoint {
        if metres <= 0 { return from }
        if metres >= length { return to }
        let a = cos(metres / Self.radius), b = sin(metres / Self.radius)
        let x = a*start.x + b*forward.x, y = a*start.y + b*forward.y, z = a*start.z + b*forward.z
        return try GeoPoint(latitude: atan2(z, hypot(x, y)) * 180 / .pi,
                            longitude: atan2(y, x) * 180 / .pi, coordinateSystem: from.coordinateSystem)
    }

    /// At the pole of this great circle every station is equally close.
    func along(_ target: Vector) -> Double {
        guard length > 0 else { return 0 }
        let a = start.dot(target), b = forward.dot(target)
        guard hypot(a, b) > Self.angularEpsilon else { return .nan }
        let metres = Self.radius * atan2(b, a)
        if abs(metres) <= Self.radius * Self.angularEpsilon { return 0 }
        if abs(metres - length) <= Self.radius * Self.angularEpsilon { return length }
        if metres < 0 { return metres + .pi * Self.radius < length / 2 ? length : 0 }
        return min(metres, length)
    }

    func offset(_ target: GeoPoint) throws -> Double {
        try offset(target, vector: Vector(target))
    }

    func offset(_ target: GeoPoint, vector: Vector) throws -> Double {
        let station = along(vector)
        return station.isNaN ? .pi * Self.radius / 2 : try target.distance(to: point(station))
    }
}
