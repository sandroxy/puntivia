import XCTest

@testable import PuntiviaInspector

final class InspectorBackgroundSnapshotTests: XCTestCase {
    private var run = InspectorBackgroundTask.Run()
    private var rows = [InspectorBackgroundSnapshot.Receipt]()

    override func setUp() {
        run.started = 0
        run.state = "background_running"
        run.visibility = .init(start: 0)
        run.visibility?.set(hidden: true, at: 1000)
        run.visibility?.set(hidden: false, at: 1_800_000)
    }

    private func add(_ time: Int64, _ outcome: String) {
        let category = run.receive(Double(time), outcome: outcome)
        rows.append(.init(id: "r\(rows.count)", time: time, category: category))
    }

    private var snapshot: InspectorBackgroundSnapshot {
        InspectorBackgroundSnapshot(run, captured: 1_800_000, rows: rows)
    }

    func testScopePreservesTheSelectedBoundaryEvenWhenEvidenceIsPartial() {
        add(999,"fixAccepted")
        add(1000,"sampleTimeRepeated")
        let t = InspectorText(locale:Locale(identifier:"en"))
        let task = InspectorReviewScope(data:snapshot,selection:nil,recording:false,name:nil,t:t)
        let slice = InspectorReviewScope(data:snapshot,selection:1,recording:false,name:nil,t:t)
        XCTAssertFalse(task.local)
        XCTAssertFalse(slice.partial)
        XCTAssertNotEqual(task.all(1,t:t),slice.all(1,t:t))
        rows.removeFirst()
        let part = InspectorReviewScope(data:snapshot,selection:1,recording:true,name:"Walk",t:t)
        XCTAssertTrue(part.local)
        XCTAssertTrue(part.partial)
        XCTAssertTrue(part.title.contains("Walk"))
        XCTAssertEqual(slice.all(1,t:t),part.all(1,t:t))
        XCTAssertFalse(InspectorReviewScope(requestStart:1000,t:t).local)
        XCTAssertFalse(InspectorReviewScope(recording:"Walk",t:t).local)
    }

    func testWaitsUseEveryReceiptAndHalfOpenEdges() {
        add(999, "fixAccepted")
        add(1000, "fixAccepted")
        add(2000, "sampleTimeRepeated")
        add(3000, "providerUnavailable")
        add(1_800_000, "fixAccepted")
        let view = snapshot
        XCTAssertEqual(view.backgroundDuration, 1_799_000)
        XCTAssertEqual(view.periods.count, 3)
        let slice = view.periods[1]
        XCTAssertEqual([slice.count, slice.accepted, slice.discarded, slice.failed], [3, 1, 1, 1])
        XCTAssertEqual(slice.firstWait, 0)
        XCTAssertEqual(slice.longest, 1000)
        XCTAssertEqual(slice.lastWait, 1_797_000)
        XCTAssertEqual(view.periods[2].count, 1)
    }

    func testSilenceCoincidenceAndMissingEvidenceAreDifferent() {
        XCTAssertNil(snapshot.periods[1].longest)
        add(1200, "fixAccepted")
        XCTAssertNil(snapshot.periods[1].longest)
        add(1200, "fixAccepted")
        XCTAssertEqual(snapshot.periods[1].longest, 0)
        rows.removeFirst()
        XCTAssertFalse(snapshot.complete)
        XCTAssertNil(snapshot.periods[1].lastWait)
        run.visibility = nil
        XCTAssertTrue(snapshot.periods.isEmpty)
        XCTAssertNil(snapshot.backgroundDuration)
    }

    func testInterruptedTaskDoesNotTreatTheLastSaveAsACutoffForHistory() {
        run.state = "background_process_ended"
        XCTAssertFalse(snapshot.complete)
        add(1500, "fixAccepted")
        XCTAssertFalse(snapshot.complete)
        rows.append(.init(id: "later", time: 1_900_000, category: "discarded"))
        let view = snapshot
        XCTAssertEqual(view.total, 1)
        XCTAssertEqual(view.entire.count, 2)
        XCTAssertEqual(view.entire.end, 1_900_000)
        XCTAssertEqual(view.entire.discarded, 1)
        XCTAssertNil(view.entire.longest)
        XCTAssertNil(view.entire.lastWait)
        XCTAssertNil(view.backgroundDuration)
    }

    func testInterruptionAndClockReversalDoNotInventCoverage() {
        add(1700, "fixAccepted")
        run.state = "background_process_ended"
        XCTAssertEqual(InspectorBackgroundSnapshot(run, captured: 2_200_000, rows: rows).entire.end, 1_800_000)
        XCTAssertNil(snapshot.backgroundDuration)
        XCTAssertNil(snapshot.entire.lastWait)
        add(1600, "fixAccepted")
        XCTAssertFalse(snapshot.ordered)
        XCTAssertTrue(snapshot.periods.isEmpty)
    }

    func testFocusedScaleRebinsWithoutLosingSimultaneousOutcomes() {
        add(999, "fixAccepted")
        let outcomes = ["fixAccepted", "sampleTimeRepeated", "providerUnavailable"]
        for i in 0..<9999 { add(Int64(1000 + i / 3), outcomes[i % 3]) }
        let view = snapshot
        let overview = view.columns(in: view.entire, count: 90)
        XCTAssertEqual(overview[0].accepted, 3334)
        XCTAssertEqual(overview[0].discarded, 3333)
        XCTAssertEqual(overview[0].errors, 3333)
        let part = view.periods[1]
        XCTAssertEqual(part.count, 9999)
        XCTAssertEqual(part.longest, 1)
        XCTAssertEqual(view.columns(in: part, count: 1)[0].accepted, 3333)
    }

