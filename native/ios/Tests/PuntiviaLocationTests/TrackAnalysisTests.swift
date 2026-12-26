import XCTest
import PuntiviaLocation

final class TrackAnalysisTests: XCTestCase {
    private typealias Sample = TrackAnalysis.Sample
    private func fix(_ ms: Int64?, _ lon: Double, lat: Double = 0, accuracy: Double? = 1,
                     start: Bool = false) throws -> Sample {
        try Sample(coordinate: GeoPoint(latitude: lat, longitude: lon, coordinateSystem: .wgs84),
                   sampledAtMs: ms, accuracyMeters: accuracy, startsSegment: start)
    }

    func testMissingDataAndStationaryZero() throws {
        let track = try TrackAnalysis([fix(nil,1), fix(50,2), fix(50,3), fix(25,4), fix(100,2)])
        XCTAssertEqual(track.decisions, [.untimed,.start,.repeatedTime,.outOfOrder,.continued])
        XCTAssertEqual(track.segments, [[0],[1,4]])
        XCTAssertEqual(track.distanceMeters, 0)
        XCTAssertEqual(track.durationMs, 50)
        XCTAssertNil(try TrackAnalysis([fix(0,0)]).distanceMeters)
        XCTAssertNil(try TrackAnalysis([]).durationMs)
    }

    func testOnlyAnIsolatedSpikeIsSuppressed() throws {
        let samples = try [fix(0,0), fix(1000,1), fix(2000,0.0001), fix(3000,1), fix(4000,1)]
        let original = try TrackAnalysis(samples)
        XCTAssertEqual(original.segments, [[0,1,2,3,4]])
        let result = try TrackAnalysis(samples, policy: .init(maxGapMs: 2000, maxSpeedMetersPerSecond: 10))
        XCTAssertEqual(result.decisions, [.start,.isolatedSpike,.continued,.speedBreak,.continued])
        XCTAssertEqual(result.segments, [[0,2],[3,4]])
        XCTAssertEqual(result.samples[1].coordinate.longitude, 1)
        XCTAssertEqual(try XCTUnwrap(result.distanceMeters), 11.1195, accuracy: 0.001)
        XCTAssertEqual(result.durationMs, 3000)
        let gap = try TrackAnalysis(samples, policy: .init(maxGapMs: 1000, maxSpeedMetersPerSecond: 10))
        XCTAssertEqual(gap.decisions[1], .speedBreak)
    }

    func testGapsAndAccuracyNeverConnectSections() throws {
        let result = try TrackAnalysis([fix(0,0), fix(1001,1), fix(1100,2,accuracy:nil),
            fix(1200,3,accuracy:8), fix(1300,4,accuracy:7), fix(10,5,start:true), fix(nil,6)],
            policy: .init(maxGapMs:1000, maxAccuracyMeters:7))
        XCTAssertEqual(result.decisions, [.start,.gap,.accuracyUnknown,.poorAccuracy,.start,.start,.untimed])
        XCTAssertEqual(result.segments, [[0],[1],[4],[5],[6]])
        XCTAssertNil(result.distanceMeters)
    }

    func testSimplificationRetainsTurnsReturnsAndOriginalDistance() throws {
        let result = try TrackAnalysis([fix(0,179.9),fix(1,180),fix(2,-179.9),fix(3,179.9),
                                        fix(4,0,start:true),fix(5,0.1,lat:0.1),fix(6,0.2)])
        let distance = result.distanceMeters
        XCTAssertEqual(try result.simplified(toleranceMeters: 0), result.segments)
        XCTAssertEqual(try result.simplified(toleranceMeters: 2), [[0,2,3],[4,5,6]])
        XCTAssertEqual(result.distanceMeters, distance)
        XCTAssertThrowsError(try result.simplified(toleranceMeters: .nan))
    }

    func testLongStraightRun() throws {
        let track = try TrackAnalysis((0..<10001).map { try fix(Int64($0),Double($0)/100000) })
        XCTAssertEqual(try track.simplified(toleranceMeters: 1), [[0,10000]])
        XCTAssertEqual(try XCTUnwrap(track.distanceMeters), 11119.508, accuracy: 0.001)
    }

    func testRejectsInvalidInputsAndDurationOverflow() throws {
        let gcj = try Sample(coordinate: GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .gcj02), sampledAtMs: 5)
        XCTAssertThrowsError(try TrackAnalysis([fix(0,0),gcj]))
        XCTAssertThrowsError(try TrackAnalysis.Policy(maxSpeedMetersPerSecond: .infinity))
        XCTAssertThrowsError(try TrackAnalysis.Policy(maxGapMs: 0))
        XCTAssertThrowsError(try fix(0,0,accuracy:-1))
        XCTAssertThrowsError(try TrackAnalysis([fix(0,0),fix(.max,0),fix(0,0,start:true),fix(1,0)]))
    }

    func testDisplayPreservesPartialRetracingAndRespectsTolerance() throws {
        let trace = try TrackAnalysis([fix(0, 0), fix(1, 0.0006), fix(2, 0.0004), fix(3, 0.001)])
        XCTAssertEqual(try trace.simplified(toleranceMeters: 2), [[0,1,2,3]])
        XCTAssertEqual(try trace.simplified(toleranceMeters: 25), [[0,3]])
        XCTAssertEqual(try XCTUnwrap(trace.distanceMeters), 155.673, accuracy: 0.001)
    }

    func testCannotReplaceAnObservedIntercontinentalPathWithAnAmbiguousArc() throws {
        let trace = try TrackAnalysis([fix(0, 0), fix(1, 90), fix(2, 180)])
        XCTAssertEqual(try trace.simplified(toleranceMeters: 10), [[0,1,2]])
    }

    func testGeometryOnlyQueriesAreReversibleAndKeepIndices() throws {
        let points = try [0.0,0.0006,0.0004,0.0004,0.001].map { try fix(nil,$0).coordinate }
        let line = try TrackSimplifier(points)
        XCTAssertEqual(try line.indices(toleranceMeters:25),[0,4])
        XCTAssertEqual(try line.indices(toleranceMeters:2),[0,1,2,4])
        XCTAssertEqual(try line.indices(toleranceMeters:25),[0,4])
        XCTAssertEqual(try line.indices(toleranceMeters:0),[0,1,2,3,4])
        XCTAssertThrowsError(try line.indices(toleranceMeters:-1))
        XCTAssertThrowsError(try TrackSimplifier([points[0],GeoPoint(latitude:0,longitude:1,coordinateSystem:.gcj02)]))
        XCTAssertTrue(try TrackSimplifier([]).indices(toleranceMeters:2).isEmpty)
    }
}
