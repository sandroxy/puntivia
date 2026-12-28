import XCTest

@testable import PuntiviaInspector

final class InspectorRecordingArchiveTests: XCTestCase {
    private typealias Event = InspectorRecordingArchive.Event

    private func report(_ i: Int, _ outcome: String = "fixAccepted", _ setting: String = "high") -> Event {
        let fields = [
            "session": "s", "attempt": "1", "sequence": String(i), "latitude": "31",
            "longitude": "120", "coordinateSystem": "wgs84",
        ]
        let wall = Int64(i) * 1000
        let row = InspectorHistoryRecord(
            id: "id\(i)", receivedAtMs: wall, outcome: outcome, fields: fields,
            arguments: ["preference": setting], actual: ["value": "0"])
        return Event(.report, wall, wall - 500, row)
    }

    func testCommittedPrefixReopensWithPauseAndSettings() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let url = dir.appendingPathComponent("archive.sqlite")
        addTeardownBlock { try FileManager.default.removeItem(at: dir) }
        let a = UUID()
        let b = UUID()
        do {
            let db = try InspectorRecordingArchive(url: url)
            XCTAssertNil(try db.latest())
            try db.append(a, [Event(.open, 500, 0), report(1)])
            try db.append(a, [report(2, "sampleOutOfOrder"), report(3), Event(.background, 3500, 3000)])
        }
        let db = try InspectorRecordingArchive(url: url)
        let prefix = try XCTUnwrap(db.latest())
        XCTAssertEqual(prefix.lastEvent, .background)
        XCTAssertEqual(prefix.accumulated, 3)
        XCTAssertEqual(prefix.frozen, 3500)
        XCTAssertEqual(prefix.discarded, 1)
        XCTAssertEqual(prefix.path.last?.distance, 0)
        var settings = [String]()
        try db.visit(a) { event in
            if event.kind == .report {
                settings.append(try XCTUnwrap(event.row?.arguments["preference"]))
                XCTAssertEqual(event.row?.actual["value"], "0")
            }
        }
        XCTAssertEqual(settings, ["high", "high", "high"])
        try db.append(
            a,
            [
                Event(.open, 101000, 3000), report(102, "fixAccepted", "low"),
                Event(.pause, 103000, 5000), Event(.end, 104000, 5000),
            ])
        try db.rename(a, "河岸")
        try db.append(b, [Event(.open, 500, 0), Event(.end, 520, 20)])
        try db.rename(b, "河岸")
        XCTAssertEqual(try db.latest()?.id, b)
        XCTAssertNil(try db.latest()?.path.last?.distance)
        let saved = try db.read(a)
        XCTAssertEqual(saved.name, "河岸")
        XCTAssertEqual(saved.path.last?.link, .separate)
        XCTAssertEqual(saved.pauseCount, 2)
        XCTAssertEqual(saved.pauses, [3500...101000, 103000...104000])
        XCTAssertEqual(saved.accumulated, 5)
        XCTAssertThrowsError(try db.append(a, [report(4)]))
    }

    func testHistoryExpiryDoesNotChangeActiveEvidence() throws {
        let db = try InspectorRecordingArchive(url: nil)
        let history = try InspectorHistoryDatabase(url: nil)
        let a = UUID()
        let first = report(1)
        let second = report(2, "sampleOutOfOrder", "low")
        try db.append(a, [Event(.open, 500, 0), first, second, Event(.end, 2500, 2000)])
        try history.append(try XCTUnwrap(first.row), now: 1000)
        try history.append(try XCTUnwrap(second.row), now: 2000)
        XCTAssertEqual(try history.read(category: nil, limit: 10, now: 2000).total, 2)
        XCTAssertEqual(try history.read(category: nil, limit: 10, now: 800_000_000).total, 0)
        var settings = [String]()
        try db.visit(a) { event in
            if event.kind == .report { settings.append(try XCTUnwrap(event.row?.arguments["preference"])) }
        }
        XCTAssertEqual(settings, ["high", "low"])
        XCTAssertEqual(try db.latest()?.discarded, 1)
        XCTAssertEqual(try db.latest()?.reports.count, 2)
    }

    func testCapacityFailurePreservesLastTransaction() throws {
        let db = try InspectorRecordingArchive(url: nil, bytes: 128 * 1024)
        let id = UUID()
        try db.append(id, [Event(.open, 500, 0)])
        XCTAssertThrowsError(try db.append(id, (1...1000).map { report($0) }))
        XCTAssertEqual(try db.latest()?.lastEvent, .open)
        try db.append(id, [report(1)])
        XCTAssertEqual(try db.latest()?.reports.count, 1)
    }

    func testFullRecordingKeepsAllEvidence() throws {
        let db = try InspectorRecordingArchive(url: nil)
        let rows = [Event(.open, 500, 0)] + (1...InspectorRecording.limit).map { report($0) }
        try db.append(UUID(), rows + [Event(.full, 10_000_000, 9_999_500)])
        let data = try XCTUnwrap(db.latest())
        XCTAssertEqual(data.lastEvent, .full)
        XCTAssertEqual(data.path.count, 10000)
        XCTAssertEqual(data.sections, 1)
        XCTAssertGreaterThan(try db.usedBytes(), 0)
        XCTAssertFalse(try db.nearLimit())
    }
}
