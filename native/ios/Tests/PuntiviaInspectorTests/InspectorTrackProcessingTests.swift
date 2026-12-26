import XCTest
import UIKit
@testable import PuntiviaInspector

final class InspectorTrackProcessingTests: XCTestCase {
    typealias Result = InspectorTrackProcessing
    private func read(_ points: String...) throws -> InspectorTrack {
        var reader = try InspectorTrack.Reader(capacity:points.count)
        for (i,item) in points.enumerated() {
            let data = item.components(separatedBy:" ")
            var f = ["session":"watch","attempt":"1","sequence":String(i+1)]
            let outcome = item == "old" ? "sampleTimeRepeated" : item == "gap" ? "providerUnavailable" : "fixAccepted"
            if data.count > 1 {
                f["coordinateSystem"] = "wgs84"
                f["latitude"] = "0"
                f["longitude"] = data[0]
                if data[1] != "-" { f["sampledAtMs"] = data[1] }
                if data.count > 2 { f["accuracyMeters"] = data[2] }
            }
            try reader.accept(.init(id:"r\(i)",receivedAtMs:Int64(10000+i*550),outcome:outcome,fields:f,arguments:[:],actual:[:]))
        }
        return try reader.finish()
    }

    func testLimitsHaveUnitsAndMissingIsNotZero() throws {
        for s in ["-1","1e2","NaN","1.2.3","Infinity","."] {
            for rule in Result.Rule.allCases { XCTAssertFalse(rule.accepts(s)) }
        }
        XCTAssertFalse(Result.Rule.gap.accepts("0.0001"))
        XCTAssertFalse(Result.Rule.gap.accepts("0"))
        XCTAssertFalse(Result.Rule.gap.accepts("9223372036854775.808"))
        XCTAssertTrue(Result.Rule.accuracy.accepts("0"))
        XCTAssertFalse(Result.Rule.speed.accepts("0"))
        XCTAssertEqual(try Result.Rules(gap:".001").policy().maxGapMs,1)
        XCTAssertEqual(try Result.Rules(gap:"12.345").policy().maxGapMs,12345)
        XCTAssertEqual(Result.Rules().count,0)
    }

    func testOnlyTheFollowingFixCanConfirmAShortcut() throws {
        let track = try read("0 0","old",".002 1000",".00002 2000",".00003 3000")
        let result = try Result(track,rules:.init(gap:"2",speed:"5"))
        XCTAssertEqual(result.changes,[1])
        XCTAssertEqual(result.effects[1],.spike)
        XCTAssertEqual(track.stops[1].report,3)
        XCTAssertEqual(result.from,[nil,nil,0,2])
        XCTAssertEqual(result.durationMs,3000)
        XCTAssertEqual(try XCTUnwrap(result.meters),3.34,accuracy:0.02)
        XCTAssertEqual(result.sections,1)
        XCTAssertEqual(result.retained,3)
        XCTAssertEqual(result.singles,0)
        XCTAssertGreaterThan(try XCTUnwrap(track.distanceMeters),400)
        XCTAssertEqual(result.nearest(0.34),1)
        XCTAssertEqual(result.nextChange(after:1),1)
        let reset = try Result(track)
        XCTAssertTrue(reset.changes.isEmpty)
        XCTAssertEqual(track.distanceMeters,reset.meters)
        XCTAssertEqual(reset.retained,4)
        XCTAssertEqual(track.measured,4)
        XCTAssertEqual(track.retained,5)
    }

    func testNoBridgeWhenOuterGapIsTooLongOrSuccessorIsMissing() throws {
        let track = try read("0 0",".002 1000",".00002 2000","gap","0 2000",".002 3000")
        let result = try Result(track,rules:.init(gap:"1",speed:"5"))
        XCTAssertEqual(result.changes,[1,2,4])
        XCTAssertEqual(result.effects[1],.speedBreak)
        XCTAssertEqual(result.effects[4],.speedBreak)
        XCTAssertEqual(result.singles,5)
        XCTAssertNil(result.meters)
        XCTAssertNil(result.durationMs)
        let withoutGap = try Result(track,rules:.init(speed:"5"))
        XCTAssertEqual(withoutGap.from,[nil,nil,0,nil,nil])
        XCTAssertEqual(withoutGap.effects[4],.speedBreak)
        XCTAssertEqual(withoutGap.durationMs,2000)
    }

    func testReceiptOnlyAllowsAccuracyAndPreservesUnassessedEdges() throws {
        let track = try read("0 - 0","0 - 0","0 -","0 - 4")
        XCTAssertThrowsError(try Result(track,rules:.init(gap:"1")))
        let result = try Result(track,rules:.init(accuracy:"0"))
        XCTAssertEqual(result.effects[2],.accuracyUnknown)
        XCTAssertEqual(result.effects[3],.poorAccuracy)
        XCTAssertEqual(result.retained,2)
        XCTAssertEqual(result.meters,0)
        XCTAssertEqual(result.durationMs,550)
        XCTAssertEqual(result.timedEdges,0)
    }

    func testMixedClocksPreserveOrderWithoutBorrowingReceiptIntervals() throws {
        let track = try read("0 1000",".01 -",".02 2000",".02 4001",".02 5001")
        let result = try Result(track,rules:.init(gap:"1",speed:"1"))
        XCTAssertEqual(result.timedEdges,2)
        XCTAssertEqual(result.effects[3],.gap)
        XCTAssertTrue(result.unchecked(1))
        XCTAssertTrue(result.unchecked(2))
        XCTAssertEqual(result.from,[nil,0,1,nil,3])
        XCTAssertEqual(result.sections,2)
        XCTAssertEqual(result.durationMs,1650)
    }

