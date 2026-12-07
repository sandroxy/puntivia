import Foundation

/// Synchronous local coordinate mathematics; no SDK initialization, consent or network access.
/// Numerical inversion preserves the forward model, not surveyed or provider accuracy.
public enum CoordinateTransforms {
    /// The caller supplies the actual transform coverage. A bounding rectangle is not a country boundary.
    public enum Region: Sendable { case domestic, overseas }

    /// Overseas coordinates remain WGS-84. Unsupported target systems fail instead of relabeling a point.
    public static func convert(_ point: GeoPoint, to target: CoordinateSystem, region: Region) throws -> GeoPoint {
        if point.coordinateSystem == target { return point }
        guard region == .domestic else { throw LocationProblem("coordinateSystemUnavailable", stage: "coordinateAlgorithm") }
        let input = Pair(x: point.longitude, y: point.latitude)
        let gcj: Pair
        switch point.coordinateSystem {
        case .wgs84: gcj = shifted(input)
        case .gcj02: gcj = input
        case .bd09ll: gcj = try invert(input, initial: Pair(x: input.x - 0.0065, y: input.y - 0.006), forward: baidu)
        }
        let result: Pair
        switch target {
        case .wgs84: result = try invert(gcj, initial: gcj, forward: shifted)
        case .gcj02: result = gcj
        case .bd09ll: result = baidu(gcj)
        }
        return try GeoPoint(latitude: result.y, longitude: result.x, coordinateSystem: target)
    }

    private struct Pair { let x, y: Double }
    private static let pi = Double.pi

    private static func invert(_ target: Pair, initial: Pair, forward: (Pair) -> Pair) throws -> Pair {
        var result = initial
        for _ in 0..<32 {
            let value = forward(result)
            let dx = value.x - target.x, dy = value.y - target.y
            guard dx.isFinite, dy.isFinite else { break }
            if max(abs(dx), abs(dy)) <= 1e-11 { return result }
            result = Pair(x: result.x - dx, y: result.y - dy)
        }
        throw LocationProblem("conversionDidNotConverge", stage: "coordinateAlgorithm")
    }

    private static func shifted(_ point: Pair) -> Pair {
        let x = point.x - 105, y = point.y - 35
        var lat = -100 + 2*x + 3*y + 0.2*y*y + 0.1*x*y + 0.2*sqrt(abs(x))
        var lon = 300 + x + 2*y + 0.1*x*x + 0.1*x*y + 0.1*sqrt(abs(x))
        let common = (20*sin(6*x*pi) + 20*sin(2*x*pi))*2/3
        lat += common + (20*sin(y*pi) + 40*sin(y/3*pi))*2/3 + (160*sin(y/12*pi) + 320*sin(y*pi/30))*2/3
        lon += common + (20*sin(x*pi) + 40*sin(x/3*pi))*2/3 + (150*sin(x/12*pi) + 300*sin(x/30*pi))*2/3
        let rad = point.y*pi/180
        let magic = 1 - 0.00669342162296594323*pow(sin(rad), 2)
        lat = lat*180/((6378245*(1 - 0.00669342162296594323))/(magic*sqrt(magic))*pi)
        lon = lon*180/(6378245/sqrt(magic)*cos(rad)*pi)
        return Pair(x: point.x + lon, y: point.y + lat)
    }

    private static func baidu(_ point: Pair) -> Pair {
        let xpi = pi*3000/180
        let radius = hypot(point.x, point.y) + 0.00002*sin(point.y*xpi)
        let angle = atan2(point.y, point.x) + 0.000003*cos(point.x*xpi)
        return Pair(x: radius*cos(angle) + 0.0065, y: radius*sin(angle) + 0.006)
    }
}
