import XCTest
@testable import PuntiviaLocation

final class LocationSettingsTests: XCTestCase {
    func testProfilesPreserveProviderDefaultsAndIndependentKinds() throws {
        let initial = BaiduLocationSettings.initial
        XCTAssertEqual(initial.arguments(single: true)["desiredAccuracy"], "best")
        XCTAssertEqual(initial.arguments(single: false)["desiredAccuracy"], "navigation")
        XCTAssertEqual(initial.arguments(single: false)["distanceFilter"], "5")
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
