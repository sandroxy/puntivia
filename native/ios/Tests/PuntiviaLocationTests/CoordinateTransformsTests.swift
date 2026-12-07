import XCTest
@testable import PuntiviaLocation

final class CoordinateTransformsTests: XCTestCase {
    func testAllDirectionsPreserveOriginalPointsWithoutRounding() throws {
        for longitude in stride(from: 100.0, through: 125, by: 0.5) {
            for latitude in stride(from: 20.0, through: 45, by: 0.5) {
                let original = try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: .wgs84)
                for source in CoordinateSystem.allCases {
                    let input = try CoordinateTransforms.convert(original, to: source, region: .domestic)
                    for target in CoordinateSystem.allCases {
                        let converted = try CoordinateTransforms.convert(input, to: target, region: .domestic)
                        let restored = try CoordinateTransforms.convert(converted, to: source, region: .domestic)
                        XCTAssertLessThan(try input.distance(to: restored), 0.001)
                    }
                }
                XCTAssertEqual(original.longitude, longitude)
                XCTAssertEqual(original.latitude, latitude)
            }
        }
    }
    func testOverseasDoesNotRelabelCoordinates() throws {
        for point in [try GeoPoint(latitude: 35.68124, longitude: 139.76712, coordinateSystem: .wgs84),
                      try GeoPoint(latitude: 21.0285, longitude: 105.8542, coordinateSystem: .wgs84)] {
            XCTAssertThrowsError(try CoordinateTransforms.convert(point, to: .bd09ll, region: .overseas)) {
                XCTAssertEqual(($0 as? LocationProblem)?.code, "coordinateSystemUnavailable")
            }
            XCTAssertEqual(try CoordinateTransforms.convert(point, to: .wgs84, region: .overseas).longitude, point.longitude)
        }
    }
    func testMercatorDomainAndRoundTrip() throws {
        for latitude in [-74.0, -60, -45, -30, -15, 0, 15, 30, 45, 60, 74] {
            let point = try GeoPoint(latitude: latitude, longitude: 121.48, coordinateSystem: .bd09ll)
            XCTAssertLessThan(try point.distance(to: BaiduMercator.unproject(BaiduMercator.project(point))), 0.2)
        }
        XCTAssertThrowsError(try BaiduMercator.project(GeoPoint(latitude: 80, longitude: 120, coordinateSystem: .bd09ll)))
        XCTAssertThrowsError(try BaiduMercator.project(GeoPoint(latitude: 30, longitude: 120, coordinateSystem: .gcj02)))
        let limit = try BaiduMercator.project(GeoPoint(latitude: 74, longitude: 120, coordinateSystem: .bd09ll))
        XCTAssertThrowsError(try BaiduMercator.unproject(BaiduMercator.Point(easting: limit.easting, northing: limit.northing + 1)))
    }
}
