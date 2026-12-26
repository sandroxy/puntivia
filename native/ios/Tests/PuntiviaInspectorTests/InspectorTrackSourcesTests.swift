import XCTest
import UIKit
@testable import PuntiviaInspector

final class InspectorTrackSourcesTests: XCTestCase {
    private func read(_ labels: [String?], repeated: Bool = false) throws -> InspectorTrack {
        var reader = try InspectorTrack.Reader(capacity:labels.count)
        for (i,label) in labels.enumerated() {
            var f = ["session":"watch","attempt":"1","sequence":String(i+1),"latitude":"0","coordinateSystem":"wgs84",
                     "longitude":repeated || i < 2 ? "0" : "0.0001","nativeCode":i == 0 ? "61" : "161",
                     "sampledAtMs":String(1000+(repeated ? i/2 : i)*500)]
            f["source"] = label
            f["accuracyMeters"] = i == 0 ? "0" : i == 2 ? nil : "12"
            let outcome = label == "break" ? "providerUnavailable" : label == "old" ? "sampleTimeRepeated" : "fixAccepted"
            try reader.accept(.init(id:"r\(i)",receivedAtMs:Int64(10000+i*550),outcome:outcome,fields:f,arguments:[:],actual:[:]))
        }
        return try reader.finish()
    }

    func testPointSharesAndOriginalEdgesAreIndependent() throws {
        let track = try read(["wifi","network","WIFI","wifi",nil,"other"])
        let sources = track.profile.sources, wifi = sources.group(at:0)
        XCTAssertEqual(sources.groups.map(\.label),[.wifi,.network,.unknown])
        XCTAssertEqual(wifi.points,[0,2,3])
        XCTAssertEqual(wifi.accuracy.count,2)
        XCTAssertEqual(wifi.accuracy.median,6)
        XCTAssertEqual(wifi.sequence.pairs.map(\.end),[3])
        XCTAssertEqual(wifi.sequence.zeros,1)
        XCTAssertEqual(sources.group(at:4).points,[4,5])
        XCTAssertTrue(sources.group(at:4).sequence.pairs.isEmpty)
        XCTAssertTrue(sources.group(at:1).sequence.pairs.isEmpty)
        XCTAssertEqual(wifi.nearest(to:1),0)
        XCTAssertEqual(wifi.nearest(to:5),3)
        XCTAssertEqual(wifi.nearest(to:2),2)
        var focus = InspectorTrackProfile.Focus(track:track)
        focus.compare(.changed,at:1)
        focus.metric = .sources
        focus.select(0)
        focus.isolated = true
        XCTAssertNil(focus.adjacent(-1))
        XCTAssertEqual(focus.adjacent(1),2)
        focus.showSpacing()
        XCTAssertEqual(focus.point,0)
        XCTAssertEqual(focus.pair?.end,1)
        focus.metric = .sources
        focus.isolated = true
        focus.select(2)
        XCTAssertEqual(focus.pair?.end,2)
        focus.select(3)
        XCTAssertEqual(focus.filter,.all)
        XCTAssertNil(focus.adjacent(1))
        focus.metric = .accuracy
        XCTAssertFalse(focus.isolated)
        XCTAssertEqual(focus.adjacent(1),4)
    }

    func testBreaksAndUnadoptedReportsStayInTheirOriginalScopes() throws {
        let track = try read(["system","old","system","break","system","system"])
        let groups = track.profile.sources.groups
        XCTAssertEqual(groups.count,1)
        XCTAssertEqual(groups[0].label,.system)
        XCTAssertEqual(groups[0].points,[0,1,2,3])
        XCTAssertEqual(groups[0].sequence.pairs.map(\.end),[1,3])
        XCTAssertEqual(track.stops.map(\.report),[1,3,5,6])
    }

    @MainActor func testIsolationUsesOriginalIndicesAndDoesNotSeekWhenResizingOrChangingMetrics() throws {
        let track = try read([nil,"network","wifi","network","gnss","gnss","network",nil])
        let t = InspectorText(locale:Locale(identifier:"en"))
        let panel = InspectorTrackAnalysis(track:track,duration:try XCTUnwrap(track.playback).durationMs,t:t)
        var seeks = [Int]()
        panel.change = { focus,seek in if seek { seeks.append(focus.point) } }
        panel.enter(at:1)
        panel.show(.sources)
        panel.isolate(track.profile.sources.group(at:1))
        let next = try XCTUnwrap(panel.subviews.first { $0.accessibilityIdentifier == "puntivia.trackPairNext" } as? UIButton)
        for width in [CGFloat(248),338] {
            panel.frame = CGRect(x:0,y:0,width:width,height:254)
            panel.layoutIfNeeded()
            XCTAssertEqual(panel.sourceReading,t("track_network_unspecified"))
            XCTAssertTrue(next.isEnabled)
            next.sendActions(for:.touchUpInside)
        }
        XCTAssertEqual(seeks,[3,6])
        XCTAssertFalse(next.isEnabled)
        panel.show(.accuracy)
        panel.show(.sources)
        XCTAssertTrue(next.isEnabled)
        next.sendActions(for:.touchUpInside)
        XCTAssertEqual(panel.sourceReading,t("track_source_unknown_label"))
        XCTAssertEqual(seeks,[3,6,7])
    }

    @MainActor func testOverlappingColumnsCanBeIsolatedAndSteppedIndividually() throws {
        let labels = (0..<10000).map { $0 % 2 == 0 ? "wifi" : "network" }
        let track = try read(labels,repeated:true)
        let plot = InspectorTrackSourcePlot(track,duration:try XCTUnwrap(track.playback).durationMs,
                                            t:InspectorText(locale:Locale(identifier:"en")),view:UIView())
        var focus = InspectorTrackProfile.Focus(track:track)
        focus.metric = .sources
        plot.prepare(220)
        plot.display(focus)
        XCTAssertEqual(plot.pick(0,y:16,span:220),0)
        XCTAssertEqual(plot.pick(0,y:42,span:220),1)
        focus.isolated = true
        plot.display(focus)
        XCTAssertEqual(plot.pick(0,y:42,span:220),0)
        XCTAssertEqual(plot.pick(220,y:42,span:220),9998)
        XCTAssertEqual(focus.adjacent(1),2)
        XCTAssertTrue(focus.source.sequence.pairs.isEmpty)
    }
}
