import XCTest
@testable import PuntiviaLocation

final class RequestHistoryTests: XCTestCase {
    @MainActor func testJoiningDoesNotInheritAnEarlierCallbackAndEndedRequestsStayFrozen() {
        let history = RequestHistory()
        let watch = history.open(single: false, timeoutMs: 2000, origin: .map)
        history.bind(watch, attempt: 42, configuration: nil)
        func sample(_ sequence: Int, _ outcome: String) -> ProviderObservation {
            ProviderObservation(coordinate: nil, attempt: 42, sequence: sequence, receivedAt: Date(), sampledAt: nil,
                accuracyMeters: 110, source: .unknown, permission: .precise, simulatedBySoftware: nil, producedByAccessory: nil,
                outcome: outcome, nativeCode: nil, floor: nil, buildingID: nil, buildingName: nil)
        }
        let first = sample(1, "fixAccepted")
        history.observed(first); history.delivered(watch, sample: first)
        let single = history.open(single: true, timeoutMs: 1000, origin: .caller)
        history.bind(single, attempt: 42, configuration: nil)
        XCTAssertNil(history.snapshots().first(where: { $0.id == single })?.lastCallback)
        let second = sample(2, "fixAccepted")
        history.observed(second); history.delivered(watch, sample: second); history.delivered(single, sample: second)
        history.observed(sample(3, "sampleOutOfOrder"))
        XCTAssertFalse(history.finish(single, state: .cancelled))
        let own = history.snapshots().first { $0.id == single }, live = history.snapshots().first { $0.id == watch }
        XCTAssertEqual(own?.state, .completed); XCTAssertEqual(own?.callbackCount, 1); XCTAssertEqual(own?.lastDelivered?.sequence, 2)
        XCTAssertEqual(live?.callbackCount, 3); XCTAssertEqual(live?.lastCallback?.outcome, "sampleOutOfOrder")
        XCTAssertEqual(live?.lastDelivered?.sequence, 2)
    }

    @MainActor func testRetentionBoundsTerminalRequestsAndPreservesLiveRequests() {
        let history = RequestHistory()
        let watch = history.open(single: false, timeoutMs: 100, origin: .caller)
        for _ in 0..<12 {
            let id = history.open(single: true, timeoutMs: 50, origin: .caller)
            XCTAssertTrue(history.finish(id, state: .failed, error: LocationProblem("timeout", stage: "firstFix")))
        }
        let rows = history.snapshots()
        XCTAssertEqual(rows.count, 9)
        XCTAssertEqual(rows.last?.id, watch)
        XCTAssertEqual(rows.first?.error?.code, "timeout")
        history.clear()
        XCTAssertTrue(history.snapshots().isEmpty)
        XCTAssertFalse(history.finish(watch, state: .cancelled))
    }

    @MainActor func testObserverKeepsImmutableTerminalFailureWithoutCallbacks() async {
        let history = RequestHistory(), received = expectation(description:"Request transitions")
        var values = [LocationRequestSnapshot]()
        let subscription = history.observe { value in values.append(value);if values.count == 3 { received.fulfill() } }
        let id = history.open(single:true,timeoutMs:1000,origin:.caller)
        history.bind(id,attempt:7,configuration:nil)
        XCTAssertEqual(history.activeIDs(attempt:7),[id])
        history.finish(id,state:.failed,error:LocationProblem("firstFixTimeout",stage:"firstFix"))
        XCTAssertTrue(values.isEmpty())
        await fulfillment(of:[received],timeout:1)
        XCTAssertEqual(values.first?.state,.waiting);XCTAssertNil(values.first?.endedAt)
        XCTAssertEqual(values.last?.state,.failed);XCTAssertEqual(values.last?.callbackCount,0)
        XCTAssertTrue(history.activeIDs(attempt:7).isEmpty());subscription.close();history.clear()
    }
    @MainActor func testClosedObserverAndConsentRevisionSuppressQueuedValues() async {
        let history = RequestHistory(), received = expectation(description:"New generation")
        var ids = [Int]()
        let closed = history.observe { _ in XCTFail("Closed observer") }
        let retained = history.observe { value in ids.append(value.id);received.fulfill() }
        _ = history.open(single:true,timeoutMs:1000,origin:.caller)
        closed.close();history.clear()
        let id = history.open(single:false,timeoutMs:1000,origin:.map)
        await fulfillment(of:[received],timeout:1)
        XCTAssertEqual(ids,[id]);retained.close();history.clear()
    }
}
