import XCTest
import PuntiviaLocation
@testable import PuntiviaInspector

final class InspectorBackgroundDeliveryTests: XCTestCase {
    @MainActor func testSharedActivityOutlivesIndividualSubscriptions() {
        var starts = 0, stops = 0, confirmations = 0
        let delivery = InspectorBackgroundDelivery {
            starts += 1
            return Subscription { stops += 1 }
        }
        let first = delivery.join { XCTAssertNil($0); confirmations += 1 }
        let second = delivery.join { XCTAssertNil($0); confirmations += 1 }
        delivery.ready()
        first.close()
        first.close()
        XCTAssertEqual(stops,0)
        let resumed = delivery.join { XCTAssertNil($0); confirmations += 1 }
        delivery.ready()
        second.close()
        delivery.enteredBackground()
        XCTAssertEqual(confirmations,3)
        XCTAssertEqual(starts,1)
        XCTAssertEqual(stops,0)
        resumed.close()
        XCTAssertEqual(stops,1)
    }

    @MainActor func testLastLeaseSurvivesHostTeardownUntilItCanClose() {
        var stops = 0
        var owner: InspectorBackgroundDelivery? = InspectorBackgroundDelivery {
            Subscription { stops += 1 }
        }
        let recorder = owner?.join { XCTAssertNil($0) }
        owner?.ready()
        owner = nil
        XCTAssertEqual(stops,0)
        recorder?.close()
        XCTAssertEqual(stops,1)
    }

    @MainActor func testWithdrawalWhilePreparingDoesNotAcquireBackgroundActivity() {
        var failures = [String]()
        var attempts = 0
        let delivery = InspectorBackgroundDelivery {
            attempts += 1
            throw LocationProblem("alreadyActive",stage:"background")
        }
        delivery.join { _ in XCTFail("Cancelled caller notified") }.close()
        let listener: (Error?) -> Void = { failures.append(($0 as? LocationProblem)?.code ?? "") }
        _ = delivery.join(listener)
        delivery.enteredBackground()
        delivery.ready()
        XCTAssertEqual(attempts,0)
        _ = delivery.join(listener)
        _ = delivery.join(listener)
        delivery.ready()
        delivery.ready()
        XCTAssertEqual(attempts,1)
        XCTAssertEqual(failures,["foregroundRequired","alreadyActive","alreadyActive"])
    }
}
