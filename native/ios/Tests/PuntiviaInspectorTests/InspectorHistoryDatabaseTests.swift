import XCTest
@testable import PuntiviaInspector

final class InspectorHistoryDatabaseTests: XCTestCase {
    private func record(_ id: String, time: Int64, outcome: String = "fixAccepted", fields: [String: String] = [:]) -> InspectorHistoryRecord {
        InspectorHistoryRecord(id: id, receivedAtMs: time, outcome: outcome, fields: fields,
            arguments: ["fixture": "requested"], actual: ["fixture": "readback"])
    }
    func testReopenPreservesRejectedSamplesZeroAndActualConfiguration() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appendingPathComponent("history.sqlite")
        var database: InspectorHistoryDatabase? = try InspectorHistoryDatabase(url: file)
        try database!.append(record("zero", time: 100, fields: ["accuracyMeters": "0", "latitude": "0"]), now: 100)
        try database!.append(record("rejected", time: 101, outcome: "sampleOutOfOrder"), now: 101)
        database = nil
        let reopened = try InspectorHistoryDatabase(url: file)
        let page = try reopened.read(category: nil, limit: 50, now: 101)
        XCTAssertEqual(page.total, 2)
        XCTAssertEqual(page.counts, ["accepted": 1, "discarded": 1])
        XCTAssertNil(page.records[0].fields["accuracyMeters"])
        XCTAssertEqual(page.records[1].fields["accuracyMeters"], "0")
        XCTAssertEqual(page.records[0].actual["fixture"], "readback")
        XCTAssertEqual(page.records[0].arguments["fixture"], "requested")
    }
    func testCountAgeDeduplicationAndPagination() throws {
        let database = try InspectorHistoryDatabase(url: nil, limits: .init(count: 3, bytes: 4096, ageMs: 100))
        for index in 1...5 { try database.append(record(String(index), time: Int64(index * 10)), now: 50) }
        try database.append(record("5", time: 50), now: 50)
        let page = try database.read(category: nil, limit: 2, now: 50)
        XCTAssertEqual(page.total, 3); XCTAssertEqual(page.records.map(\.id), ["5", "4"])
        XCTAssertEqual(try database.read(category: nil, limit: 2, offset: 2, now: 50).records.map(\.id), ["3"])
        try database.append(record("expired", time: -1000), now: 50)
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 145).records.map(\.id), ["5"])
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 151).total, 0)
    }
    func testByteQuotaKeepsNewestAndOversizedRecordCannotDestroyHistory() throws {
        let sample = record("1", time: 100, fields: ["payload": String(repeating: "x", count: 100)])
        let bytes = try JSONEncoder().encode(sample).count
        let database = try InspectorHistoryDatabase(url: nil, limits: .init(count: 10, bytes: bytes * 2, ageMs: 1000))
        try database.append(sample, now: 100)
        try database.append(record("2", time: 101, fields: sample.fields), now: 101)
        try database.append(record("3", time: 102, fields: sample.fields), now: 102)
        try database.append(record("0", time: 99, fields: sample.fields), now: 102)
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 102).records.map(\.id), ["3", "2"])
        XCTAssertThrowsError(try database.append(record("huge", time: 103, fields: ["payload": String(repeating: "x", count: 4096)]), now: 103))
        XCTAssertLessThanOrEqual(try database.read(category: nil, limit: 50, now: 103).bytes, bytes * 2)
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 103).total, 2)
        try database.clear()
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 103).total, 0)
    }
}
