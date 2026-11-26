import PuntiviaInspector
import PuntiviaLocation
import XCTest

final class InspectorEntryTests: XCTestCase {
    @MainActor func testIndependentHostStartsInToolsWithoutProviderOrConsentChanges() throws {
        let runtime = try PuntiviaLocation.configure()
        let before = runtime.recentDiagnostics.count
        let consent = runtime.hasConsent
        let inspector = PuntiviaInspectorController(runtime: runtime, locale: Locale(identifier: "zh-Hans"))
        inspector.loadViewIfNeeded()
        XCTAssertEqual(inspector.selectedIndex, 1)
        XCTAssertEqual(inspector.tabBar.items?.last?.title, "工具")
        XCTAssertEqual(runtime.recentDiagnostics.count, before)
        XCTAssertEqual(runtime.hasConsent, consent)
        inspector.disconnect()
    }
}
