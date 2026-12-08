#if canImport(PuntiviaInspector)
@testable import PuntiviaInspector
#endif
import XCTest

final class InspectorFenceProjectionTests: XCTestCase {
    private func event(_ region: String?, _ kind: String, _ time: Int64) -> InspectorFenceEvent {
        InspectorFenceEvent(session: "walk", region: region, kind: kind, received: time)
    }

    func testOverlappingVisitsAndDwellRemainIndependent() {
        var model = InspectorFenceProjection()
        for e in [event("A", "enter", 1000), event("B", "enter", 2000),
                  event("A", "stay", 3000), event("A", "exit", 4000), event("B", "exit", 6000)] { model.consume(e) }
        XCTAssertEqual(model.records.count, 2)
        XCTAssertEqual(model.records.map(\.duration), [3000, 4000])
        XCTAssertEqual(model.records[0].events.count, 3)
        XCTAssertEqual(model.events.count, 5)
    }

    func testInitialStateAndMissingArrivalNeverInventDuration() {
        var model = InspectorFenceProjection()
        for e in [event("A", "initialInside", 1000), event("A", "exit", 5000), event("B", "exit", 6000)] { model.consume(e) }
        XCTAssertNil(model.records[0].duration)
        XCTAssertEqual(model.records[0].observationDuration, 4000)
        XCTAssertFalse(model.records[0].arrivalKnown)
        XCTAssertNil(model.records[1].duration)
        XCTAssertNil(model.records[1].observationDuration)
        model.consume(event("A", "enter", 7000)); model.consume(event("A", "exit", 9000))
        XCTAssertEqual(model.records.last?.duration, 2000)
    }

    func testStoppingInsideCompletesObservationWithoutInventingDeparture() {
        var model = InspectorFenceProjection()
        model.consume(event("A", "initialInside", 1000))
        model.consume(event("B", "enter", 2000))
        var stop = event(nil, "stop", 5000); stop.evidence["reason"] = "manualStop"
        model.consume(stop)
        for (index, duration) in [Int64(4000), 3000].enumerated() {
            let record = model.records[index]
            XCTAssertEqual(record.status, "stopped")
            XCTAssertNil(record.ended); XCTAssertNil(record.duration)
            XCTAssertEqual(record.observationDuration, duration)
            XCTAssertEqual(record.endReason, "manualStop")
        }
        XCTAssertFalse(model.records[0].arrivalKnown); XCTAssertTrue(model.records[1].arrivalKnown)
        XCTAssertTrue(model.restorationEvents().isEmpty)
        XCTAssertEqual(model.events.count, 3)
        var replay = InspectorFenceProjection()
        for e in [event("A", "initialInside", 1000), event(nil, "stop", 5000)] { replay.consume(e) }
        XCTAssertEqual(replay.records[0].status, "stopped")
        XCTAssertNil(replay.records[0].endReason, "Old stop events must not acquire an invented cause")
    }

    func testHostAndConsentInterruptionsKeepTheirCauseAndDoNotCompleteObservation() {
        for reason in ["hostClosed", "consentWithdrawn"] {
            var model = InspectorFenceProjection()
            model.consume(event("A", "initialInside", 1000))
            var end = event(nil, "interrupted", 5000); end.evidence["reason"] = reason
            model.consume(end)
            XCTAssertEqual(model.records[0].status, "interrupted")
            XCTAssertEqual(model.records[0].endReason, reason)
            XCTAssertNil(model.records[0].observationDuration); XCTAssertNil(model.records[0].ended)
            XCTAssertTrue(model.restorationEvents().isEmpty)
        }
        var rollback = InspectorFenceProjection()
        rollback.consume(event("A", "enter", 5000)); rollback.consume(event(nil, "stop", 4000))
        XCTAssertNil(rollback.records[0].observationDuration)
    }

    func testRepeatedCallbacksAndRapidReturnsStayObservable() {
        var model = InspectorFenceProjection()
        let first = event("A", "enter", 1000)
        model.consume(first); model.consume(first)
        model.consume(event("A", "enter", 1100))
        model.consume(event("A", "exit", 1200)); model.consume(event("A", "exit", 1300))
        model.consume(event("A", "enter", 1400)); model.consume(event("A", "exit", 1500))
        XCTAssertEqual(model.events.count, 6)
        XCTAssertEqual(model.records.count, 2)
        XCTAssertEqual(model.records[0].duration, 200)
        XCTAssertEqual(model.records[0].events.count, 4)
        XCTAssertEqual(model.transitionCount(session: "walk", region: "A", now: 2000), 3)
    }

    func testTruncatedHistoryDoesNotTurnRepeatedEntryIntoKnownArrival() {
        var model = InspectorFenceProjection(); model.historyStartsMidSession = true
        model.consume(event("A", "enter", 1000)); model.consume(event("A", "exit", 2000))
        XCTAssertNil(model.records[0].duration)
        model.consume(event("A", "enter", 3000)); model.consume(event("A", "exit", 4000))
        XCTAssertEqual(model.records[1].duration, 1000)
        model.consume(event(nil, "start", 5000))
        model.consume(event("B", "enter", 6000)); model.consume(event("B", "exit", 7000))
        XCTAssertEqual(model.records.last?.duration, 1000)
    }

