import BaiduNavigationPlanning
import XCTest

final class NavigationPlanningTests: XCTestCase {
    private enum StartError: Error { case gone, denied }

    @MainActor func testLostHostAndDeniedAccessCannotStart() async throws {
        var visible = true, starts = 0
        do {
            _ = try await GuidanceStart.run(validate: {
                if !visible { throw StartError.gone }
            }, checkAccess: { visible = false; return true }, denied: { StartError.denied },
               start: { starts += 1; return true })
            XCTFail("Started after host removal")
        } catch StartError.gone {}
        do {
            _ = try await GuidanceStart.run(validate: {}, checkAccess: { false }, denied: { StartError.denied },
                                             start: { starts += 1; return true })
            XCTFail("Started without access")
        } catch StartError.denied {}
        XCTAssertEqual(starts, 0)
        let accepted = try await GuidanceStart.run(validate: {}, checkAccess: { true }, denied: { StartError.denied },
                                                    start: { starts += 1; return false })
        XCTAssertFalse(accepted)
        XCTAssertEqual(starts, 1)
    }

    @MainActor func testCancelledTaskNeverInvokesNativeStart() async throws {
        let pending = Task { @MainActor in
            try await GuidanceStart.run(validate: {}, checkAccess: {
                withUnsafeCurrentTask { $0?.cancel() }
                return true
            }, denied: { StartError.denied }, start: { XCTFail("Started after cancellation"); return true })
        }
        do {
            _ = try await pending.value
            XCTFail("Missing cancellation")
        } catch is CancellationError {}
    }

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
