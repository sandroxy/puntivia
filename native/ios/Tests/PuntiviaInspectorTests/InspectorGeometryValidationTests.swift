@testable import PuntiviaInspector
import PuntiviaLocation
import XCTest

final class InspectorGeometryValidationTests: XCTestCase {
    private func points(_ xy: [Double]) throws -> [GeoPoint] {
        try stride(from: 0, to: xy.count, by: 2).map {
            try GeoPoint(latitude: xy[$0 + 1], longitude: xy[$0], coordinateSystem: .gcj02)
        }
    }

    func testOrderedConcaveBoundaryIsValidInEitherDirection() throws {
        let boundary = try points([0,0, 4,0, 4,4, 0,4, 2,2])
        XCTAssertTrue(InspectorGeometryValidation.valid(boundary, polygon: true))
        XCTAssertEqual(boundary[4].longitude, 2)
        XCTAssertTrue(InspectorGeometryValidation.valid(Array(boundary.reversed()), polygon: true))
        XCTAssertTrue(InspectorGeometryValidation.valid(try points([0,0, 2,0, 4,0, 4,4, 0,4]), polygon: true))
    }

    func testRejectsDegenerateCrossingAndTouchingBoundariesWithoutRepairingThem() throws {
        let cases: [[Double]] = [[], [0,0], [0,0, 1,1], [0,0, 1,1, 2,2],
            [0,0, 4,4, 0,3, 4,0], [0,0, 4,0, 4,4, 2,0, 0,4],
            [0,0, 4,0, 4,0, 4,4, 0,4], [0,0, 4,0, 4,4, 0,4, 0,0]]
        for coordinates in cases {
            let boundary = try points(coordinates)
            XCTAssertFalse(InspectorGeometryValidation.valid(boundary, polygon: true))
            XCTAssertEqual(boundary.count, coordinates.count / 2)
        }
    }

    func testOpenLinesMayCrossAndBoundaryCanCrossTheDateline() throws {
        XCTAssertTrue(InspectorGeometryValidation.valid(try points([0,0, 4,4, 0,3, 4,0]), polygon: false))
        XCTAssertFalse(InspectorGeometryValidation.valid(try points([0,0, 0,0]), polygon: false))
        XCTAssertTrue(InspectorGeometryValidation.valid(try points([179,0, -179,0, -179,2, 179,2]), polygon: true))
        var mixed = try points([0,0, 1,1])
        mixed[1] = try GeoPoint(latitude: 1, longitude: 1, coordinateSystem: .wgs84)
        XCTAssertFalse(InspectorGeometryValidation.valid(mixed, polygon: false))
    }
}
