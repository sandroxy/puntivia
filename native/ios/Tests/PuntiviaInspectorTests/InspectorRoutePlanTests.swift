@testable import PuntiviaInspector
import XCTest

final class InspectorRoutePlanTests: XCTestCase {
    func testOnlyMatchingStandaloneDistancesAreRedundant() {
        let format = InspectorText(locale: Locale(identifier: "en")).distance
        XCTAssertTrue(InspectorRoutePlan.isDistanceOnly("步行587米", metres: 587, format: format))
        XCTAssertTrue(InspectorRoutePlan.isDistanceOnly("骑行 1.2 公里。", metres: 1200, format: format))
        XCTAssertTrue(InspectorRoutePlan.isDistanceOnly("Walk 587 metres.", metres: 587, format: format))
        XCTAssertTrue(InspectorRoutePlan.isDistanceOnly("Driving 1.2 km", metres: 1200, format: format))
        XCTAssertTrue(InspectorRoutePlan.isDistanceOnly("步行1.1公里", metres: 1096, format: format))
        XCTAssertFalse(InspectorRoutePlan.isDistanceOnly("步行1.2公里", metres: 1096, format: format))
        for instruction in ["步行约587米", "步行587米到2号出口", "沿站内通道步行587米", "向北骑行587米", "向右转后行驶587米", "步行588米", ""] {
            XCTAssertFalse(InspectorRoutePlan.isDistanceOnly(instruction, metres: 587, format: format), instruction)
        }
    }
}
