@testable import PuntiviaInspector
import PuntiviaLocation
import XCTest

@MainActor final class InspectorLocationConfigurationTests: XCTestCase {
    func testSharedValuesAndAddressIntentMatchForInitialSDKDefaultsAndOverrides() throws {
        for shared in [BaiduLocationSettings.initial, .vendorDefaults,
                       try .initial.with(.desiredAccuracy, "10").with(.continuousAddress, "true"),
                       BaiduLocationSettings.initial.followingSDK(.continuousAddress)] {
            let once = try InspectorConfigurationEditor.settings(shared, single: true).preview(single: true)
            let watch = try InspectorConfigurationEditor.settings(shared, single: false).preview(single: false)
            for key in BaiduLocationSettings.Option.allCases where key.applies(single: true) && key.applies(single: false) {
                XCTAssertEqual(once[key.rawValue], watch[key.rawValue], key.rawValue)
            }
            XCTAssertEqual(once["singleAddress"], watch["continuousAddress"])
        }
    }

    func testExclusiveValuesStayAvailableWithoutADuplicateAddressControl() throws {
        let shared = try BaiduLocationSettings.initial.with(.locationTimeout, "7").with(.distanceFilter, "12").with(.singleNetwork, "true")
        let preview = InspectorConfigurationEditor.preview(shared)
        XCTAssertEqual(preview["locationTimeout"], "7")
        XCTAssertEqual(preview["distanceFilter"], "12")
        XCTAssertEqual(preview["singleNetwork"], "true")
        XCTAssertNil(preview["singleAddress"])
        let once = try InspectorConfigurationEditor.settings(shared, single: true).recordedArguments(single: true)
        let watch = try InspectorConfigurationEditor.settings(shared, single: false).recordedArguments(single: false)
        XCTAssertEqual(once["locationTimeout"], "7")
        XCTAssertNil(watch["locationTimeout"])
        XCTAssertEqual(watch["distanceFilter"], "12")
        XCTAssertNil(once["distanceFilter"])
        XCTAssertFalse(shared.overrides(.singleAddress))
        XCTAssertEqual(InspectorConfigurationEditor.preview(.vendorDefaults)["singleNetwork"], "false")
    }
}
