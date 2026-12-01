import XCTest
import BMKLocationKit
import BaiduLocationDriver
@testable import PuntiviaLocation

final class LocationOperationsTests: XCTestCase {
    func testBackgroundChangeReachesAcquisitionAndRestoresForegroundDelivery() {
        let driver = PVLocationDriver()
        let manager = BackgroundLocationFixture()
        driver.setValue(manager, forKey: "manager")
        driver.setValue(true, forKey: "continuous")
        XCTAssertTrue(driver.enableBackground(true))
        XCTAssertTrue(manager.running)
        XCTAssertTrue(manager.deliversInBackground, "The setter alone does not enable background delivery")
        XCTAssertTrue(driver.enableBackground(false))
        XCTAssertTrue(manager.running, "Closing background delivery preserves the owning watch")
        XCTAssertFalse(manager.deliversInBackground)
    }
    func testBackgroundChangeCannotTurnASingleRequestIntoAWatch() {
        let driver = PVLocationDriver()
        let manager = BackgroundLocationFixture()
        driver.setValue(manager, forKey: "manager")
        XCTAssertFalse(driver.enableBackground(true))
        XCTAssertFalse(manager.allowsBackgroundLocationUpdates)
        XCTAssertFalse(PVLocationDriver().enableBackground(true))
    }
    func testFenceSnapshotKeepsGeometryAndIdentity() throws {
        let region = try XCTUnwrap(BMKGeoFenceCircleRegion(customID: "request", identityID: "fence",
            center: .init(latitude: 39.9, longitude: 116.4), radius: 125, coor: .GCJ02))
        region.fenceStatus = .inside
        region.lastEventTime = 1234
        let copy = try XCTUnwrap(PVFenceDriver.snapshot(region) as? BMKGeoFenceCircleRegion)
        XCTAssertEqual(copy.radius, 125)
        XCTAssertEqual(copy.center.latitude, region.center.latitude)
        XCTAssertEqual(copy.center.longitude, region.center.longitude)
        XCTAssertEqual(copy.coordinateType, .GCJ02)
        XCTAssertEqual(copy.customID, "request")
        XCTAssertEqual(copy.identifier, "fence")
        region.fenceStatus = .outside
        region.lastEventTime = 2345
        XCTAssertEqual(copy.fenceStatus, .inside)
        XCTAssertEqual(copy.lastEventTime, 1234)
    }
    func testPolygonSnapshotOwnsItsCoordinates() throws {
        var points = [CLLocationCoordinate2D(latitude: 39.9, longitude: 116.4),
                      CLLocationCoordinate2D(latitude: 39.91, longitude: 116.4),
                      CLLocationCoordinate2D(latitude: 39.9, longitude: 116.41)]
        let region = try XCTUnwrap(BMKGeoFencePolygonRegion(customID: "request", identityID: "fence",
            coor: &points, count: points.count, coor: .BMK09LL))
        let copy = try XCTUnwrap(PVFenceDriver.snapshot(region) as? BMKGeoFencePolygonRegion)
        XCTAssertEqual(copy.count, 3)
        XCTAssertEqual(copy.coordinateType, .BMK09LL)
        for index in points.indices {
            XCTAssertEqual(copy.coordinates[index].latitude, points[index].latitude)
            XCTAssertEqual(copy.coordinates[index].longitude, points[index].longitude)
        }
        region.coordinates[0] = .init(latitude: 0, longitude: 0)
        XCTAssertEqual(copy.coordinates[0].latitude, points[0].latitude)
    }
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
    func testNativeSupplementRetainsStructuredValuesAndMeasuredZero() {
        let value = LocationSupplement(["locationID": "fixture", "nativeExtras": ["nested": ["values": [0, 3]], "flag": true],
                                        "providerFields": ["accuracyAuthorization": "0", "coordinateType": "1"]])
        XCTAssertEqual(value.locationID, "fixture")
        XCTAssertEqual(value.nativeExtras?["flag"] as? Bool, true)
        XCTAssertEqual((value.nativeExtras?["nested"] as? [String: [Int]])?["values"], [0, 3])
        XCTAssertEqual(value.providerFields["accuracyAuthorization"], "0")
        XCTAssertNil(LocationSupplement().nativeExtras)
    }
}

// Models the documented BMK constraint: the property reads back immediately,
// but its effect is captured only when acquisition starts.
@objcMembers private final class BackgroundLocationFixture: NSObject {
    var allowsBackgroundLocationUpdates = false
    private(set) var running = true
    private(set) var deliversInBackground = false
    func stopUpdatingLocation() { running = false }
    func startUpdatingLocation() {
        deliversInBackground = allowsBackgroundLocationUpdates
        running = true
    }
}
