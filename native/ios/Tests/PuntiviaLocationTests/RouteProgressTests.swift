import XCTest
import PuntiviaLocation

final class RouteProgressTests: XCTestCase {
    private func p(_ x: Double, _ y: Double = 0) throws -> GeoPoint {
        try GeoPoint(latitude: y, longitude: x, coordinateSystem: .wgs84)
    }
    func testOnlyConsecutiveConnectedStepsContributeGeometry() throws {
        let a = try p(0), b = try p(1), c = try p(2)
        let sections = try RoutePath.sections([[a,a,b],[b,c],[],[c,b],[b],[b,a],[c,b]])
        XCTAssertEqual(sections.map(\.stepIndices), [[0,1],[3],[5],[6]])
        XCTAssertEqual(sections[0].path.lengthMeters, try a.distance(to: c), accuracy: 0.0001)
        XCTAssertTrue(try RoutePath.sections([[a],[b,b]]).isEmpty)
        XCTAssertThrowsError(try RoutePath.sections([[a],[GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .gcj02)]]))
    }
    func testResolvesOnlyReachableCrossingAndRetainsTheAlternatives() throws {
        let path = try RoutePath([p(-1),p(1),p(0,1),p(0,-1)])
        var progress = try RouteProgress(path: path, maxOffsetMeters: 2, ambiguityMeters: 1,
                                         maxSpeedMetersPerSecond: 15, maxGapMs: 2500)
        func fix(_ ms: Int64?, _ x: Double) throws -> TrackAnalysis.Sample {
            try TrackAnalysis.Sample(coordinate: p(x), sampledAtMs: ms)
        }
        XCTAssertEqual(try progress.observe(fix(0,0)).evidence, .ambiguous)
        XCTAssertEqual(try progress.observe(fix(1000,-0.0001)).evidence, .unique)
        XCTAssertEqual(try progress.observe(fix(1000,1)).evidence, .repeatedTime)
        XCTAssertEqual(try progress.observe(fix(1,1)).evidence, .outOfOrder)
        let cross = try progress.observe(fix(2000,0))
        XCTAssertEqual(cross.evidence, .continuous)
        XCTAssertEqual(cross.selected?.segmentIndex, 0)
        XCTAssertEqual(cross.candidates.count, 2)
        XCTAssertEqual(try progress.observe(fix(2010,1)).evidence, .unreachable)
        XCTAssertEqual(try progress.observe(fix(3000,-0.0001)).evidence, .continuous)
        XCTAssertEqual(try progress.observe(fix(6000,0)).evidence, .ambiguous)
        XCTAssertEqual(try progress.observe(fix(nil,0)).evidence, .untimed)
        XCTAssertEqual(try progress.observe(.init(coordinate: p(-0.1), sampledAtMs: 0, startsSegment: true)).evidence, .unique)
        XCTAssertEqual(try progress.observe(.init(coordinate: p(-70,2), sampledAtMs: 1)).evidence, .outside)
        XCTAssertThrowsError(try RouteProgress(path: path, maxOffsetMeters: 2, ambiguityMeters: 1,
                                                maxSpeedMetersPerSecond: .nan, maxGapMs: 100))
    }
}
