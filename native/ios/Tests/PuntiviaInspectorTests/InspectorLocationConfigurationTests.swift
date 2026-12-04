@testable import PuntiviaInspector
import PuntiviaLocation
import XCTest

@MainActor final class InspectorLocationConfigurationTests: XCTestCase {
    func testSheetConfirmationIsIsolatedAndCancellationPreservesEarlierDraft() {
        let page = InspectorConfigurationEditor(); page.restorePreferred()
        let sheet = page.workingCopy(); sheet.typeInput(.locationTimeout, "12")
        XCTAssertFalse(page.changed(.locationTimeout, from: .initial))
        XCTAssertTrue(sheet.confirmInputs()); page.accept(sheet)
        XCTAssertEqual(page.input(.locationTimeout), "12")
        let cancelled = page.workingCopy(); cancelled.edit(.locationTimeout, "20")
        XCTAssertEqual(page.input(.locationTimeout), "12")
        let invalid = page.workingCopy(); invalid.typeInput(.locationTimeout, "")
        XCTAssertFalse(invalid.confirmInputs()); XCTAssertEqual(page.input(.locationTimeout), "12")
        invalid.deadline = ""; XCTAssertFalse(invalid.timingValid); XCTAssertEqual(page.deadline, "90")
        XCTAssertEqual(InspectorConfigurationEditor.millis("1.25"), 1250)
        XCTAssertNil(InspectorConfigurationEditor.millis("1x"))
    }

    func testLaunchPreferencesAreWrittenOnlyByWholePageApply() {
        var coordinate = CoordinateSystem.gcj02, overseas = false
        let policy = InspectorMapHost(requestConsent: { _, reply in reply(true) }, changeConsent: { _ in },
            preferredSystem: { coordinate }, selectSystem: { coordinate = $0 }, consumeColdLaunch: { false },
            coldLaunchScheduled: { false }, scheduleColdLaunch: { _ in },
            preferredOverseas: { overseas }, selectOverseas: { overseas = $0 })
        let page = InspectorConfigurationEditor(); page.restorePreferred(); page.loadLaunch(policy)
        let sheet = page.workingCopy(); sheet.coordinate = .bd09ll; sheet.overseas = true; page.accept(sheet)
        XCTAssertEqual(coordinate, .gcj02); XCTAssertFalse(overseas)
        page.applyLaunch(policy)
        XCTAssertEqual(coordinate, .bd09ll); XCTAssertTrue(overseas)
    }

    func testRestoreIncludesLaunchPreferencesWithoutApplyingThem() throws {
        var coordinate = CoordinateSystem.bd09ll, overseas = true
        let policy = InspectorMapHost(requestConsent: { _, reply in reply(true) }, changeConsent: { _ in },
            preferredSystem: { coordinate }, selectSystem: { coordinate = $0 }, consumeColdLaunch: { false },
            coldLaunchScheduled: { false }, scheduleColdLaunch: { _ in },
            preferredOverseas: { overseas }, selectOverseas: { overseas = $0 },
            preferredSystemBaseline: .gcj02, preferredOverseasBaseline: false)
        let page = InspectorConfigurationEditor(); page.loadLaunch(policy)
        page.draft = try .initial.with(.locationTimeout, "25"); page.deadline = "55"; page.checksStale = false
        page.restorePreferred(policy)
        XCTAssertEqual(page.draft.recordedArguments(single: true), BaiduLocationSettings.initial.recordedArguments(single: true))
        XCTAssertEqual(page.coordinate, .gcj02); XCTAssertEqual(page.overseas, false)
        XCTAssertEqual(coordinate, .bd09ll); XCTAssertTrue(overseas)
        page.restorePreferred(policy); page.applyLaunch(policy)
        XCTAssertEqual(coordinate, .gcj02); XCTAssertFalse(overseas)
        XCTAssertEqual(page.deadline, "90"); XCTAssertEqual(page.stale, "30"); XCTAssertTrue(page.checksStale)
        let embedded = InspectorConfigurationEditor(); embedded.restorePreferred(policy)
        XCTAssertNil(embedded.coordinate); XCTAssertNil(embedded.overseas)
        page.coordinate = .bd09ll; page.overseas = true; page.restorePreferred()
        XCTAssertEqual(page.coordinate, .bd09ll); XCTAssertEqual(page.overseas, true)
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