    func testInterruptionRestorationAndClockRollbackAreNotExits() throws {
        var model = InspectorFenceProjection()
        model.consume(event("A", "enter", 5000)); model.consume(event("B", "enter", 6000))
        model.consume(event("A", "failed", 7000))
        XCTAssertEqual(model.records[0].status, "interrupted")
        XCTAssertNil(model.records[0].ended)
        let restored = model.restorationEvents()
        XCTAssertEqual(restored.count, 1)
        XCTAssertEqual(restored[0].received, 7000)
        model.consume(restored[0]); XCTAssertTrue(model.restorationEvents().isEmpty)
        XCTAssertEqual(model.records[1].status, "interrupted")
        model.consume(event("C", "enter", 9000)); model.consume(event("C", "exit", 8000))
        XCTAssertNil(model.records.last?.duration)
        let encoded = try JSONEncoder().encode(restored[0])
        XCTAssertEqual(try JSONDecoder().decode(InspectorFenceEvent.self, from: encoded).evidence["reason"], "processEnded")
    }

    func testOneRunPerRegionKeepsReentriesAndIndependentDurations() {
        var model = InspectorFenceProjection()
        let values = [event(nil, "start", 100), event("A", "requested", 100), event("B", "requested", 100),
            event("A", "registered", 200), event("B", "registered", 300),
            event("A", "enter", 400), event("A", "exit", 500), event("A", "enter", 600),
            event("B", "initialInside", 700), event(nil, "stop", 1000)]
        for value in values { model.consume(value) }
        let runs = model.runs.records
        XCTAssertEqual(runs.count, 2)
        XCTAssertEqual(runs.map(\.duration), [800, 700])
        XCTAssertEqual(runs.map(\.status), ["stopped", "stopped"])
        XCTAssertEqual(runs[0].events.compactMap { model.events[$0]?.kind }, ["requested", "registered", "enter", "exit", "enter", "stop"])
        XCTAssertEqual(model.records.filter { $0.region == "A" }.compactMap(\.observationDuration), [100, 400])
        XCTAssertEqual(model.events.count, values.count)
        XCTAssertTrue(model.restorationEvents().isEmpty)
    }
    func testOldEventsAndMissingRegistrationNeverInventRunStart() {
        var model = InspectorFenceProjection()
        for value in [event(nil, "start", 100), event("A", "registered", 200), event("A", "initialOutside", 300), event(nil, "stop", 900)] { model.consume(value) }
        XCTAssertEqual(model.runs.records.count, 1)
        XCTAssertEqual(model.runs.records[0].duration, 700)
        XCTAssertEqual(model.runs.records[0].events.count, 4)
        var pruned = InspectorFenceProjection(); pruned.historyStartsMidSession = true
        pruned.consume(event("A", "initialOutside", 300)); pruned.consume(event(nil, "stop", 900))
        XCTAssertNil(pruned.runs.records[0].started); XCTAssertNil(pruned.runs.records[0].duration)
    }
    func testRegistrationFailureAndOutsideRestorationStayAccessible() {
        var model = InspectorFenceProjection()
        for value in [event(nil, "start", 100), event("A", "requested", 100), event(nil, "failed", 200)] { model.consume(value) }
        XCTAssertEqual(model.runs.records.count, 1); XCTAssertEqual(model.runs.records[0].region, "A")
        XCTAssertEqual(model.runs.records[0].status, "failed"); XCTAssertNil(model.runs.records[0].started)
        XCTAssertTrue(model.restorationEvents().isEmpty)
        var outside = InspectorFenceProjection()
        outside.consume(event("A", "registered", 100)); outside.consume(event("A", "initialOutside", 200))
        let restored = outside.restorationEvents(); XCTAssertEqual(restored.count, 1)
        outside.consume(restored[0]); XCTAssertEqual(outside.runs.records[0].reason, "processEnded")
        XCTAssertNil(outside.runs.records[0].finished); XCTAssertNil(outside.runs.records[0].duration)
    }
    func testUnassociatedFailuresAndClockRollbackRemainTruthful() {
        var model = InspectorFenceProjection()
        model.consume(event(nil, "start", 100)); model.consume(event(nil, "failed", 200))
        XCTAssertEqual(model.runs.records.count, 1); XCTAssertNil(model.runs.records[0].region)
        var rollback = InspectorFenceProjection()
        rollback.consume(event("A", "registered", 500)); rollback.consume(event(nil, "stop", 400))
        XCTAssertNil(rollback.runs.records[0].duration)
        XCTAssertEqual(rollback.runs.records[0].events.compactMap { rollback.events[$0]?.received }, [500, 400])
    }
}
