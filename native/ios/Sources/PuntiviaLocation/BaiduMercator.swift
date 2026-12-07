import Foundation

/// Local BD-09LL / BD-09MC polynomial projection, distinct from EPSG:3857.
/// Coefficients adapted from gcoord; see native/THIRD_PARTY_NOTICES.md.
public enum BaiduMercator {
    public struct Point: Sendable {
        public let easting, northing: Double
        public init(easting: Double, northing: Double) throws {
            guard easting.isFinite, northing.isFinite else { throw LocationProblem("invalidCoordinate", stage: "projectionAlgorithm") }
            self.easting = easting; self.northing = northing
        }
    }
    /// Projection supports latitudes within ±74 degrees. Out-of-range input is never silently clamped.
    public static func project(_ point: GeoPoint) throws -> Point {
        guard point.coordinateSystem == .bd09ll else { throw LocationProblem("coordinateSystemMismatch", stage: "projectionAlgorithm") }
        guard abs(point.latitude) <= 74 else { throw LocationProblem("coordinateSystemUnavailable", stage: "projectionAlgorithm") }
        let index = [75.0, 60, 45, 30, 15, 0].firstIndex { abs(point.latitude) >= $0 }!
        let value = polynomial(point.longitude, point.latitude, forward[index])
        return try Point(easting: value.0, northing: value.1)
    }
    public static func unproject(_ point: Point) throws -> GeoPoint {
        // Validate metres before the approximate inverse, which can overshoot the latitude boundary.
        guard abs(point.northing) <= polynomial(0, 74, forward[1]).1 else {
            throw LocationProblem("coordinateSystemUnavailable", stage: "projectionAlgorithm")
        }
        let index = [12890594.86, 8362377.87, 5591021, 3481989.83, 1678043.12, 0].firstIndex { abs(point.northing) >= $0 }!
        var value = polynomial(point.easting, point.northing, inverse[index])
        for _ in 0..<32 {
            let projected = try forwardValue(value.0, value.1)
            let dx = projected.0 - point.easting, dy = projected.1 - point.northing
            if max(abs(dx), abs(dy)) < 1e-5 {
                return try GeoPoint(latitude: value.1, longitude: value.0, coordinateSystem: .bd09ll)
            }
            let derivative = try (forwardValue(value.0, value.1 + 1e-5).1 - forwardValue(value.0, value.1 - 1e-5).1)/2e-5
            guard derivative.isFinite, abs(derivative) > 1 else { break }
            value = (value.0 - dx/111320.702, value.1 - dy/derivative)
        }
        throw LocationProblem("conversionDidNotConverge", stage: "projectionAlgorithm")
    }
    private static func forwardValue(_ x: Double, _ y: Double) throws -> (Double, Double) {
        guard x.isFinite, y.isFinite,
              let index = [75.0, 60, 45, 30, 15, 0].firstIndex(where: { abs(y) >= $0 }) else {
            throw LocationProblem("conversionDidNotConverge", stage: "projectionAlgorithm")
        }
        return polynomial(x, y, forward[index])
    }
    private static func polynomial(_ x: Double, _ y: Double, _ f: [Double]) -> (Double, Double) {
        let scaled = abs(y)/f[9]
        var north = f[8]
        for i in stride(from: 7, through: 2, by: -1) { north = north*scaled + f[i] }
        return ((f[0] + f[1]*abs(x))*(x < 0 ? -1 : 1), north*(y < 0 ? -1 : 1))
    }
    private static let forward: [[Double]] = [[-0.0015702102444, 111320.7020616939, 1704480524535203, -10338987376042340, 26112667856603880, -35149669176653700, 26595700718403920, -10725012454188240, 1800819912950474, 82.5], [0.0008277824516172526, 111320.7020463578, 647795574.6671607, -4082003173.641316, 10774905663.51142, -15171875531.51559, 12053065338.62167, -5124939663.577472, 913311935.9512032, 67.5], [0.00337398766765, 111320.7020202162, 4481351.045890365, -23393751.19931662, 79682215.47186455, -115964993.2797253, 97236711.15602145, -43661946.33752821, 8477230.501135234, 52.5], [0.00220636496208, 111320.7020209128, 51751.86112841131, 3796837.749470245, 992013.7397791013, -1221952.21711287, 1340652.697009075, -620943.6990984312, 144416.9293806241, 37.5], [-0.0003441963504368392, 111320.7020576856, 278.2353980772752, 2485758.690035394, 6070.750963243378, 54821.18345352118, 9540.606633304236, -2710.55326746645, 1405.483844121726, 22.5], [-0.0003218135878613132, 111320.7020701615, 0.00369383431289, 823725.6402795718, 0.46104986909093, 2351.343141331292, 1.58060784298199, 8.77738589078284, 0.37238884252424, 7.45]]
    private static let inverse: [[Double]] = [[1.410526172116255e-08, 8.98305509648872e-06, -1.9939833816331, 200.9824383106796, -187.2403703815547, 91.6087516669843, -23.38765649603339, 2.57121317296198, -0.03801003308653, 17337981.2], [-7.435856389565537e-09, 8.983055097726239e-06, -0.78625201886289, 96.32687599759846, -1.85204757529826, -59.36935905485877, 47.40033549296737, -16.50741931063887, 2.28786674699375, 10260144.86], [-3.030883460898826e-08, 8.98305509983578e-06, 0.30071316287616, 59.74293618442277, 7.357984074871, -25.38371002664745, 13.45380521110908, -3.29883767235584, 0.32710905363475, 6856817.37], [-1.981981304930552e-08, 8.983055099779535e-06, 0.03278182852591, 40.31678527705744, 0.65659298677277, -4.44255534477492, 0.85341911805263, 0.12923347998204, -0.04625736007561, 4482777.06], [3.09191371068437e-09, 8.983055096812155e-06, 6.995724062e-05, 23.10934304144901, -0.00023663490511, -0.6321817810242, -0.00663494467273, 0.03430082397953, -0.00466043876332, 2555164.4], [2.890871144776878e-09, 8.983055095805407e-06, -3.068298e-08, 7.47137025468032, -3.53937994e-06, -0.02145144861037, -1.234426596e-05, 0.00010322952773, -3.23890364e-06, 826088.5]]
}
