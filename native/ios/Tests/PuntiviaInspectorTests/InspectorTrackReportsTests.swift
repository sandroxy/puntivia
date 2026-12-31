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

    func testMarkedMetricsUseTheVisibleReadingAndRejectAReplacedReport() throws {
        var reader = try InspectorTrack.Reader(capacity:46)
        for i in 1...46 {
            try append(&reader,i,(24...26).contains(i) ? "networkCacheReplay" : "fixAccepted",
                       "1",i<27 ? "wifi" : "network",String(i*1000),Int64(i*1000))
        }
        let track = try reader.finish()
        var focus = InspectorTrackProfile.Focus(track:track)
        focus.compare(.changed,at:23)
        for metric: InspectorTrackProfile.Metric in [.spacing,.accuracy,.intervals,.speed,.sources] {
            focus.metric = metric
            for alternate in [false,true] {
                focus.clock = alternate ? .sampled : .received
                focus.speed = alternate ? .between : .reported
                focus.isolated = metric == .sources && alternate
                let mark = try XCTUnwrap(InspectorReviewMark.analysis(focus))
                XCTAssertEqual(mark.span,focus.singlePoint ? 27...27 : 23...27)
                let restored = try XCTUnwrap(mark.resolve(in:track)?.focus)
                XCTAssertEqual(restored.metric,metric)
                XCTAssertEqual(restored.point,23)
                XCTAssertTrue(mark.matches(try XCTUnwrap(InspectorReviewMark.analysis(restored))))
                let replaced = InspectorReviewMark(id:mark.id,reading:mark.reading,first:mark.first,last:mark.last,
                                                   startID:"changed",endID:mark.endID,frame:nil,name:"")
                XCTAssertNil(replaced.resolve(in:track))
            }
        }
    }

    func testIntervalClocksUseTheSamePlayableEndpointsAcrossDiscardedReports() throws {
        var reader = try InspectorTrack.Reader(capacity:8)
        try append(&reader,1,"fixAccepted","1","network","1000",1100)
        try append(&reader,2,"sampleTimeRepeated","1","network","1000",1900)
        try append(&reader,3,"fixAccepted","1","network","3000",3042)
        try append(&reader,4,"fixAccepted","1","wifi",nil,4100)
        try append(&reader,5,"fixAccepted","1","wifi","5000",5299)
        try append(&reader,6,"providerUnavailable","1","wifi",nil,7900)
        try append(&reader,7,"fixAccepted","1","wifi","9000",9100)
        try append(&reader,8,"fixAccepted","1","wifi","10001",10100)
        let track = try reader.finish(), data = track.profile.intervals
        XCTAssertTrue(track.receiptTimeline)
        XCTAssertEqual(data.sampled.values,[2000,nil,nil,1001])
        XCTAssertEqual(data.received.values,[1942,1058,1199,1000])
        XCTAssertEqual(data.sampled.medianMs,1501)
        XCTAssertEqual(data.received.medianMs,1129)
        XCTAssertEqual(data.sampled.count,2)
        XCTAssertEqual(data.ceilingMs,2000)
        var focus = InspectorTrackProfile.Focus(track:track)
        focus.compare(.changed,at:0)
        XCTAssertEqual(focus.pair?.end,2)
        focus.metric = .intervals
        XCTAssertEqual(focus.selection,1)
        XCTAssertEqual(focus.clock,.received)
        focus.clock = .sampled
        XCTAssertEqual(focus.displayedPair?.end,2)
        focus.select(try XCTUnwrap(data.sampled.longest))
        XCTAssertEqual(focus.filter,.all)
        XCTAssertEqual(focus.point,1)
        XCTAssertEqual(track.stops[focus.point].report,3)
        focus.select(3)
        XCTAssertEqual(focus.point,5)
    }

    func testIntervalBinsKeepZeroAndIgnoreReversalsForScaleAndStatistics() throws {
        var reader = try InspectorTrack.Reader(capacity:5)
        try append(&reader,1,"fixAccepted","1","network","100",500)
        try append(&reader,2,"fixAccepted","1","network","100",500)
        try append(&reader,3,"fixAccepted","1","network","110",480)
        try append(&reader,4,"fixAccepted","1","network","120",505)
        try append(&reader,5,"fixAccepted","1","network","130",530)
        let track = try reader.finish(), data = track.profile.intervals
        XCTAssertFalse(track.receiptTimeline)
        XCTAssertEqual(data.received.values,[0,-20,25,25])
        XCTAssertEqual(data.received.reversed,1)
        XCTAssertEqual(data.received.count,3)
        XCTAssertEqual(data.received.medianMs,25)
        XCTAssertEqual(data.received.longest,2)
        XCTAssertEqual(data.ceilingMs,25)
        XCTAssertEqual(data.received.columns(track.profile.all.pairs,width:1,duration:30),[0,2])
        let empty = InspectorTrackIntervals.Readings([nil,-1])
        XCTAssertNil(empty.medianMs)
        XCTAssertNil(empty.maximum)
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

    func testFocusSpansRealReceiptsAcrossTheDefaultPageBreak() throws {
        var reader = try InspectorTrack.Reader(capacity:46)
        for n in 1...46 {
            let outcome = (24...26).contains(n) ? "networkCacheReplay" : "fixAccepted"
            try append(&reader,n,outcome,"1","network",String(n*1000),Int64(n*1000))
        }
        let reports = try reader.finish().reports, focus = 23...27
        XCTAssertEqual(reports.stop(23),22)
        XCTAssertNil(reports.stop(24))
        XCTAssertEqual(reports.stop(27),23)
        let pages = InspectorTrackReports.Pages(1...reports.count,focus:focus)
        let page = pages.at(pages.index(focus.lowerBound))
        XCTAssertEqual(page.lowerBound,23)
        XCTAssertTrue(page.contains(focus.upperBound))
        XCTAssertEqual(Array(reports.rows(page,focus:focus).prefix(3)),[23...23,24...26,27...27])
        XCTAssertEqual(reports[27].id,"row27")
        XCTAssertEqual(reports.counts(focus).discarded,3)
    }

    func testAnchoredPagesRetainEveryReceiptAndEachShortSpan() {
        for count in [1,2,23,24,25,46,117,1182,10000] {
            for first in [1,min(23,count),min(24,count),max(1,count-4),count] {
                let focus = first...min(first+4,count)
                let pages = InspectorTrackReports.Pages(1...count,focus:focus)
                XCTAssertEqual(pages.index(first),pages.index(focus.upperBound))
                var next = 1
                for i in 0..<pages.count {
                    let page = pages.at(i)
                    XCTAssertEqual(next,page.lowerBound)
                    XCTAssertLessThanOrEqual(page.count,InspectorTrackReports.pageSize)
                    XCTAssertEqual(i,pages.index(page.lowerBound))
                    XCTAssertEqual(i,pages.index(page.upperBound))
                    next = page.upperBound+1
                }
                XCTAssertEqual(next,count+1)
            }
        }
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
        XCTAssertEqual(r.rows(11...24,focus:15...19),[11...14,15...19,20...24])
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
