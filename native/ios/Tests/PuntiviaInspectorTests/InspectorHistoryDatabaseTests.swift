import XCTest
import SQLite3
@testable import PuntiviaInspector

final class InspectorHistoryDatabaseTests: XCTestCase {
    func testHistorySecondsAndMillisecondsUseTheSameTimeBase() {
        let text = InspectorHistoryText(t: InspectorText(locale: Locale(identifier: "en_US")))
        let time: Int64 = 1_765_789_000_769
        let seconds = text.readingTime(time, precise: false)
        XCTAssertEqual(seconds.count, 8)
        XCTAssertEqual(text.readingTime(time, precise: true), seconds + ".769")
    }

    func testRelativeTimeWindowsAdvanceOnlyOnRefreshAndKeepTheirIdentity() {
        let now: Int64 = 1_765_789_000_000
        let snapshot = InspectorHistoryFilter(range: .hour, from: now - 3_600_000, ceiling: 19, requests: true)
        let next = snapshot.refreshed(at: now + 62_000)
        XCTAssertEqual(next.range, .hour)
        XCTAssertEqual(next.from, now - 3_600_000 + 62_000)
        XCTAssertTrue(next.requests)
        XCTAssertNil(next.ceiling)
        XCTAssertEqual(snapshot.ceiling, 19)
        XCTAssertEqual(snapshot.from, now - 3_600_000)
        let fixed = InspectorHistoryFilter(from: 100, until: 500).refreshed(at: now)
        XCTAssertEqual(fixed.from, 100)
        XCTAssertEqual(fixed.until, 500)
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 8 * 3600)!
        let today = InspectorHistoryFilter(range: .today)
        let midnight: Int64 = 86_400_000 - 28_800_000
        XCTAssertEqual(today.refreshed(at: midnight + 1234, calendar: calendar).from, midnight)
        XCTAssertEqual(today.refreshed(at: midnight - 1, calendar: calendar).from, midnight - 86_400_000)
        XCTAssertEqual(InspectorHistoryFilter(range: .day).refreshed(at: now).from, now - 86_400_000)
        XCTAssertNil(InspectorHistoryFilter(range: .all, from: 100).refreshed(at: now).from)
    }

    func testReviewKeepsRepeatedFixesAtTheirOriginalTimes() throws {
        var reader = try InspectorTrack.Reader(capacity: 10)
        let longitude = ["0","0","0","0.001","0.001","0","0","0","0","0.000000001"]
        let time = [0,30,60,70,130,140,200,220,225,235]
        for n in time.indices {
            let fields = ["session":"a","attempt": n < 7 ? "1" : "2","sequence":String(n+1),
                          "latitude":"0","longitude":longitude[n],"coordinateSystem":"wgs84",
                          "sampledAtMs":String(time[n]*1000)]
            try reader.accept(record("f" + String(n),time: Int64(n),fields: fields))
        }
        let track = try reader.finish()
        let playback = try XCTUnwrap(track.playback)
        XCTAssertFalse(track.singlePlace)
        XCTAssertEqual(track.measured,10)
        XCTAssertEqual(playback.durationMs,215000)
        XCTAssertEqual(track.repeated(at: 0,between: false),0...2)
        XCTAssertEqual(track.repeated(at: 2,between: false),0...2)
        XCTAssertNil(track.repeated(at: 2,between: true))
        XCTAssertEqual(try playback.frame(at: 59000).coordinate.longitude,0)
        XCTAssertEqual(try playback.frame(at: 65000).coordinate.longitude,0.0005,accuracy: 1e-9)
        XCTAssertEqual(track.repeated(at: 3,between: true),3...4)
        XCTAssertEqual(track.repeated(at: 5,between: false),5...6)
        XCTAssertEqual(track.repeated(at: 7,between: false),7...8)
        XCTAssertNil(track.repeated(at: 9,between: false))
        XCTAssertGreaterThan(try XCTUnwrap(track.distanceMeters),200)
    }

    private func observation(_ seq: Int, _ received: Int64, _ options: [String:String] = [:]) -> InspectorHistoryRecord {
        var fields = ["session":"a", "attempt":"1", "sequence":String(seq),
                      "latitude":"0", "longitude":"0", "coordinateSystem":"wgs84"]
        fields.merge(options) { _, value in value }
        let outcome = fields.removeValue(forKey: "outcome") ?? "fixAccepted"
        return record("fix" + String(seq), time: received, outcome: outcome, fields: fields)
    }

    private func review(_ rows: InspectorHistoryRecord...) throws -> InspectorTrack {
        var reader = try InspectorTrack.Reader(capacity: rows.count)
        for row in rows { try reader.accept(row) }
        return try reader.finish()
    }

    func testReviewAccountsForReplayCallbacksWithoutBreakingOrChangingTheClock() throws {
        let track = try review(observation(1,1000,["sampledAtMs":"100"]),
                               observation(2,1001,["outcome":"sampleOutOfOrder"]),
                               observation(3,1002,["outcome":"networkCacheReplay"]),
                               observation(4,1003,["outcome":"sampleTimeRepeated"]),
                               observation(5,3200,["sampledAtMs":"1600","longitude":"0.02","source":"GNSS"]))
        XCTAssertFalse(track.receiptTimeline)
        XCTAssertEqual(track.retained,5)
        XCTAssertEqual(track.measured,2)
        XCTAssertEqual(track.playback?.durationMs,1500)
        XCTAssertEqual(try track.playback?.frame(at: 750).interpolated,true)
        XCTAssertNil(try review(observation(1,0),observation(3,1,["outcome":"sampleTimeRepeated"]),
                                observation(4,2)).playback)
    }

    func testReviewSharesOneInstantOnlyForCoincidentObservations() throws {
        let track = try review(observation(1,0,["sampledAtMs":"50"]),
                               observation(2,500,["source":"GNSS"]),observation(3,500,["source":"NETWORK"]),
                               observation(4,60000,["longitude":"0.02"]))
        XCTAssertTrue(track.receiptTimeline)
        XCTAssertEqual(track.measured,4)
        XCTAssertEqual(track.playback?.durationMs,60000)
        XCTAssertEqual(track.lastStop(at: 500),2)
        XCTAssertEqual(track.stops[1].source,"GNSS")
        XCTAssertEqual(track.stops[2].source,"NETWORK")
        XCTAssertNil(try review(observation(1,500),observation(2,500,["longitude":"0.005"])).playback)
        let reversed = try review(observation(1,0,["sampledAtMs":"300"]),observation(2,100),
                                  observation(3,200,["sampledAtMs":"100"]),observation(4,300))
        XCTAssertEqual(reversed.sections,2)
        XCTAssertEqual(reversed.playback?.durationMs,200)
    }

    func testReviewClassifiesGaps() throws {
        let track = try review(observation(1,0),observation(2,1000),
                               observation(3,1500,["outcome":"providerUnavailable"]),
                               observation(4,3000,["longitude":"0.01"]),observation(5,4000,["longitude":"0.01"]))
        XCTAssertEqual(track.sections,2)
        XCTAssertEqual(track.measured,4)
        XCTAssertTrue(track.stops[2].gapBefore)
        XCTAssertEqual(track.distanceMeters,0)
        XCTAssertEqual(track.playback?.durationMs,2000)
        XCTAssertEqual(try track.playback?.frame(at: 1000).sampledAtMs,3000)
        XCTAssertEqual(try track.playback?.frame(at: 1000).interpolated,false)
        XCTAssertTrue(try review(observation(1,0),observation(2,1),observation(4,2,["outcome":"sampleOutOfOrder"]),
                                 observation(5,3),observation(6,4)).stops[2].gapBefore)
        XCTAssertFalse(try review(observation(1,0),observation(2,1),observation(3,2,["outcome":"providerFailed"]),
                                  observation(5,3),observation(6,4)).stops[2].gapBefore)
        XCTAssertFalse(try review(observation(1,0),observation(2,1),observation(4,1),
                                  observation(5,2)).stops[2].gapBefore)
        XCTAssertFalse(try review(observation(1,0),observation(2,1),observation(4,2),
                                  observation(6,4),observation(7,5)).stops[2].gapBefore)
        XCTAssertFalse(try review(observation(1,0),observation(2,1),observation(3,2,["attempt":"2"]),
                                  observation(4,3,["attempt":"2"])).stops[2].gapBefore)
    }

    func testReviewVerifiesFloorContinuity() throws {
        let a = observation(1,0,["buildingID":"a","floor":"1"])
        let b = observation(2,1,["buildingID":"a","floor":"1"])
        let c = observation(3,2,["buildingID":"a"])
        XCTAssertEqual(try review(a,b,c,observation(4,3,["buildingID":"a","floor":"1"])).sections,1)
        let change = try review(a,b,c,observation(4,3,["buildingID":"a","floor":"2"]),
                                observation(5,4,["buildingID":"a","floor":"2"]))
        XCTAssertEqual(change.sections,2)
        XCTAssertFalse(change.stops[2].gapBefore)
        XCTAssertFalse(try review(a,b,observation(4,3,["buildingID":"b","floor":"1"]),
                                  observation(5,4,["buildingID":"b","floor":"1"])).stops[2].gapBefore)
    }

    func testReviewSeparatesReceiptTimesFromSamplingTimes() throws {
        var reader = try InspectorTrack.Reader(capacity: 8)
        for n in 1...6 {
            var fields = ["session":"a", "attempt":"1", "sequence":String(n),
                          "coordinateSystem":"wgs84", "latitude":"0", "longitude":"0"]
            if n == 3 || n >= 5 { fields["sampledAtMs"] = String(n*10) }
            try reader.accept(record("r" + String(n), time: Int64(n*200), outcome: "fixAccepted", fields: fields))
            if n == 2 {
                let received = try reader.finish()
                XCTAssertTrue(received.receiptTimeline)
                XCTAssertTrue(received.singlePlace)
                XCTAssertEqual(received.measured,2)
                XCTAssertEqual(received.distanceMeters,0)
                XCTAssertEqual(received.playback?.durationMs, 200)
            }
        }
        let timed = try reader.finish()
        XCTAssertTrue(timed.receiptTimeline)
        XCTAssertEqual(timed.retained, 6)
        XCTAssertEqual(timed.measured, 6)
        XCTAssertEqual(timed.stops.first?.timeMs, 200)
        XCTAssertEqual(timed.playback?.durationMs, 1000)
    }

    func testPlaybackUsesRetainedRequestOrderAcrossPagesAndCutsMissingEdges() throws {
        let db = try InspectorHistoryDatabase(url: nil)
        var rows = [InspectorHistoryRecord]()
        for i in 0..<60 {
            let fields = ["session":"a", "attempt":i < 5 ? "1" : "2", "sequence":String(i < 8 ? i + 1 : i + 2),
                          "requestIDs":"a:request:1", "sampledAtMs":String(i * 1000), "coordinateSystem":"wgs84",
                          "latitude":"0", "longitude":"0", "accuracyMeters":"0", "source":"system", "floor":i < 10 ? "1" : "2"]
            rows.append(record("row" + String(i), time: 100, outcome: i == 2 ? "coordinateRejected" : "fixAccepted", fields: fields))
        }
        try db.append(rows, now: 100)
        let track = try db.track(request: "a:request:1", now: 101)
        XCTAssertEqual(track.retained, 60)
        XCTAssertEqual(track.measured, 59)
        XCTAssertEqual(track.sections, 5)
        XCTAssertEqual(track.playback?.durationMs, 54000)
        XCTAssertEqual(try track.playback?.frame(at: 1000).sampledAtMs, 3000)
        XCTAssertEqual(track.stops[1].timeMs, 1000)
        XCTAssertEqual(track.stops[1].progressMs, track.stops[2].progressMs)
        XCTAssertEqual(track.stops[1].section, 0)
        XCTAssertEqual(track.stops[2].section, 1)
        XCTAssertEqual(track.lastStop(at: 999), 0)
        XCTAssertEqual(track.lastStop(at: 1000), 2)
        XCTAssertEqual(track.stops.last?.progressMs, track.playback?.durationMs)
        XCTAssertEqual(track.stops.first?.accuracy, 0)
        XCTAssertEqual(track.stops.first?.source, "system")
        XCTAssertEqual(track.distanceMeters, 0)
        XCTAssertNil(try db.track(request: "b:request:1", now: 101).playback)
        XCTAssertNil(try db.track(request: "a:request:1", now: 700000000).playback)
        XCTAssertEqual(try db.track(request: "a:request:1", now: 101).retained, 60)
    }
    private func record(_ id: String, time: Int64, outcome: String = "fixAccepted", fields: [String: String] = [:]) -> InspectorHistoryRecord {
        InspectorHistoryRecord(id: id, receivedAtMs: time, outcome: outcome, fields: fields,
            arguments: ["fixture": "requested"], actual: ["fixture": "readback"])
    }
    func testTaskScopeKeepsCountsAndPagesIsolatedWithoutDuplicatingRecords() throws {
        let database = try InspectorHistoryDatabase(url: nil)
        try database.append([
            record("outside", time: 100),
            record("a1", time: 101, fields: ["backgroundTaskID": "a"]),
            record("a2", time: 102, outcome: "sampleOutOfOrder", fields: ["backgroundTaskID": "a"]),
            record("b1", time: 103, fields: ["backgroundTaskID": "b"])
        ], now: 103)
        let page = try database.read(category: nil, limit: 1, now: 103, task: "a")
        XCTAssertEqual(page.total, 2); XCTAssertEqual(page.records.map(\.id), ["a2"])
        XCTAssertEqual(try database.read(category: nil, limit: 1, offset: 1, now: 103, task: "a").records.map(\.id), ["a1"])
        XCTAssertEqual(try database.read(category: "discarded", limit: 50, now: 103, task: "a").records.map(\.id), ["a2"])
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 103, task: "missing").total, 0)
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 103).total, 4)
    }
    func testTaskMigrationPreservesLegacyRecords() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appendingPathComponent("legacy.sqlite")
        var legacy: OpaquePointer?
        XCTAssertEqual(sqlite3_open(file.path, &legacy), SQLITE_OK)
        XCTAssertEqual(sqlite3_exec(legacy, "CREATE TABLE observations (id TEXT PRIMARY KEY, received INTEGER NOT NULL, category TEXT NOT NULL, bytes INTEGER NOT NULL, payload TEXT NOT NULL)", nil, nil, nil), SQLITE_OK)
        let data = try JSONEncoder().encode(record("legacy", time: 100, fields: ["source":"system"]))
        let payload = String(decoding: data, as: UTF8.self).replacingOccurrences(of: "'", with: "''")
        XCTAssertEqual(sqlite3_exec(legacy, "INSERT INTO observations VALUES ('legacy',100,'accepted',\(data.count),'\(payload)')", nil, nil, nil), SQLITE_OK)
        XCTAssertEqual(sqlite3_exec(legacy, "ALTER TABLE observations ADD COLUMN source TEXT; ALTER TABLE observations ADD COLUMN outcome TEXT", nil, nil, nil), SQLITE_OK)
        sqlite3_close(legacy)
        let database = try InspectorHistoryDatabase(url: file)
        XCTAssertEqual(try database.read(filter: .init(source:"system",outcome:"fixAccepted"),now:100).records.map(\.id),["legacy"])
        try database.append(record("task", time: 101, fields: ["backgroundTaskID": "a"]), now: 101)
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 101).records.map(\.id), ["task", "legacy"])
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 101, task: "a").records.map(\.id), ["task"])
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
    func testOriginalReportLookupUsesIdentityAndHonorsRetention() throws {
        let db = try InspectorHistoryDatabase(url:nil,limits:.init(count:2,bytes:4096,ageMs:100))
        try db.append(record("older",time:50,outcome:"sampleOutOfOrder",fields:["sampledAtMs":"0"]),now:50)
        try db.append(record("other",time:51),now:51)
        let row = try XCTUnwrap(db.observation(id:"older",now:150))
        XCTAssertEqual(row.outcome,"sampleOutOfOrder")
        XCTAssertEqual(row.fields["sampledAtMs"],"0")
        XCTAssertEqual(row.actual["fixture"],"readback")
        XCTAssertNil(try db.observation(id:"older",now:151))
        XCTAssertNil(try db.observation(id:"not-saved",now:151))
        try db.append(record("new",time:151),now:151)
        XCTAssertNil(try db.observation(id:"older",now:151))
        XCTAssertEqual(try db.observation(id:"other",now:151)?.id,"other")
        try db.clear()
        XCTAssertNil(try db.observation(id:"other",now:151))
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
    func testTenThousandRecordsKeepFilteredPagesBoundedAcrossReopen() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appendingPathComponent("history.sqlite")
        var batch = [InspectorHistoryRecord]()
        let fields = ["payload": String(repeating: "x", count: 1200)]
        for index in 0..<10080 {
            let id = String(format: "%05d", index)
            let time = Int64(100000 + index / 2)
            let outcome = index % 3 == 0 ? "sampleOutOfOrder" : "fixAccepted"
            batch.append(record(id, time: time, outcome: outcome, fields: fields))
        }
        var database: InspectorHistoryDatabase? = try InspectorHistoryDatabase(url: file)
        try database!.append(batch, now: 110000); database = nil
        let reopened = try InspectorHistoryDatabase(url: file)
        let start = Date()
        let page = try reopened.read(category: nil, limit: 50, now: 110000)
        XCTAssertEqual(page.total, 10000); XCTAssertEqual(page.records.count, 50); XCTAssertEqual(page.records.first?.id, "10079")
        XCTAssertEqual(try reopened.read(category: nil, limit: 50, offset: 9950, now: 110000).records.last?.id, "00080")
        let filtered = try reopened.read(category: "discarded", limit: 50, offset: 3000, now: 110000)
        XCTAssertEqual(filtered.records.count, 50); XCTAssertTrue(filtered.records.allSatisfy { $0.category == "discarded" })
        try reopened.append(Array(batch.suffix(80)), now: 110000)
        let repeated = try reopened.read(category: nil, limit: 50, now: 110000)
        XCTAssertEqual(page.counts, repeated.counts); XCTAssertEqual(page.bytes, repeated.bytes)
        print("History 10k: read/deep-page/filter/deduplicate checks ms=\(Date().timeIntervalSince(start) * 1000)")
    }
    func testFailedBatchRollsBackEvictionsAndCachedSummary() throws {
        let database = try InspectorHistoryDatabase(url: nil, limits: .init(count: 2, bytes: 2048, ageMs: 100))
        try database.append([record("1", time: 100), record("2", time: 101)], now: 101)
        let before = try database.read(category: nil, limit: 50, now: 101)
        let huge = record("huge", time: 102, fields: ["payload": String(repeating: "x", count: 4096)])
        XCTAssertThrowsError(try database.append([record("3", time: 102), huge], now: 102))
        let after = try database.read(category: nil, limit: 50, now: 102)
        XCTAssertEqual(before.records.map(\.id), after.records.map(\.id))
        XCTAssertEqual(before.counts, after.counts); XCTAssertEqual(before.bytes, after.bytes)
        XCTAssertEqual(before.retentionRevision, after.retentionRevision)
        XCTAssertEqual(try XCTUnwrap(before.distribution).counts, try XCTUnwrap(after.distribution).counts)
        try database.append(record("3", time: 102), now: 102)
        XCTAssertEqual(try database.read(category: nil, limit: 50, now: 102).records.map(\.id), ["3", "2"])
    }

    func testCalendarPreviewKeepsTheSameEvidenceAsBothReaderModes() throws {
        let midnight = InspectorHistoryActivity.midnight(1_765_789_000_000)
        let now = midnight+3_600_000
        let db = try InspectorHistoryDatabase(url:nil)
        var runs = [InspectorHistoryRecord]()
        for id in ["overnight","receipt","stale","open","empty","after"] {
            var fields = ["recordKind":"request"]
            if id == "overnight" { fields["endedAtMs"] = String(now) }
            if id == "open" { fields["session"] = InspectorHistory.session }
            let start = id == "empty" ? midnight : id == "after" ? now : midnight-60_000
            runs.append(record(id,time:start,outcome:"active",fields:fields))
        }
        try db.saveRequests(runs,events:[],now:now)
        let fields = ["requestIDs":"overnight\nreceipt","source":"wifi"]
        try db.append([record("outside",time:midnight-1),record("shared",time:midnight,outcome:"sampleOutOfOrder",fields:fields),
                       record("solo",time:midnight+1),record("exclusive",time:now)],now:now)
        for filtered in [false,true] {
            let query = InspectorHistoryFilter(category:filtered ? "discarded" : nil,source:filtered ? "wifi" : nil,
                                               from:midnight,until:now)
            let activity = try db.activity(query,now:now)
            let span = InspectorHistoryActivity.Span(midnight,now)
            let count = activity.count(span)
            let page = try db.read(filter:query,now:now,requestOffset:0)
            XCTAssertEqual(count.requests,filtered ? 2 : 4)
            XCTAssertEqual(count.reports,filtered ? 1 : 2)
            XCTAssertEqual(page.reading?.total,count.requests)
            XCTAssertEqual(page.records.count,count.reports)
            XCTAssertNil(page.reading?.cards["stale"])
            XCTAssertEqual(activity.days.first?.bounds.from,midnight)
            XCTAssertEqual(activity.strip(span).reports,count.reports)
            XCTAssertEqual(query.refreshed(at:now+60_000).until,now)
        }
        XCTAssertEqual(InspectorHistoryFilter(range:.fiveMinutes).refreshed(at:now).from,now-300_000)
        XCTAssertEqual(InspectorHistoryFilter(range:.halfHour).refreshed(at:now).from,now-1_800_000)
    }

    func testShortChartPeriodsOpenWithContextWithoutChangingTheSelection() {
        let day = InspectorHistoryActivity.Span(0,86_400_000)
        for start: Int64 in [0,47_033_000,86_399_000] {
            let focus = InspectorHistoryActivity.Span(start,start+1000)
            let visible = day.context(focus)
            XCTAssertTrue(visible.from >= day.from && visible.from <= focus.from)
            XCTAssertTrue(visible.until <= day.until && visible.until >= focus.until)
            XCTAssertEqual(visible.until-visible.from,8000)
            XCTAssertEqual(visible.snap,1000)
            XCTAssertEqual(start,focus.from)
        }
        let midnight = InspectorHistoryActivity.midnight(1_765_789_000_000)
        let lastSecond = InspectorHistoryActivity.Span(midnight-1000,midnight)
        XCTAssertEqual(lastSecond.clock(start:true),"23:59:59")
        XCTAssertEqual(lastSecond.clock(start:false),"24:00:00")
        XCTAssertEqual(InspectorHistoryActivity.Span(midnight-60_000,midnight).clock(start:false),"24:00")
        XCTAssertEqual(day,day.context(day))
    }

    func testDayRailsUseLocalMidnightsAndCarryOnlyUnambiguousHours() throws {
        var calendar = Calendar(identifier:.gregorian)
        calendar.timeZone = try XCTUnwrap(TimeZone(identifier:"America/New_York"))
        for month in [3,11] {
            let date = try XCTUnwrap(calendar.date(from:DateComponents(year:2026,month:month,day:month == 3 ? 8 : 1,hour:12)))
            var data = InspectorHistoryActivity(captured:Int64(date.timeIntervalSince1970)*1000,age:604_800_000,byReport:false)
            data.finish(calendar:calendar)
            let today = data.days[0].bounds
            XCTAssertEqual(today.until-today.from,(month == 3 ? 23 : 25)*3_600_000)
            let yesterday = data.days[1].bounds, prior = data.days[2].bounds
            let slice = yesterday.adjust(left:true,time:yesterday.from+60_000,unit:yesterday.unit)
            XCTAssertEqual(today.selectingDay(previous:yesterday,selection:slice,extend:false).from,today.from)
            XCTAssertEqual(prior.selectingDay(previous:yesterday,selection:slice,extend:false).from,prior.from+60_000)
            XCTAssertEqual(today.selectingDay(previous:yesterday,selection:slice,extend:true).from,yesterday.from)
            XCTAssertEqual(yesterday.selectingDay(previous:today,selection:today,extend:true).until,today.until)
        }
    }

    func testSharedReportsKeepOneCountAndFullRequestContext() throws {
        let db = try InspectorHistoryDatabase(url:nil)
        var directory = [InspectorHistoryRecord]()
        for i in 1...4 {
            var fields = ["recordKind":"request","callbackCount": i == 1 ? "3" : i == 2 ? "1" : "0"]
            if i != 1 { fields["endedAtMs"] = i == 4 ? "97" : "101" }
            directory.append(record("r\(i)",time:Int64(90+i),outcome:i == 1 ? "active" : "failed",fields:fields))
        }
        try db.saveRequests(directory,events:[],now:102)
        var reports = [InspectorHistoryRecord]()
        for i in 1...3 {
            let fields = ["session":"test","attempt":"1","sequence":String(i),"latitude":"0","longitude":"0",
                          "coordinateSystem":"wgs84","requestIDs":i == 2 ? "r1\nr2" : "r1","source":i == 2 ? "wifi" : "gnss"]
            reports.append(record("sample\(i)",time:Int64(99+i),outcome:i == 2 ? "sampleOutOfOrder" : "fixAccepted",fields:fields))
        }
        reports.append(record("unlinked",time:103))
        try db.append(reports,now:103)
        let page = try db.read(filter:.init(),now:104,requestOffset:0)
        XCTAssertEqual(page.total,4)
        XCTAssertEqual(page.reading?.total,4)
        XCTAssertEqual(page.reading?.latest?.id,"unlinked")
        XCTAssertEqual(page.reading?.cards["r3"]?.retained,0)
        XCTAssertEqual(page.reading?.cards["r1"]?.samePosition,true)
        XCTAssertEqual(page.reading?.cards["r1"]?.preview.points,1)
        try db.saveRequests([record("r1",time:91,outcome:"completed",fields:directory[0].fields),
                             record("new",time:104,outcome:"active",fields:directory[0].fields)],events:[],now:104)
        try db.append(record("later",time:104,fields:reports[0].fields),now:104)
        let f = InspectorHistoryFilter(focus:.source("wifi"),category:"discarded",outcome:"sampleOutOfOrder",ceiling:page.ceiling)
        let focus = try db.read(filter:f,now:105,requestOffset:0,previous:page.reading)
        XCTAssertEqual(focus.total,1)
        XCTAssertEqual(focus.reading?.total,2)
        XCTAssertEqual(focus.reading?.latest?.id,"sample2")
        let card = try XCTUnwrap(focus.reading?.cards["r1"])
        XCTAssertEqual(card.request.outcome,"active")
        XCTAssertEqual(card.retained,3)
        XCTAssertEqual(card.accepted,2)
        XCTAssertEqual(focus.reading?.matches["r1"],1)
        let link = InspectorHistoryLink(f,open:try XCTUnwrap(page.reading).directory.open,anchor:"sample2")
        let parents = try db.evidence(reports[1],link:link,now:105)
        XCTAssertEqual(parents.map(\.id),["r2","r1"])
        XCTAssertEqual(parents.last?.request.outcome,"active")
        XCTAssertEqual(parents.map { $0.total.count },[1,3])
        XCTAssertEqual(parents.compactMap(\.anchorTime),[101,101])
        let proof = try XCTUnwrap(db.evidence(card.request,link:link,now:105).first)
        XCTAssertEqual(proof.anchorKind,"discarded")
        XCTAssertEqual(parents.first?.onlyTime,101)
        XCTAssertTrue(proof.hasDistribution)
        let open = InspectorRequestEvidence(card.request,link,
            receipts:[.init(time:101,kind:"discarded",match:true,anchor:true)],card:nil)
        XCTAssertFalse(open.hasDistribution)
        XCTAssertEqual(open.onlyTime,101)
        XCTAssertEqual(proof.card?.retained,3)
        XCTAssertEqual(proof.hits.count,1)
        XCTAssertEqual(proof.hits.skipped,1)
        XCTAssertEqual(proof.matches.reduce(0) { $0+$1.count },1)
        XCTAssertEqual(try db.read(filter:link.reports(for:"r1",matching:true),now:105).records.map(\.id),["sample2"])
        XCTAssertEqual(try db.read(filter:link.reports(for:"r1",matching:false),now:105).total,3)
        XCTAssertEqual(try db.track(request:"r1",now:105,ceiling:page.ceiling).retained,3)
        XCTAssertTrue(try db.evidence(reports[3],link:link,now:105).isEmpty)
        XCTAssertEqual(try db.evidence(directory[2],link:link,now:105).first?.total.count,0)
        let period = InspectorHistoryLink(.init(focus:.interval(100,102),from:101,until:104,ceiling:page.ceiling))
        XCTAssertEqual(try db.evidence(card.request,link:period,now:105).first?.hits.count,1)
        XCTAssertEqual(try db.read(filter:period.reports(for:"r1",matching:true),now:105).records.map(\.id),["sample2"])

        let resume = InspectorHistoryFilter(ceiling:page.ceiling)
        let next = try db.read(filter:resume,limit:2,offset:2,now:105,requestOffset:2,previous:focus.reading)
        XCTAssertEqual(next.reading?.latest?.id,"unlinked")
        XCTAssertEqual(next.reading?.rows.first?.id,"r2")
        XCTAssertEqual(next.reading?.total,4)
        XCTAssertEqual(next.newer,1)
        XCTAssertNil(try db.read(filter:resume,now:105,metadataOnly:true,requestOffset:0,previous:next.reading).reading)
        let scope = try db.read(filter:.init(from:100,until:102),now:105,requestOffset:0)
        XCTAssertEqual(scope.reading?.total,3)
        XCTAssertNotNil(scope.reading?.cards["r1"])
        XCTAssertNotNil(scope.reading?.cards["r3"])
        XCTAssertNil(scope.reading?.cards["r4"])
        XCTAssertEqual(try db.track(proof,now:105).retained,3)
        XCTAssertEqual(try db.requestSummary("r1",now:105)?.outcome,"completed")
        XCTAssertNil(try db.requestSummary("r1",now:2_000_000_000))
        try db.clear()
        XCTAssertNil(try db.requestSummary("r1",now:105))
        XCTAssertThrowsError(try db.track(proof,now:105)) {
            XCTAssertTrue($0 is InspectorHistoryDatabase.ReceiptsChanged)
        }
    }

    func testSingleArrivalNeedsAnObservedIntervalAndUpdatesAfterRetention() throws {
        let db = try InspectorHistoryDatabase(url:nil,limits:.init(count:1,bytes:8192,ageMs:1000))
        let start = ["recordKind":"request","callbackCount":"1"]
        let requests = ["100","180",nil].enumerated().map { index, end in
            var fields = start
            fields["endedAtMs"] = end
            return record("r"+String(index),time:100,outcome:end == nil ? "waiting" : "completed",fields:fields)
        }
        try db.saveRequests(requests,events:[],now:180)
        try db.append(record("one",time:120,fields:["requestIDs":"r0\nr1\nr2"]),now:180)
        let page = try db.read(filter:.init(),now:180,requestOffset:0)
        let reading = try XCTUnwrap(page.reading)
        XCTAssertNil(reading.cards["r0"]?.arrival)
        XCTAssertEqual(reading.cards["r1"]?.arrival,0.25)
        XCTAssertNil(reading.cards["r2"]?.arrival)
        try db.append(record("two",time:181),now:181)
        let updated = try db.read(filter:.init(ceiling:page.ceiling),now:181,requestOffset:0,previous:reading)
        let card = try XCTUnwrap(updated.reading?.cards["r1"])
        XCTAssertEqual(card.request.fields["callbackCount"],"1")
        XCTAssertEqual(card.retained,0)
        XCTAssertNil(card.arrival)
        XCTAssertNil(updated.reading?.latest)
    }

    func testFrozenBoundaryFiltersAndRequestMembership() throws {
        let db = try InspectorHistoryDatabase(url:nil)
        try db.append([record("a",time:100,fields:["source":"system","requestIDs":"r1\nr2","snapshotVersion":"1","address":"captured"]),
                       record("b",time:101,outcome:"sampleOutOfOrder",fields:["source":"system","requestIDs":"r2"]),record("c",time:102)],now:102)
        let initial = try db.read(filter:InspectorHistoryFilter(),now:102)
        try db.append(record("d",time:103),now:103)
        let frozen = try db.read(filter:InspectorHistoryFilter(ceiling:initial.ceiling),now:103)
        XCTAssertEqual(frozen.records.map(\.id),["c","b","a"]);XCTAssertEqual(frozen.newer,1)
        let linked = try db.read(filter:InspectorHistoryFilter(request:"r1"),now:103)
        XCTAssertEqual(linked.records.map(\.id),["a"]);XCTAssertEqual(linked.records[0].fields["address"],"captured")
        let filtered = try db.read(filter:InspectorHistoryFilter(category:"discarded",source:"system",outcome:"sampleOutOfOrder",from:101,until:102),now:103)
        XCTAssertEqual(filtered.records.map(\.id),["b"])
        XCTAssertTrue(try db.read(filter:InspectorHistoryFilter(request:"missing"),now:103).records.isEmpty)
    }
    func testJournalKeepsRunsWholeAndSeparatesIndependentEventsFromSharedRequests() throws {
        let db = try InspectorHistoryDatabase(url:nil)
        let a = record("a:request:1",time:100,outcome:"cancelled",fields:["recordKind":"request","session":"a","attemptKeys":"a:1\na:2"])
        let b = record("a:request:2",time:120,outcome:"failed",fields:["recordKind":"request","session":"a","attemptKeys":"a:1","callbackCount":"0"])
        let key = ["attemptKey":"a:1","attempt":"1"]
        var events = [record("start",time:100,outcome:"checkingPermission",fields:key)]
        for i in 0..<52 { events.append(record("retry\(i)",time:130+Int64(i),outcome:"singleRetry",fields:key)) }
        events.append(record("timeout",time:200,outcome:"firstFixTimeout",fields:["attemptKey":"a:1","attempt":"1","failure":"true","nativeCode":"506"]))
        events.append(record("stop",time:240,outcome:"providerStopped",fields:key))
        events.append(record("cancel",time:240,outcome:"requestCancelled",fields:key))
        events.append(record("again",time:250,outcome:"checkingPermission",fields:["attemptKey":"a:2","attempt":"2"]))
        events.append(record("stale",time:300,outcome:"watchStale",fields:["attemptKey":"b:1","attempt":"1"]))
        for i in 0..<2 {
            events.append(record("map\(i)",time:301+Int64(i),outcome:"mapAuthentication",
                fields:["attemptKey":"a:0","attempt":"0","nativeCode":"1506","failure":"true"]))
        }
        try db.saveRequests([a,b],events:events,now:310)
        let journal = try db.journal(now:320)
        var f = InspectorEventJournal.Filter()
        func select() -> InspectorEventJournal.Selection { journal.select(f) { $0.outcome } }
        let all = select()
        XCTAssertEqual(all.groups.count,5)
        XCTAssertEqual(all.independent,2)
        XCTAssertEqual(all.failures,3)
        XCTAssertNil(InspectorServiceRun.eventKey(record("bad",time:100,outcome:"checkingPermission",
                                                         fields:["attemptKey":"a:1","attempt":"2"])))
        XCTAssertEqual(all.events.count,60)
        XCTAssertEqual(all.groups[2].entry.run?.requests.count,0)
        let run = try XCTUnwrap(all.groups.last?.entry.run)
        XCTAssertEqual(run.events.count,56)
        XCTAssertEqual(run.current,-1)
        XCTAssertTrue(run.simultaneous(55))
        XCTAssertEqual(run.events[54].id,"cancel")
        XCTAssertEqual(run.requests.count,2)
        XCTAssertEqual(all.groupByEvent["start"],all.groupByEvent["stop"])
        f.kind = .shared
        XCTAssertEqual(select().groups.count,1)
        f.kind = .retry
        XCTAssertEqual(select().events.count,52)
        f.kind = .incomplete
        XCTAssertEqual(select().groups.count,2)
        f.kind = .stale
        XCTAssertEqual(select().events.count,1)
        f.kind = .failure
        f.search = "506"
        XCTAssertEqual(select().events.count,1)
        XCTAssertEqual(select().groups.first?.entry.events.count,56)
        f.kind = .all
        f.search = "FiRsTFiX"
        XCTAssertEqual(select().events.first?.id,"timeout")
        f.search = ""
        f.time.from = 190
        f.time.until = 200
        XCTAssertEqual(select().groups.count,1)
        XCTAssertTrue(select().events.isEmpty)
        XCTAssertEqual(journal.activity.count(.init(190,200)).requests,1)
        f.kind = .failure
        XCTAssertTrue(select().groups.isEmpty)
        f.time.from = 200
        f.time.until = 240
        XCTAssertEqual(select().events.count,1)
        XCTAssertTrue(try db.journal(now:800000000).entries.isEmpty)
        XCTAssertEqual(journal.entries.count,5)
    }

    func testServiceEventsStayWithTheirExactRunAcrossSharedAndRestartedRequests() throws {
        let db = try InspectorHistoryDatabase(url:nil)
        let current = record("a:request:2",time:125,outcome:"completed",fields:["recordKind":"request","session":"a",
            "attemptKeys":"a:1","startedAtMs":"125","endedAtMs":"126"])
        let restarting = record("a:request:1",time:99,outcome:"cancelled",fields:["recordKind":"request","session":"a",
            "attemptKeys":"a:11\na:1\na:1","startedAtMs":"99","endedAtMs":"251"])
        let other = record("b:request:2",time:125,outcome:"completed",fields:["recordKind":"request","session":"b","attemptKeys":"b:1"])
        let wrong = record("a:request:9",time:125,outcome:"completed",fields:["recordKind":"request","session":"a","attemptKeys":"a:10"])
        let start = record("start",time:100,outcome:"checkingPermission",fields:["attemptKey":"a:1","failure":"false"])
        let stop = record("stop",time:200,outcome:"providerStopped",fields:["attemptKey":"a:1"])
        let failure = record("problem",time:120,outcome:"firstFixTimeout",fields:["attemptKey":"a:1","failure":"true"])
        let independent = record("global",time:125,outcome:"authenticationFailed",fields:["attemptKey":"a:0","failure":"true"])
        let retry = record("retry",time:250,outcome:"providerStopped",fields:["attemptKey":"a:11"])
        try db.saveRequests([other,wrong,current,restarting],events:[stop,failure,start,independent,retry],now:260)
        let runs = try db.runs(current,open:[:],now:261)
        XCTAssertEqual(runs.count,1)
        let run = try XCTUnwrap(runs.first)
        XCTAssertEqual(run.requests.map(\.id),[restarting.id,current.id])
        XCTAssertEqual(run.current,1)
        XCTAssertEqual(run.events.map(\.id),["start","problem","stop"])
        XCTAssertEqual(run.failures,1)
        XCTAssertEqual(run.span(current),0.25...0.26)
        XCTAssertNil(run.span(restarting))
        XCTAssertEqual(try db.events(attemptKey:nil,now:261).count,5)
        let second = try db.runs(restarting,open:[:],now:261)
        XCTAssertEqual(second.map(\.id),["a:1","a:11"])
        XCTAssertNil(second.last?.duration)
        XCTAssertEqual(second.last?.events.map(\.id),["retry"])
        XCTAssertTrue(try db.runs(independent,open:[:],now:261).isEmpty)
        let active = record(restarting.id,time:99,outcome:"active",fields:["recordKind":"request","session":"a",
            "attemptKeys":"a:1","startedAtMs":"99"])
        let known = try XCTUnwrap(db.runs(current,open:[active.id:active],now:261).first)
        XCTAssertEqual(known.requests.first?.outcome,"active")
        XCTAssertNil(known.span(active))
        let expired = try XCTUnwrap(db.runs(current,open:[:],now:800000000).first)
        XCTAssertNil(expired.duration)
        XCTAssertEqual(expired.requests.count,1)
        XCTAssertTrue(expired.events.isEmpty)
    }

    func testRecoveryAttemptsStaySeparateAcrossBatchesAndAmbiguousClocksAreNotScaled() throws {
        let db = try InspectorHistoryDatabase(url:nil)
        let keys = (1...257).reversed().map { "a:\($0)" } + ["a:0","a:01","b:1","a:1"]
        let request = record("a:request:1",time:1,outcome:"cancelled",fields:["session":"a","recordKind":"request",
            "startedAtMs":"1","endedAtMs":"400","attemptKeys":keys.joined(separator:"\n")])
        let peer = record("a:request:2",time:100,outcome:"completed",fields:["session":"a","recordKind":"request",
            "startedAtMs":"100","endedAtMs":"120","attemptKeys":"a:257"])
        var events = [InspectorHistoryRecord]()
        for i in 0..<16 {
            let stage = i < 2 ? "checkingPermission" : i == 15 ? "providerStopped" : "joinedProvider"
            events.append(record("step\(i)",time:Int64(90+3*i),outcome:stage,fields:["attemptKey":"a:257","failure":"false"]))
        }
        try db.saveRequests([request,peer],events:events,now:401)
        let runs = try db.runs(request,open:[:],now:402)
        XCTAssertEqual(runs.count,257)
        XCTAssertEqual(runs.first?.id,"a:1")
        XCTAssertEqual(runs.first?.events.count,0)
        let last = try XCTUnwrap(runs.last)
        XCTAssertEqual(last.id,"a:257")
        XCTAssertEqual(last.events.count,16)
        XCTAssertEqual(last.events.last?.id,"step15")
        XCTAssertEqual(last.requests.count,2)
        XCTAssertNil(last.start)
        XCTAssertNil(last.span(peer))
    }

    func testRequestUpdateKeepsBoundaryAndTimeoutWithoutCallback() throws {
        let db = try InspectorHistoryDatabase(url:nil)
        func request(_ state:String)->InspectorHistoryRecord {
            record("r",time:100,outcome:state,fields:["recordKind":"request","callbackCount":"0","errorCode":"firstFixTimeout"])
        }
        try db.saveRequests([request("waiting")],events:[],now:100)
        let first = try db.read(filter:InspectorHistoryFilter(requests:true),now:100)
        try db.saveRequests([request("failed")],events:[record("event",time:102,outcome:"firstFixTimeout",fields:["attemptKey":"a"])],now:102)
        let last = try db.read(filter:InspectorHistoryFilter(ceiling:first.ceiling,requests:true),now:102)
        XCTAssertEqual(last.records.first?.outcome,"failed");XCTAssertEqual(last.newer,0)
        XCTAssertEqual(last.records.first?.fields["callbackCount"],"0")
        XCTAssertEqual(try db.events(attemptKey:"a",now:102).count,1)
        XCTAssertEqual(try db.read(filter:InspectorHistoryFilter(),now:102).total,0)
        let expired: Int64 = 103 + 7 * 24 * 60 * 60 * 1000
        XCTAssertEqual(try db.read(filter:InspectorHistoryFilter(requests:true),now:expired).total,0)
        XCTAssertTrue(try db.events(attemptKey:nil,now:expired).isEmpty)
    }
}
