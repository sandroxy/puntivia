@testable import PuntiviaInspector
import PuntiviaLocation
import XCTest

@MainActor final class InspectorLocationConfigurationTests: XCTestCase {
    func testUnfinishedInputReturnsToThePreviousValidDraftWhenLeaving() {
        let editor = InspectorConfigurationEditor()
        editor.restorePreferred()
        editor.edit(.locationTimeout, "12")
        editor.typeInput(.locationTimeout, "1")
        editor.typeInput(.locationTimeout, "")
        XCTAssertEqual(editor.input(.locationTimeout), "")
        XCTAssertTrue(editor.invalid.contains(.locationTimeout))
        XCTAssertEqual(InspectorConfigurationEditor.preview(editor.draft)["locationTimeout"], "12")
        editor.finishInputs()
        XCTAssertEqual(editor.input(.locationTimeout), "12")
        XCTAssertTrue(editor.invalid.isEmpty)
        editor.deadline = "0.0001"
        editor.finishTiming()
        XCTAssertEqual(editor.deadline, "90")
        XCTAssertTrue(editor.timingValid)
        editor.restorePreferred()
        XCTAssertTrue(editor.invalid.isEmpty)
        XCTAssertTrue(editor.timingValid)
        XCTAssertEqual(InspectorConfigurationEditor.millis("1.25"), 1250)
        XCTAssertNil(InspectorConfigurationEditor.millis("1x"))
    }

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

    func testEquivalentNumericTextDoesNotCreateAValueChange() throws {
        let editor = InspectorConfigurationEditor()
        let active = try BaiduLocationSettings.initial.with(.locationTimeout, "12")
        editor.draft = active
        editor.typeInput(.locationTimeout, "12.0")
        editor.finishInputs()
        XCTAssertFalse(editor.changed(.locationTimeout, from: active))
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