    func testTinyIntervalExpandsInsideLongSessionWithExactLastBoundary() {
        run.visibility = .init(start: 0)
        run.visibility?.set(hidden: true, at: 90000000)
        run.visibility?.set(hidden: false, at: 90000002)
        add(90000000, "fixAccepted")
        add(90000001, "sampleTimeRepeated")
        add(90000002, "providerUnavailable")
        let view = InspectorBackgroundSnapshot(run, captured: 100000000, rows: rows)
        let upper = view.columns(in: view.entire, count: 101)
        let local = view.columns(in: view.periods[1], count: 101)
        XCTAssertEqual(upper[90].errors, 1)
        XCTAssertEqual(upper[90].discarded, 1)
        XCTAssertEqual(local[0].accepted, 1)
        XCTAssertEqual(local[50].discarded, 1)
        XCTAssertEqual(local[100].errors, 0)
        XCTAssertEqual(view.periods[2].failed, 1)
    }

    func testTruncatedActivityKeepsUnknownPrefixAndPreservesRemainingMembership() {
        run.visibility = .init(start: 0)
        add(5, "fixAccepted")
        for i in 1...514 { run.visibility?.set(hidden: i % 2 != 0, at: Int64(i * 10)) }
        add(30, "sampleTimeRepeated")
        let view = snapshot
        XCTAssertNil(view.backgroundDuration)
        XCTAssertEqual(view.periods[0].phase, .unknown)
        XCTAssertNil(view.periods[0].firstWait)
        XCTAssertEqual(view.periods[0].accepted, 1)
        XCTAssertEqual(view.periods[2].discarded, 1)
        XCTAssertEqual(view.periods.reduce(0) { $0 + $1.count }, 2)
    }

    func testFixedTaskSnapshotSpansPagesAndIgnoresConcurrentTasks() throws {
        let db = try InspectorHistoryDatabase(url: nil)
        var batch = [InspectorHistoryRecord]()
        for i in 0..<128 {
            if i.isMultiple(of: 2) { _ = run.receive(Double(2000 + i), outcome: "fixAccepted") }
            batch.append(
                .init(
                    id: "id\(i)", receivedAtMs: Int64(2000 + i), outcome: "fixAccepted",
                    fields: ["backgroundTaskID": i.isMultiple(of: 2) ? run.id : "other"], arguments: [:], actual: [:]))
        }
        try db.append(batch, now: 3000)
        let frozen = try db.backgroundSnapshot(run, captured: 3000)
        XCTAssertEqual(frozen.rows.count, 64)
        XCTAssertEqual(frozen.rows[63].id, "id126")
        _ = run.receive(4000, outcome: "fixAccepted")
        XCTAssertEqual(frozen.total, 64)
        XCTAssertFalse(try db.backgroundSnapshot(run, captured: 4000).complete)
        XCTAssertTrue(try db.backgroundSnapshot(run, captured: 8 * 86_400_000).rows.isEmpty)
    }

    func testSelectedReceiptsKeepTiesAndDiscardedRowsWithoutBorrowingPlayableNeighbors() throws {
        let db = try InspectorHistoryDatabase(url: nil)
        let other = InspectorBackgroundTask.Run()
        let times: [Int64] = [999, 1000, 1000, 1001, 1_800_000]
        var entries = [InspectorHistoryRecord]()
        for (i, time) in times.enumerated() {
            let outcome = i == 2 ? "sampleOutOfOrder" : "fixAccepted"
            _ = run.receive(Double(time), outcome: outcome)
            let fields = ["backgroundTaskID": run.id, "sequence": String(i + 1), "session": "s", "attempt": "1",
                          "coordinateSystem": "wgs84", "latitude": "31", "longitude": "121"]
            entries.append(.init(id: "p\(i)", receivedAtMs: time, outcome: outcome, fields: fields, arguments: [:], actual: [:]))
            if i == 1 {
                entries.append(.init(id: "concurrent", receivedAtMs: time, outcome: outcome,
                                     fields: ["backgroundTaskID": other.id], arguments: [:], actual: [:]))
            }
        }
        try db.append(entries, now: 1_800_000)
        let archive = try db.backgroundSnapshots([run, other], captured: 1_800_000)
        XCTAssertEqual(archive[other.id]?.rows.count, 1)
        let data = try XCTUnwrap(archive[run.id])
        try db.append([.init(id: "late", receivedAtMs: 1_800_000, outcome: "providerUnavailable",
                             fields: ["backgroundTaskID": run.id], arguments: [:], actual: [:])], now: 1_800_000)
        let local = try db.backgroundTrack(data, part: data.periods[1], now: 1_800_000)
        XCTAssertEqual(local.retained, 3)
        XCTAssertEqual(local.reports[2].id, "p2")
        XCTAssertEqual(local.measured, 2)
        XCTAssertTrue(local.singlePlace)
        XCTAssertEqual(local.playback?.durationMs, 1)
        XCTAssertNil(try db.backgroundTrack(data, part: data.periods[0], now: 1_800_000).playback)
        let whole = try db.backgroundTrack(data, part: data.entire, now: 1_800_000)
        XCTAssertEqual(whole.retained, 5)
        XCTAssertEqual(whole.sections, 1)
        XCTAssertThrowsError(try db.backgroundTrack(data, part: data.entire, now: 7 * 86_400_000 + 1000)) {
            XCTAssertTrue($0 is InspectorHistoryDatabase.ReceiptsChanged)
        }
    }
}
