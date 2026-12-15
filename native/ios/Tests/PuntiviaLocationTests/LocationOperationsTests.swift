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
        let expectedLatitude = points[0].latitude
        let copy = try points.withUnsafeMutableBufferPointer { buffer -> BMKGeoFencePolygonRegion in
            let region = try XCTUnwrap(BMKGeoFencePolygonRegion(customID: "request", identityID: "fence",
                coor: buffer.baseAddress!, count: buffer.count, coor: .BMK09LL))
            let copy = try XCTUnwrap(PVFenceDriver.snapshot(region) as? BMKGeoFencePolygonRegion)
            region.coordinates[0] = .init(latitude: 0, longitude: 0)
            return copy
        }
        XCTAssertEqual(copy.count, 3)
        XCTAssertEqual(copy.coordinateType, .BMK09LL)
        points.removeAll()
        XCTAssertEqual(copy.coordinates[0].latitude, expectedLatitude, "The expected value must not alias the SDK input")
        let second = try XCTUnwrap(PVFenceDriver.snapshot(copy) as? BMKGeoFencePolygonRegion)
        copy.coordinates[0] = .init(latitude: 1, longitude: 1)
        XCTAssertEqual(second.coordinates[0].latitude, expectedLatitude)
    }
    @MainActor func testFenceManagerRefusalLeavesDriverInactive() {
        // No credentials, permission prompts or registration. Reproduce BMK 2.1.4 refusing its initializer.
        PVLocationDriver.setConsent(false)
        let driver = PVFenceDriver { _, _, _, _, _, _, _ in XCTFail("A refused manager cannot send events") }
        XCTAssertNil(driver.value(forKey: "manager"))
        XCTAssertFalse(driver.open())
        XCTAssertNil(driver.value(forKey: "manager"))
        driver.close()
        XCTAssertFalse(driver.open(), "A closed driver must not recreate a manager")
    }

    func testRegisteredPolygonRetainsInputAndDetachedSnapshotSurvivesRemoval() throws {
        let driver = PVFenceDriver { _, _, _, _, _, _, _ in }
        let manager = PolygonFenceFixture()
        driver.setValue(manager, forKey: "manager")
        var points = [CLLocationCoordinate2D(latitude: 31.3, longitude: 120.6),
                      CLLocationCoordinate2D(latitude: 31.4, longitude: 120.6),
                      CLLocationCoordinate2D(latitude: 31.3, longitude: 120.7)]
        driver.polygon(points, count: points.count, system: "gcj02", request: "request")
        points[0] = .init(latitude: 0, longitude: 0)
        points.removeAll()
        let registered = try XCTUnwrap(manager.region)
        XCTAssertEqual(registered.coordinates[0].latitude, 31.3)
        let copy = try XCTUnwrap(driver.regions().first?["nativeRegion"] as? BMKGeoFencePolygonRegion)
        driver.removeRequest("request")
        driver.close()
        registered.coordinates[0] = .init(latitude: 1, longitude: 1)
        XCTAssertEqual(copy.coordinates[0].latitude, 31.3)
        XCTAssertEqual(copy.coordinates[2].longitude, 120.7)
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

@objcMembers private final class PolygonFenceFixture: NSObject {
    var region: BMKGeoFencePolygonRegion?
    var delegate: AnyObject?
    @objc(addPolygonRegionForMonitoringWithCoordinates:count:coorType:customID:)
    func add(_ points: UnsafeMutablePointer<CLLocationCoordinate2D>, count: Int, type: BMKLocationCoordinateType, customID: String) {
        region = BMKGeoFencePolygonRegion(customID: customID, identityID: "fence", coor: points, count: count, coor: type)
    }
    @objc(geoFenceRegionsWithCustomID:) func regions(_ request: String?) -> [BMKGeoFenceRegion] { region.map { [$0] } ?? [] }
    @objc(removeGeoFenceRegionsWithCustomID:) func remove(_ request: String?) { region = nil }
    func removeAllGeoFenceRegions() { region = nil }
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
