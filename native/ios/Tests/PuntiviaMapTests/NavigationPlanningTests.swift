import BaiduNavigationPlanning
import XCTest

final class NavigationPlanningTests: XCTestCase {
    func testSingleRouteRequiresEngineReadiness() {
        XCTAssertEqual(RouteResponse.plan(0).decision(while: .single), .ignore)
        XCTAssertEqual(RouteResponse.calculation(0).decision(while: .single), .ready)
        XCTAssertEqual(RouteResponse.plan(4).decision(while: .single), .planFailed(4))
    }

    func testAlternativeListNeverStartsGuidance() {
        XCTAssertEqual(RouteResponse.plan(0).decision(while: .alternatives), .readAlternatives)
        XCTAssertEqual(RouteResponse.calculation(0).decision(while: .alternatives), .ignore)
        XCTAssertEqual(RouteResponse.calculation(0).decision(while: .selection), .ready)
        XCTAssertEqual(RouteResponse.plan(7).decision(while: .selection), .ignore)
    }

    func testPreservesNativeErrorsAndDiscardsLateResponses() {
        XCTAssertEqual(RouteResponse.plan(17).decision(while: .alternatives), .planFailed(17))
        for step: RouteResponse.Pending in [.single, .alternatives, .selection] {
            XCTAssertEqual(RouteResponse.calculation(15).decision(while: step), .calculationFailed(15))
        }
        for event: RouteResponse in [.plan(0), .plan(8), .calculation(0), .calculation(4)] {
            XCTAssertEqual(event.decision(while: nil), .ignore)
        }
    }
}