    func testCoincidentObservationsAndOriginalCutsRemainAddressable() throws {
        let track = try read("0 0 0","0 0 2","0 1000 0","gap","0 1000 0","0 2000 0")
        let result = try Result(track,rules:.init(gap:"1",accuracy:"0",speed:"1"))
        XCTAssertEqual(track.measured,5)
        XCTAssertEqual(result.timedEdges,2)
        XCTAssertEqual(result.singles,2)
        XCTAssertEqual(result.sections,1)
        XCTAssertEqual(result.meters,0)
        XCTAssertEqual(result.from,[nil,nil,nil,nil,3])
        XCTAssertEqual(result.retained,4)
        XCTAssertEqual(try Result(track).sections,2)
    }

    func testExcludedSuccessorCannotBeEvidenceForAShortcut() throws {
        let track = try read("0 0 5","old",".002 1000 5",".00001 2000 55",".00002 3000 5",".00003 4000 5")
        let result = try Result(track,rules:.init(accuracy:"5",speed:"4"))
        XCTAssertEqual(result.effects,[.kept,.speedBreak,.poorAccuracy,.kept,.kept])
        XCTAssertEqual(result.from,[nil,nil,nil,nil,3])
        XCTAssertEqual(result.scope(at:1),1...3)
        XCTAssertEqual(result.scope(at:2),4...4)
        XCTAssertEqual(result.nextChange(after:2),1)
        XCTAssertEqual(result.durationMs,1000)
        XCTAssertEqual(result.singles,2)
        let filtered = try Result(track,rules:.init(accuracy:"0"))
        XCTAssertEqual(filtered.retained,0)
        XCTAssertEqual(filtered.sections,0)
        XCTAssertNil(filtered.durationMs)
        XCTAssertNil(filtered.meters)
        XCTAssertEqual(try Result(track).retained,5)
    }

    func testSpikeEvidenceIncludesUnusedReportsAndTheReturn() throws {
        let track = try read("0 1000","old",".002 2000","old",".00002 3000")
        let result = try Result(track,rules:.init(speed:"3"))
        XCTAssertEqual(result.scope(at:1),1...5)
        XCTAssertEqual(result.scope(at:2),1...5)
        XCTAssertEqual(result.nearest(-1),0)
        XCTAssertEqual(result.nearest(2),2)
        XCTAssertThrowsError(try Result(read("0 1000")))
    }

    @MainActor func testComparisonKeepsSelectedOriginalAndFitsTheSameViewport() throws {
        var reader = try InspectorTrack.Reader(capacity:250)
        for i in 1...246 {
            let fields = ["session":"watch","attempt":"1","sequence":String(i),"coordinateSystem":"wgs84",
                          "latitude":"0","longitude":"0","accuracyMeters":"9"]
            try reader.accept(.init(id:String(i),receivedAtMs:Int64(i*700),outcome:"fixAccepted",
                                    fields:fields,arguments:[:],actual:[:]))
        }
        let track = try reader.finish(), original = try Result(track)
        let excluded = try Result(track,rules:.init(accuracy:"0"))
        for language in ["en","zh-Hans"] {
            let panel = InspectorTrackComparison(original,t:InspectorText(locale:Locale(identifier:language)))
            var seeks = [Int]()
            panel.change = { _,_,i,seek in if seek { seeks.append(i) } }
            panel.enter(at:122)
            func button(_ id: String) throws -> UIButton {
                try XCTUnwrap(panel.subviews.first { $0.accessibilityIdentifier == "puntivia.track"+id } as? UIButton)
            }
            let jump = try button("Change")
            XCTAssertFalse(jump.isEnabled)
            panel.apply(excluded)
            XCTAssertTrue(jump.isEnabled)
            for width in [CGFloat(248),268,308,338,362] {
                panel.frame = CGRect(x:0,y:0,width:width,height:254)
                panel.layoutIfNeeded()
                for id in ["Rules","Change","ProcessPrevious","ProcessNext","Layer0","Layer1","Layer2","Decision"] {
                    let control = try button(id)
                    control.layoutIfNeeded()
                    XCTAssertTrue(panel.bounds.contains(control.frame),id)
                    XCTAssertGreaterThanOrEqual(control.bounds.height,44)
                    if id == "Rules" || id == "Change" {
                        let label = try XCTUnwrap(control.titleLabel)
                        XCTAssertGreaterThanOrEqual(label.font.pointSize,9)
                        for line in (control.currentTitle ?? "").components(separatedBy:"\n") {
                            XCTAssertLessThanOrEqual((line as NSString).size(withAttributes:[.font:label.font as Any]).width,label.bounds.width+1,line)
                        }
                    }
                }
                try button("Layer2").sendActions(for:.touchUpInside)
                XCTAssertEqual(panel.mode,.result)
                XCTAssertEqual(panel.point,122)
                XCTAssertTrue(seeks.isEmpty)
            }
            jump.sendActions(for:.touchUpInside)
            XCTAssertEqual(seeks,[123])
            panel.apply(original)
            XCTAssertFalse(jump.isEnabled)
            XCTAssertEqual(panel.mode,.overlay)
            XCTAssertEqual(panel.point,123)
            XCTAssertEqual(seeks,[123])
        }
    }
}
