import XCTest
@testable import PuntiviaLocation

final class LocationOperationsTests: XCTestCase {
    @MainActor func testCoverageAndProjectedCoordinatesUseNativeUnits() throws {
        let runtime = try PuntiviaLocation.configure()
        runtime.setConsent(true)
        defer { runtime.setConsent(false) }
        let beijing = try GeoPoint(latitude: 39.90882, longitude: 116.39747, coordinateSystem: .gcj02)
        let tokyo = try GeoPoint(latitude: 35.68124, longitude: 139.76712, coordinateSystem: .wgs84)
        XCTAssertTrue(try runtime.operations.covers(beijing))
        XCTAssertFalse(try runtime.operations.covers(tokyo))
        let bd = try runtime.operations.convert(beijing, to: .bd09ll)
        XCTAssertEqual(bd.latitude, 39.91510, accuracy: 0.001)
        XCTAssertEqual(bd.longitude, 116.40390, accuracy: 0.001)
        let projected = try runtime.operations.project(bd)
        XCTAssertGreaterThan(projected.easting, 10_000_000)
        XCTAssertGreaterThan(projected.northing, 4_000_000)
        let restored = try runtime.operations.unproject(projected)
        XCTAssertLessThan(try bd.distance(to: restored), 2)
        XCTAssertThrowsError(try runtime.operations.convert(bd, to: .gcj02))
        runtime.setConsent(false)
        XCTAssertThrowsError(try runtime.operations.project(beijing))
    }
    func testOptionalPlaceDataKeepsProviderIdentityAndMissingValues() throws {
        let empty = LocationSupplement()
        XCTAssertTrue(empty.address.isEmpty && empty.places.isEmpty)
        let extra = LocationSupplement(["attachedPlaces": [["id": "sample", "reliability": 0.0]], "regionFields": ["name": "area"]])
        XCTAssertEqual(extra.places.first?.id, "sample")
        XCTAssertNil(extra.places.first?.name)
        XCTAssertEqual(extra.places.first?.reliability, 0)
        XCTAssertEqual(extra.region["name"], "area")
    }
}
