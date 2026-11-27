import XCTest
@testable import PuntiviaLocation

final class LocationSettingsTests: XCTestCase {
    func testProfilesPreserveProviderDefaultsAndIndependentKinds() throws {
        let initial = BaiduLocationSettings.initial
        XCTAssertNil(initial.arguments(single: true)["desiredAccuracy"])
        XCTAssertNil(initial.arguments(single: false)["desiredAccuracy"])
        XCTAssertNil(initial.arguments(single: false)["distanceFilter"])
        let displacement = try initial.with(.distanceFilter, "5")
        XCTAssertNil(displacement.arguments(single: true)["distanceFilter"])
        XCTAssertEqual(displacement.arguments(single: false)["distanceFilter"], "5")
        XCTAssertNil(try displacement.with(.distanceFilter, nil).arguments(single: false)["distanceFilter"])
        XCTAssertNil(initial.followingSDK(.activityType).arguments(single: false)["activityType"])
        XCTAssertEqual(initial.preview(single: true)["distanceFilter"], "—")
        XCTAssertTrue(BaiduLocationSettings.vendorDefaults.arguments(single: false).isEmpty)
        let changed = try initial.with(.locationTimeout, "8")
        XCTAssertNil(initial.arguments(single: true)["locationTimeout"])
        XCTAssertEqual(changed.arguments(single: true)["locationTimeout"], "8")
        XCTAssertNil(try changed.with(.locationTimeout, nil).arguments(single: true)["locationTimeout"])
        XCTAssertThrowsError(try initial.with(.locationTimeout, "1"))
        XCTAssertThrowsError(try initial.with(.distanceFilter, "-0.5"))
        XCTAssertThrowsError(try initial.with(.desiredAccuracy, "nan"))
        XCTAssertEqual(try initial.with(.userID, "example").preview(single: true)["userID"], "•••")
    }
}
