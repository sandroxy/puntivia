import XCTest

@testable import PuntiviaInspector

final class InspectorBackgroundTimelineTests: XCTestCase {
    func testMembershipUsesRequestAndSessionEvenWhenWatchesOverlap() {
        var run = InspectorBackgroundTask.Run()
        run.request = "one:request:7"
        var restarted = InspectorBackgroundTask.Run()
        restarted.request = "one:request:9"
        let runs = [restarted, run]
        func owner(_ session: String, _ ids: [Int]) -> Int? {
            InspectorBackgroundTask.Run.owner(in: runs, session: session, requests: ids)
        }
        XCTAssertNil(owner("two", [7]))
        XCTAssertNil(owner("one", [8, 17]))
        XCTAssertNil(owner("one", []))
        XCTAssertEqual(owner("one", [8, 7]), 1)
        XCTAssertEqual(owner("one", [9]), 0)
    }

    func testQueuedReceiptsUseVisibilityAtReceiptAndSurviveReload() throws {
        var run = InspectorBackgroundTask.Run()
        XCTAssertNil(run.visibility)
        run.visibility = .init(start: 0)
        run.visibility?.set(hidden: true, at: 10)
        run.visibility?.set(hidden: true, at: 12)
        run.visibility?.set(hidden: false, at: 20)
        run.visibility?.set(hidden: false, at: 22)
        _ = run.receive(20, outcome: "sampleTimeRepeated")
        _ = run.receive(10, outcome: "fixAccepted")
        _ = run.receive(19, outcome: "providerUnavailable")
        XCTAssertEqual(run.background, 2)
        XCTAssertEqual([run.accepted, run.discarded, run.errors], [1, 1, 1])
        XCTAssertEqual(run.lastReceived, 20)
        let saved = try JSONDecoder().decode(InspectorBackgroundTask.Run.self, from: JSONEncoder().encode(run))
        XCTAssertEqual(saved.visibility?.edges.count, 2)
        XCTAssertEqual(saved.visibility?.hidden(at: 18), true)
        XCTAssertEqual(saved.visibility?.hidden(at: 20), false)
    }

    func testCompleteIntervalsStayLegibleWithoutAnyReceipts() {
        let timeline = InspectorBackgroundTimeline(start: 0)
        var visibility = InspectorBackgroundTimeline.Visibility(start: 0)
        for edge: Int64 in [200, 12_745, 19_000, 19_025] {
            visibility.set(hidden: !visibility.isHidden, at: edge)
        }
        let view = timeline.window(visibility, until: 20_000, count: 1)
        XCTAssertEqual(view.bands.compactMap(\.duration), ["12.5 s", "<0.1 s"])
        XCTAssertNil(view.latest)
        XCTAssertFalse(visibility.isHidden)
    }

    func testWindowClipsIntervalsPreservesCoincidentOutcomesAndLeavesSilenceEmpty() {
        var timeline = InspectorBackgroundTimeline(start: 0)
        var visibility = InspectorBackgroundTimeline.Visibility(start: 0)
        visibility.set(hidden: true, at: 5_000)
        visibility.set(hidden: false, at: 20_000)
        visibility.set(hidden: true, at: 35_000)
        timeline.append(5_000, category: "accepted")
        timeline.append(50_000, category: "accepted")
        timeline.append(50_000, category: "error")
        timeline.append(50_000, category: "discarded")
        let view = timeline.window(visibility, until: 70_000, count: 7)
        XCTAssertEqual(view.start, 10_000)
        XCTAssertEqual(view.bands.map { $0.start..<$0.end }, [10_000..<20_000, 35_000..<70_000])
        XCTAssertTrue(view.bands.allSatisfy { $0.duration == nil })
        XCTAssertEqual(view.columns[0].accepted, 0)
        let column = view.columns[4]
        XCTAssertEqual([column.accepted, column.discarded, column.errors], [1, 1, 1])
        XCTAssertNil(timeline.window(visibility, until: 111_000, count: 10).latest)
    }
}
