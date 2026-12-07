@testable import PuntiviaInspector
import XCTest

final class InspectorRoutePlanTests: XCTestCase {
    func testStructuredDistanceDoesNotDuplicateTheInstruction() {
        for value in ["步行20米", "步行约20米", "骑行 1.2 公里。", "Walk 20 metres.", "Driving 1.2 km"] {
            XCTAssertEqual(InspectorRoutePlan.instructionDetail(value), "", value)
        }
        XCTAssertEqual(InspectorRoutePlan.instructionDetail("步行20米到2号出口"), "到2号出口")
        XCTAssertEqual(InspectorRoutePlan.instructionDetail("沿站内通道步行351米"), "沿站内通道")
        XCTAssertEqual(InspectorRoutePlan.instructionDetail("向北骑行587米"), "向北")
        XCTAssertEqual(InspectorRoutePlan.instructionDetail("向右转后行驶587米"), "向右转后")
        XCTAssertEqual(InspectorRoutePlan.instructionDetail("从2号出口进入7号线"), "从2号出口进入7号线")
    }
    func testAmbiguousInstructionsKeepTheirOwnDistances() {
        XCTAssertNil(InspectorRoutePlan.instructionDetail("步行20米后右转，再步行30米"))
        XCTAssertNil(InspectorRoutePlan.instructionDetail("站内通道长度351米"))
    }
}
