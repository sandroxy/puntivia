import XCTest
@testable import PuntiviaInspector

final class InspectorRecordingTests: XCTestCase {
    private func append(_ data: InspectorRecording.Capture, _ review: inout InspectorTrack.Reader,
                        _ index: Int, _ outcome: String, _ longitude: Double, _ sampled: Int64?, _ floor: String? = nil) throws {
        var fields = ["session":"session","attempt":"3","sequence":String(index),"latitude":"31",
                      "longitude":String(longitude),"coordinateSystem":"wgs84"]
        fields["floor"] = floor
        fields["sampledAtMs"] = sampled.map(String.init)
        let row = InspectorHistoryRecord(id:"id\(index)",receivedAtMs:1000*Int64(index),outcome:outcome,
                                         fields:fields,arguments:[:],actual:[:])
        try data.append(row)
        try review.accept(row)
    }

    func testRepeatedTimestampIsNotAnInterval() throws {
        let data = try InspectorRecording.Capture(capacity:10)
        var review = try InspectorTrack.Reader(capacity:10)
        data.begin(0,wall:500,timeout:nil)
        try append(data,&review,1,"fixAccepted",120,500)
        try append(data,&review,2,"fixAccepted",120,500)
        XCTAssertEqual(data.sections,0)
        XCTAssertNil(data.path.last?.distance)
        try append(data,&review,3,"fixAccepted",120,600)
        XCTAssertEqual(data.sections,1)
        XCTAssertEqual(data.path.last?.distance,0)
    }

    func testReportsAndWatchSpansHaveDifferentBoundaries() throws {
        let data = try InspectorRecording.Capture(capacity:10)
        var review = try InspectorTrack.Reader(capacity:10)
        data.begin(0.1,wall:500,timeout:1000)
        try append(data,&review,1,"fixAccepted",120,500)
        XCTAssertNil(data.path.last?.distance)
        XCTAssertTrue(data.fresh(1499))
        XCTAssertFalse(data.fresh(1500))
        try append(data,&review,2,"sampleOutOfOrder",125,100)
        try append(data,&review,3,"fixAccepted",120,2500)
        XCTAssertEqual(data.path.last?.distance,0)
        try append(data,&review,4,"providerUnavailable",0,nil)
        try append(data,&review,5,"fixAccepted",120.01,4500)
        XCTAssertEqual(data.path[2].link,.gap)
        XCTAssertEqual(data.path.last?.distance,0)
        data.pause(5.6,wall:5500)
        data.begin(6,wall:5900,timeout:nil)
        review.startSection()
        XCTAssertNil(data.latest)
        XCTAssertEqual(data.pauses,[5500...5900])
        try append(data,&review,6,"fixAccepted",121,5600)
        try append(data,&review,7,"fixAccepted",121.0001,6800)
        data.pause(7.6,wall:7500)
        XCTAssertEqual(data.accumulated,7.1,accuracy:0.0001)
        XCTAssertEqual(data.path[3].link,.separate)
        XCTAssertEqual(data.reports.count,7)
        XCTAssertEqual(data.discarded,1)
        XCTAssertEqual(data.errors,1)
        XCTAssertEqual(data.path.count,5)
        XCTAssertEqual(try review.finish().sections,data.sections)
        let length = try XCTUnwrap(data.path.last?.distance)
        XCTAssertEqual(try review.finish().distanceMeters,length)
        XCTAssertTrue(length > 9 && length < 10)
    }

    func testMissingFloorAndLateClockChangeMatchReviewOnEveryPrefix() throws {
        let data = try InspectorRecording.Capture(capacity:10)
        var review = try InspectorTrack.Reader(capacity:10)
        data.begin(0,wall:0,timeout:nil)
        let times: [Int64?] = [100,200,300,300,100,600,nil,580,900]
        let floors = ["1",nil,"1","1","1","1","1","1","2"]
        for i in times.indices {
            try append(data,&review,i+1,"fixAccepted",120+0.001*Double(i),times[i],floors[i])
            XCTAssertEqual(try review.finish().distanceMeters,data.path.last?.distance)
            if i == 1 { XCTAssertNil(data.path.last?.distance) }
            if i == 2 { XCTAssertGreaterThan(try XCTUnwrap(data.path.last?.distance),180) }
        }
        XCTAssertEqual(data.path[7].link,.separate)
        XCTAssertEqual(data.path[8].link,.separate)
    }

    func testLongRecordingPreservesSwitchbacksAndRealDrift() throws {
        let data = try InspectorRecording.Capture(capacity:10000)
        var review = try InspectorTrack.Reader(capacity:10000)
        data.begin(0,wall:0,timeout:nil)
        for i in 1...10000 {
            let longitude = 120 + sin(Double(i)/80.0)*0.003 + (i%400 == 0 ? 0.002 : 0)
            try append(data,&review,i,i%11 == 0 ? "networkCacheReplay" : "fixAccepted",longitude,Int64(i)*1000)
        }
        XCTAssertEqual(data.reports.count,10000)
        XCTAssertEqual(data.discarded,909)
        XCTAssertEqual(try review.finish().distanceMeters,data.path.last?.distance)
    }
}
