import XCTest
@testable import PuntiviaInspector

final class InspectorTrackSpeedsTests: XCTestCase {
    private func read(_ rows: [(String?,String?,String,String)]) throws -> InspectorTrack {
        var reader = try InspectorTrack.Reader(capacity:rows.count)
        for (n,row) in rows.enumerated() {
            let (sample,speed,longitude,outcome) = row
            var f = ["session":"watch","attempt":"1","sequence":String(n+1),"latitude":"0",
                     "longitude":longitude,"coordinateSystem":"wgs84","accuracyMeters":"1","source":"wifi"]
            f["sampledAtMs"] = sample
            f["speedMetersPerSecond"] = speed
            try reader.accept(.init(id:"r\(n)",receivedAtMs:Int64(10000+n*450),outcome:outcome,fields:f,arguments:[:],actual:[:]))
        }
        return try reader.finish()
    }

    func testOriginalSamplesAndUnbrokenPairsIgnoreRejectedValuesAndReceiptTime() throws {
        let track = try read([("1000","0","0","fixAccepted"),("1000","90","1","sampleTimeRepeated"),
                              ("3000","2","0.0001","fixAccepted"),("4000",nil,"0.0001","fixAccepted"),
                              (nil,"-1","0.01","fixAccepted"),("6000","nan","0.02","fixAccepted"),
                              (nil,nil,"0.1","providerUnavailable"),("7000","3","0.03","fixAccepted"),
                              ("8000","1","0.0301","fixAccepted")])
        let s = track.profile.speeds, pairs = track.profile.all.pairs
        XCTAssertTrue(track.receiptTimeline)
        XCTAssertEqual(s.reported.values,[0,2,nil,nil,nil,3,1])
        XCTAssertEqual(s.reported.zeros,1)
        XCTAssertEqual(s.reported.median,1.5)
        XCTAssertEqual(s.reported.peak,5)
        XCTAssertEqual(pairs.count,5)
        XCTAssertEqual(s.between.values,[pairs[0].meters/2,0,nil,nil,pairs[4].meters])
        XCTAssertEqual(s.between.zeros,1)
        XCTAssertEqual(s.between.peak,4)
        XCTAssertEqual(s.ceiling,pairs[4].meters)
        XCTAssertEqual(s.average,(pairs[0].meters+pairs[4].meters)/4)
        var focus = InspectorTrackProfile.Focus(track:track)
        focus.compare(.all,at:1)
        focus.metric = .speed
        XCTAssertTrue(focus.singlePoint)
        for point in [0,1,5,6] {
            focus.speed = .reported
            focus.select(point)
            XCTAssertEqual(focus.selection,point)
            focus.speed = .between
            XCTAssertEqual(focus.displayedPair?.end,point < 5 ? 1 : 6)
            XCTAssertEqual(focus.point,point)
        }
    }

    func testMissingSpeedCanStillHaveAZeroEstimate() throws {
        let track = try read([("100",nil,"0","fixAccepted"),("110",nil,"0","fixAccepted")])
        XCTAssertEqual(InspectorTrackProfile.Focus(track:track).speed,.between)
        XCTAssertNil(track.profile.speeds.reported.peak)
        XCTAssertEqual(track.profile.speeds.between.values,[0])
        XCTAssertEqual(track.profile.speeds.average,0)
        let unknown = try read([(nil,"1","0","fixAccepted"),(nil,"0","0","fixAccepted")])
        XCTAssertNil(unknown.profile.speeds.average)
        XCTAssertEqual(unknown.profile.speeds.between.values,[nil])
    }

    func testEqualSampleTimesKeepBothReadingsButCannotTimeAnEdge() throws {
        let track = try read([("100","0","0","fixAccepted"),("100","2","0","fixAccepted"),
                              ("500","1","0","fixAccepted")])
        let data = track.profile.speeds
        XCTAssertEqual(data.reported.values,[0,2,1])
        XCTAssertEqual(data.between.values,[nil,0])
        XCTAssertEqual(data.seconds,0.4)
        XCTAssertEqual(InspectorTrackSpeeds.format(0.003),"<0.01 m/s")
        XCTAssertEqual(InspectorTrackSpeeds.format(0),"0 m/s")
    }

    func testDenseColumnsRetainAnActualPeakAndDistinguishMissingFromZero() {
        var values = [Double?](repeating:nil,count:10000)
        values[5] = 0
        values[9996] = 17
        values[9998] = 2
        let bins = InspectorTrackSpeeds.Readings(values).columns(width:250,duration:9999) { Int64($0) }
        XCTAssertEqual(bins[0],5)
        XCTAssertEqual(bins[250],9996)
    }
}
