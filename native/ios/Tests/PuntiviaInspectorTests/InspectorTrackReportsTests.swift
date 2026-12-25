import XCTest
@testable import PuntiviaInspector

final class InspectorTrackReportsTests: XCTestCase {
    private func append(_ reader: inout InspectorTrack.Reader,_ n: Int,_ outcome: String,
                        _ attempt: String,_ source: String,_ sampled: String?,_ received: Int64) throws {
        var fields = ["session":"watch","attempt":attempt,"sequence":String(n+80),
                      "latitude":"0","longitude":"0","coordinateSystem":"wgs84",
                      "source":source,"accuracyMeters":"0"]
        fields["sampledAtMs"] = sampled
        try reader.accept(.init(id:"row\(n)",receivedAtMs:received,outcome:outcome,fields:fields,arguments:[:],actual:[:]))
    }

    func testPlayablePointsAndAdoptionAreIndependent() throws {
        var reader = try InspectorTrack.Reader(capacity:10)
        try append(&reader,1,"fixAccepted","1","system",nil,1)
        try append(&reader,2,"fixAccepted","2","system",nil,2)
        try append(&reader,3,"sampleTimeRepeated","2","system","0",3)
        try append(&reader,4,"fixAccepted","2","system","5",4)
        try append(&reader,5,"providerUnavailable","2","system",nil,5)
        let track = try reader.finish()
        let r = track.reports
        XCTAssertEqual(track.retained,5)
        XCTAssertEqual(track.stops.map(\.report),[2,4])
        XCTAssertEqual((1...5).map { r.stop($0) },[nil,0,nil,1,nil])
        XCTAssertEqual(r[3].id,"row3")
        let counts = r.counts(1...5)
        XCTAssertEqual([counts.accepted,counts.discarded,counts.failed],[3,1,1])
        let pair = InspectorTrackReports.Interval(r[2],r[4])
        XCTAssertNil(pair.sampled)
        XCTAssertEqual(pair.received,2)
        XCTAssertEqual(r[3].sampled,0)
        XCTAssertEqual(r[3].accuracy,0)
    }

    @MainActor func testZeroMissingAndReversedClocksSurviveWithoutPlayback() throws {
        var reader = try InspectorTrack.Reader(capacity:8)
        try append(&reader,1,"fixAccepted","1","system","300",400)
        try append(&reader,2,"sampleOutOfOrder","1","system","200",400)
        try append(&reader,3,"sampleTimeRepeated","1","system","200",390)
        try append(&reader,4,"networkCacheReplay","1","system","invalid",401)
        let track = try reader.finish()
        XCTAssertNil(track.playback)
        let r = track.reports
        XCTAssertEqual(r.count,4)
        let a = InspectorTrackReports.Interval(r[1],r[2]), b = InspectorTrackReports.Interval(r[2],r[3])
        XCTAssertEqual(a.sampled,-100)
        XCTAssertEqual(a.received,0)
        XCTAssertEqual(b.sampled,0)
        XCTAssertEqual(b.received,-10)
        XCTAssertNil(r[4].sampled)
        XCTAssertEqual(InspectorReportSheet.interval(b.received),"−0.010 s")
    }

    func testMidnightUsesCalendarDaysForBothClocks() throws {
        var reader = try InspectorTrack.Reader(capacity:4)
        try append(&reader,1,"fixAccepted","1","system","0",100)
        try append(&reader,2,"sampleOutOfOrder","1","system","100",86400000)
        try append(&reader,3,"fixAccepted","1","system",nil,86400001)
        let reports = try reader.finish().reports
        var calendar = Calendar(identifier:.gregorian)
        calendar.timeZone = try XCTUnwrap(TimeZone(secondsFromGMT:0))
        XCTAssertFalse(reports.spansDays(1...1,calendar:calendar))
        XCTAssertTrue(reports.spansDays(1...2,calendar:calendar))
        XCTAssertTrue(reports.spansDays(2...2,calendar:calendar))
        XCTAssertFalse(reports.spansDays(3...3,calendar:calendar))
    }

    func testRunsRespectPageAttemptSourceAndOutcomeBoundaries() throws {
        var reader = try InspectorTrack.Reader(capacity:10000)
        for n in 1...10000 {
            try append(&reader,n,n==10 ? "networkCacheReplay" : "sampleOutOfOrder",n<4 ? "1" : "2",
                       n<7 ? "wifi" : "network",nil,Int64(n))
        }
        let r = try reader.finish().reports
        let all = 1...r.count
        XCTAssertEqual(r.rows(r.page(all,index:0)),[1...3,4...6,7...9,10...10,11...24])
        var cursor = 1
        for page in 0...((r.count-1)/InspectorTrackReports.pageSize) {
            let slice = r.page(all,index:page)
            XCTAssertEqual(cursor,slice.lowerBound)
            XCTAssertLessThanOrEqual(slice.count,InspectorTrackReports.pageSize)
            for row in r.rows(slice) {
                XCTAssertEqual(cursor,row.lowerBound)
                cursor = row.upperBound+1
            }
        }
        XCTAssertEqual(10001,cursor)
        XCTAssertEqual(10000,r.counts(all).discarded)
    }
}
