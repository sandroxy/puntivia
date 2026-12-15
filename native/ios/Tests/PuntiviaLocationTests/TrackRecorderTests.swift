import XCTest
import PuntiviaLocation

final class TrackRecorderTests: XCTestCase {
    private func fix(_ ms: Int64, _ lon: Double) throws -> TrackAnalysis.Sample {
        try .init(coordinate: GeoPoint(latitude: 0, longitude: lon, coordinateSystem: .wgs84),
                  sampledAtMs: ms, accuracyMeters: 1)
    }

    func testIncrementalSpikeAndImmutableSnapshots() throws {
        let policy = try TrackAnalysis.Policy(maxGapMs: 3000, maxAccuracyMeters: 5, maxSpeedMetersPerSecond: 10)
        var stream = try TrackRecorder(policy: policy, capacity: 5)
        try stream.append(fix(100,0))
        XCTAssertEqual(try stream.append(fix(1100,1)).decision, .speedBreak)
        let before = stream.snapshot()
        let next = try stream.append(fix(2100,0.0001))
        XCTAssertEqual(next.isolatedSpikeIndex, 1)
        XCTAssertEqual(try XCTUnwrap(next.edgeSpeedMetersPerSecond), 5.56, accuracy: 0.01)
        XCTAssertEqual(try stream.append(fix(2100,1)).decision, .repeatedTime)
        XCTAssertEqual(try stream.append(fix(2000,1)).decision, .outOfOrder)
        let after = stream.finish()
        XCTAssertEqual(before.segments, [[0],[1]])
        XCTAssertEqual(after.segments, [[0,2]])
        XCTAssertEqual(after.decisions[1], .isolatedSpike)
        XCTAssertEqual(after.decisions, try TrackAnalysis(after.samples, policy: policy).decisions)
        XCTAssertEqual(next.edgeSpeedMetersPerSecond, stream.averageSpeedMetersPerSecond)
    }

    func testNoBridgeAcrossPauseAndNoSilentEviction() throws {
        var stream = try TrackRecorder(policy: .init(), capacity: 3)
        try stream.append(fix(400,1))
        try stream.pause()
        XCTAssertThrowsError(try stream.append(fix(401,2)))
        try stream.resume()
        XCTAssertThrowsError(try stream.append(TrackAnalysis.Sample(
            coordinate: GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .gcj02), sampledAtMs: 1)))
        try stream.append(fix(1,11))
        try stream.append(fix(1001,11))
        XCTAssertThrowsError(try stream.append(fix(2001,12))) {
            XCTAssertEqual(($0 as? LocationProblem)?.code, "capacityReached")
        }
        XCTAssertEqual(stream.averageSpeedMetersPerSecond, 0)
        XCTAssertEqual(stream.durationMs, 1000)
        XCTAssertTrue(stream.finish().samples[1].startsSegment)
        XCTAssertThrowsError(try stream.resume())
        XCTAssertThrowsError(try stream.append(fix(100,1)))
    }

    func testPlaybackSeeksAcrossMeasuredSegments() throws {
        var stream = try TrackRecorder(policy: .init(), capacity: 4)
        try stream.append(fix(1000,179))
        try stream.append(fix(2000,-179))
        try stream.pause()
        try stream.resume()
        try stream.append(fix(9000,10))
        try stream.append(fix(9500,11))
        let player = try TrackPlayback(stream.finish())
        XCTAssertEqual(player.durationMs, 1500)
        let mid = try player.advance(fromMs: 0, elapsedMs: 250, rate: 2)
        XCTAssertTrue(mid.interpolated)
        XCTAssertEqual(abs(mid.coordinate.longitude), 180, accuracy: 0.0001)
        XCTAssertEqual(try player.frame(at: 1000).sampledAtMs, 9000)
        XCTAssertEqual(try player.frame(at: 1000).segmentIndex, 1)
        XCTAssertEqual(try player.advance(fromMs: 500, elapsedMs: .max, rate: 2).sampledAtMs, 9500)
        XCTAssertThrowsError(try player.frame(at: -1))
        XCTAssertThrowsError(try player.advance(fromMs: 0, elapsedMs: 10, rate: .nan))
        XCTAssertThrowsError(try TrackPlayback(TrackAnalysis([fix(1,1)])))
    }

    func testLongRecordingKeepsTimeAndDistance() throws {
        var stream = try TrackRecorder(policy: .init(), capacity: 10001)
        for i in 0...10000 { try stream.append(fix(Int64(i), Double(i) * 0.00001)) }
        let result = stream.finish()
        XCTAssertEqual(stream.sampleCount, 10001)
        XCTAssertEqual(try XCTUnwrap(result.distanceMeters), 11119.508, accuracy: 0.001)
        XCTAssertEqual(try TrackPlayback(result).frame(at: 5000).fromIndex, 5000)
    }
}
