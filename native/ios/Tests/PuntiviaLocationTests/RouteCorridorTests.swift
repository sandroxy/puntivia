import XCTest
import PuntiviaLocation

final class RouteCorridorTests: XCTestCase {
    private func point(_ lat: Double, _ lon: Double) throws -> GeoPoint {
        try GeoPoint(latitude: lat, longitude: lon, coordinateSystem: .wgs84)
    }
    private func path() throws -> RoutePath { try RoutePath([point(0, -1), point(0, 1)]) }
    private func corridor() throws -> RouteCorridor {
        try RouteCorridor(path: path(), enterMeters: 10, exitMeters: 20, margin: .reportedAccuracy, maxGapMs: 3000)
    }
    private func fix(_ ms: Int64?, _ lat: Double, _ accuracy: Double?, start: Bool = false) throws -> TrackAnalysis.Sample {
        try TrackAnalysis.Sample(coordinate: point(lat, 0), sampledAtMs: ms, accuracyMeters: accuracy, startsSegment: start)
    }

    func testCrossingsRequireTwoFirmSidesAndDoNotRepeat() throws {
        var channel = try corridor()
        let initial = try channel.observe(fix(0, 0.001, 5))
        XCTAssertEqual(initial.lastConfirmed, .outside)
        XCTAssertNil(initial.crossing)
        XCTAssertEqual(try channel.observe(fix(100, 0.00013, 0)).evidence, .unresolved)
        XCTAssertEqual(try channel.observe(fix(200, 0, 10)).crossing, .entered)
        XCTAssertNil(try channel.observe(fix(300, 0, 0)).crossing)
        let uncertain = try channel.observe(fix(400, 0.00021, 6))
        XCTAssertEqual(uncertain.evidence, .unresolved)
        XCTAssertEqual(uncertain.lastConfirmed, .inside)
        XCTAssertEqual(uncertain.lastConfirmedAtMs, 300)
        XCTAssertEqual(try channel.observe(fix(500, 0.001, 1)).crossing, .exited)
    }

    func testMissingAccuracyDoesNotBecomeZeroOrRenewContinuity() throws {
        var channel = try corridor()
        _ = try channel.observe(fix(1000, 0, 0))
        let missing = try channel.observe(fix(3500, 0.001, nil))
        XCTAssertEqual(missing.evidence, .accuracyUnknown)
        XCTAssertEqual(try XCTUnwrap(missing.offsetMeters), 111.195, accuracy: 0.001)
        XCTAssertEqual(missing.lastConfirmedAtMs, 1000)
        let resumed = try channel.observe(fix(4001, 0.001, 0))
        XCTAssertTrue(resumed.exceededGap)
        XCTAssertNil(resumed.crossing)
        XCTAssertEqual(try channel.observe(fix(7001, 0, 0)).crossing, .entered)
    }

    func testStaleFixesAndSessionBoundariesCannotCreateCrossings() throws {
        var channel = try corridor()
        _ = try channel.observe(fix(100, 0, 0))
        XCTAssertEqual(try channel.observe(fix(100, 0.01, 0)).evidence, .repeatedTime)
        XCTAssertEqual(try channel.observe(fix(99, 0.01, 0)).evidence, .outOfOrder)
        XCTAssertEqual(try channel.observe(fix(101, 0.01, 0)).crossing, .exited)
        XCTAssertNil(try channel.observe(fix(nil, 0, 0)).lastConfirmed)
        XCTAssertNil(try channel.observe(fix(102, 0, 0)).crossing)
        let fresh = try channel.observe(fix(1, 0.01, 0, start: true))
        XCTAssertNil(fresh.crossing)
        XCTAssertEqual(fresh.lastConfirmed, .outside)
        channel.reset()
        XCTAssertNil(try channel.observe(fix(0, 0, 0)).crossing)
    }

    func testExactEdgesEndpointsAndPolesAreMeasuredOnTheFinitePath() throws {
        let route = try path()
        XCTAssertEqual(try route.offsetMeters(point(0, 2)), 111195.08, accuracy: 0.01)
        XCTAssertEqual(try route.offsetMeters(point(90, 0)), .pi * 6371008.8 / 2, accuracy: 1e-6)
        let back = try RoutePath([point(0, 179), point(0, -179), point(0, 179)])
        XCTAssertEqual(try back.offsetMeters(point(0, 180)), 0)
        var line = try RouteCorridor(path: route, enterMeters: 0, exitMeters: 0, margin: .coordinateOnly, maxGapMs: nil)
        XCTAssertEqual(try line.observe(fix(0, 0, nil)).evidence, .inside)
        XCTAssertEqual(try line.observe(fix(.max, 0.001, nil)).crossing, .exited)
    }

    func testInvalidPolicyAndWrongSystemNeverChangeState() throws {
        let route = try path()
        for width in [-1.0, 21, .nan, .infinity] {
            XCTAssertThrowsError(try RouteCorridor(path: route, enterMeters: width, exitMeters: 20,
                                                    margin: .coordinateOnly, maxGapMs: nil))
        }
        XCTAssertThrowsError(try RouteCorridor(path: route, enterMeters: 0, exitMeters: 1,
                                                margin: .coordinateOnly, maxGapMs: 0))
        var channel = try corridor()
        _ = try channel.observe(fix(0, 0, 0))
        let wrong = try GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .bd09ll)
        XCTAssertThrowsError(try channel.observe(TrackAnalysis.Sample(coordinate: wrong, sampledAtMs: 1, startsSegment: true)))
        XCTAssertEqual(try channel.observe(fix(1, 0.001, 0)).crossing, .exited)
    }
}
