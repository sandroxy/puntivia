import XCTest
import PuntiviaLocation

final class RoutePathTests: XCTestCase {
    private func point(_ latitude: Double, _ longitude: Double) throws -> GeoPoint {
        try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: .wgs84)
    }

    func testDateLineAndDistanceRoundTrip() throws {
        let path = try RoutePath([point(0, 179.99), point(0, -179.99)])
        XCTAssertEqual(path.lengthMeters, 2223.902, accuracy: 0.001)
        XCTAssertEqual(abs(try path.point(at: path.lengthMeters / 2).longitude), 180, accuracy: 1e-9)
        let fix = try point(0.001, 180)
        let match = try XCTUnwrap(path.matches(fix, maxOffsetMeters: 120, ambiguityMeters: 0).first)
        XCTAssertEqual(match.offsetMeters, 111.195, accuracy: 0.001)
        XCTAssertEqual(match.remainingMeters, match.progressMeters, accuracy: 1e-6)
        XCTAssertTrue(try path.matches(fix, maxOffsetMeters: 100, ambiguityMeters: 100).isEmpty)
        let polar = try RoutePath([point(85, -90), point(85, 90)])
        for i in 0...20 {
            let s = Double(i) / 20 * polar.lengthMeters
            let projected = try XCTUnwrap(polar.matches(polar.point(at: s), maxOffsetMeters: 0.001, ambiguityMeters: 0).first)
            XCTAssertEqual(projected.progressMeters, s, accuracy: 1e-5)
        }
    }

    func testReturnTripDuplicateAndCommonVertex() throws {
        let a = try point(30, 120), b = try point(30.01, 120)
        let path = try RoutePath([a, a, b, b, a])
        let both = try path.matches(point(30.005, 120), maxOffsetMeters: 0, ambiguityMeters: 0)
        XCTAssertEqual(both.map { $0.segmentIndex }, [1, 3])
        XCTAssertEqual(both.first?.progressMeters ?? -1, both.last?.remainingMeters ?? -2, accuracy: 1e-6)
        XCTAssertEqual(try path.matches(b, maxOffsetMeters: 0, ambiguityMeters: 0).map { $0.segmentIndex }, [1])
    }

    func testCrossingAndParallelCandidates() throws {
        let crossing = try RoutePath([point(-1,-1), point(1,1), point(1,-1), point(-1,1)])
        XCTAssertEqual(try crossing.matches(point(0,0), maxOffsetMeters: 0, ambiguityMeters: 0).count, 2)
        let path = try RoutePath([point(0,0), point(0,1), point(0.001,1), point(0.001,0)])
        let sample = try point(0.0006, 0.5)
        XCTAssertEqual(try path.matches(sample, maxOffsetMeters: 80, ambiguityMeters: 10).map { $0.segmentIndex }, [2])
        XCTAssertEqual(try path.matches(sample, maxOffsetMeters: 80, ambiguityMeters: 25).count, 2)
    }

    func testInvalidInput() throws {
        let a = try point(0, 0), b = try point(0, 1)
        let other = try GeoPoint(latitude: 0, longitude: 1, coordinateSystem: .gcj02)
        XCTAssertThrowsError(try RoutePath([a, a]))
        XCTAssertThrowsError(try RoutePath([a, point(0,180)]))
        XCTAssertThrowsError(try RoutePath([a, other]))
        let path = try RoutePath([a,b])
        XCTAssertThrowsError(try path.point(at: .nan))
        XCTAssertThrowsError(try path.point(at: path.lengthMeters + 1))
        XCTAssertThrowsError(try path.matches(other, maxOffsetMeters: 1, ambiguityMeters: 0))
        XCTAssertThrowsError(try path.matches(a, maxOffsetMeters: 1, ambiguityMeters: -1))
    }
}
