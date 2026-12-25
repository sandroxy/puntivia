import XCTest
import UIKit
@testable import PuntiviaInspector

final class InspectorTrackProfileTests: XCTestCase {
    private func add(_ reader: inout InspectorTrack.Reader, _ n: Int, _ time: Int64, _ x: Int,
                     _ source: String?, _ outcome: String = "fixAccepted") throws {
        var fields = ["session": "session", "attempt": "1", "sequence": String(n),
                      "coordinateSystem": "wgs84", "latitude": "0", "longitude": String(Double(x)/100000)]
        fields["source"] = source
        try reader.accept(.init(id: "f\(n)", receivedAtMs: time, outcome: outcome,
                                fields: fields, arguments: [:], actual: [:]))
    }

    func testComparesLabelsOnlyAcrossOriginalPlayableEdges() throws {
        var reader = try InspectorTrack.Reader(capacity: 8)
        try add(&reader,1,0,0,"network")
        try add(&reader,2,10,90,"wifi")
        try add(&reader,3,11,0,"network","sampleOutOfOrder")
        try add(&reader,4,20,0,"network")
        try add(&reader,5,20,0,"NETWORK")
        try add(&reader,6,30,500,"gnss","providerUnavailable")
        try add(&reader,7,40,500,"gnss")
        try add(&reader,8,50,501,nil)
        try add(&reader,9,60,502,"unknown")
        let track = try reader.finish(), p = track.profile
        XCTAssertTrue(track.receiptTimeline)
        XCTAssertTrue(track.hasGaps)
        XCTAssertEqual(p.all.pairs.count,5)
        XCTAssertEqual(p.changed.pairs.count,2)
        XCTAssertEqual(p.same.pairs.count,1)
        XCTAssertEqual(p.same.zeros,1)
        XCTAssertEqual(track.stops[p.changed.pairs[1].end].report,4)
        XCTAssertNil(p.all.pairs[4].comparison)
        XCTAssertEqual(p.all.near(4,stops: track.stops),3)
        XCTAssertEqual(p.all.peak,0)
        XCTAssertEqual(try XCTUnwrap(track.distanceMeters),p.all.meters,accuracy: 1e-6)
        XCTAssertEqual(2*p.all.maximum,p.changed.meters,accuracy: 1e-6)
    }

    @MainActor func testUnknownSourceHasItsOwnToneInBothAppearances() {
        for style: UIUserInterfaceStyle in [.light, .dark] {
            let traits = UITraitCollection(userInterfaceStyle: style)
            let unknown = InspectorTrackPlot.tint(for: nil).resolvedColor(with: traits)
            for group in [InspectorTrackProfile.Filter.same, .changed] {
                XCTAssertNotEqual(unknown, InspectorTrackPlot.tint(for: group).resolvedColor(with: traits))
            }
        }
    }

    @MainActor func testSystemLabelsDoNotInterpretProviderErrorsAsLocationTypes() throws {
        var reader = try InspectorTrack.Reader(capacity: 4)
        for n in 1...2 {
            let fields = ["session":"s", "attempt":"1", "sequence":String(n), "source":"system",
                          "nativeCode":n == 1 ? "61" : "161", "latitude":"0", "longitude":"0",
                          "coordinateSystem":"wgs84"]
            try reader.accept(.init(id:String(n),receivedAtMs:Int64(n)*1000,outcome:"fixAccepted",
                                    fields:fields,arguments:[:],actual:[:]))
        }
        let track = try reader.finish(), t = InspectorText(locale:Locale(identifier:"en"))
        let view = InspectorTrackAnalysis(track:track,duration:try XCTUnwrap(track.playback).durationMs,t:t)
        view.enter(at:0)
        XCTAssertEqual(track.profile.same.pairs.count,1)
        XCTAssertTrue(view.readings.contains { $0.text == t("track_system_note") })
        XCTAssertFalse(view.readings.contains { $0.text == t("track_change_breakdown") })
    }

    @MainActor func testNarrowActionsKeepAllDigitsAndTheLegendUsesOneSize() throws {
        var reader = try InspectorTrack.Reader(capacity: 250)
        for n in 1...246 {
            try add(&reader,n,Int64(n)*700,n == 122 ? 734 : 0,n==122 ? "wifi" : "network")
        }
        let track = try reader.finish()
        for language in ["en","zh-Hans"] {
            let view = InspectorTrackAnalysis(track:track,duration:try XCTUnwrap(track.playback).durationMs,
                                              t:InspectorText(locale:Locale(identifier:language)))
            view.enter(at:122)
            for width in [CGFloat(248),268,308,338,362] {
                view.frame = CGRect(x:0,y:0,width:width,height:254)
                view.layoutIfNeeded()
                let source = try XCTUnwrap(view.subviews.compactMap { $0 as? UILabel }
                    .first { $0.accessibilityIdentifier == "puntivia.trackPairLabels" })
                let text = try XCTUnwrap(source.text)
                XCTAssertTrue(text.contains(InspectorText(locale:Locale(identifier:language))("track_network_unspecified")))
                XCTAssertTrue(text.contains("Wi-Fi"))
                XCTAssertGreaterThanOrEqual(source.font.pointSize,9,text)
                for line in text.components(separatedBy:"\n") {
                    let actual = (line as NSString).size(withAttributes:[.font:source.font as Any])
                    XCTAssertLessThanOrEqual(actual.width,source.bounds.width+1,text)
                }
                XCTAssertLessThanOrEqual(source.intrinsicContentSize.height,source.bounds.height+1,text)
                let buttons = view.subviews.compactMap { $0 as? UIButton }
                    .filter { ["puntivia.trackPairInfo","puntivia.trackPeak"].contains($0.accessibilityIdentifier ?? "") }
                XCTAssertEqual(buttons.count,2)
                for button in buttons {
                    button.layoutIfNeeded()
                    let label = try XCTUnwrap(button.titleLabel), text = try XCTUnwrap(button.currentTitle)
                    let lines = text.components(separatedBy:"\n")
                    XCTAssertGreaterThanOrEqual(label.font.pointSize,9)
                    for line in lines {
                        let actual = (line as NSString).size(withAttributes:[.font:label.font as Any])
                        XCTAssertLessThanOrEqual(actual.width,label.bounds.width+1,text)
                    }
                    XCTAssertLessThanOrEqual(label.font.lineHeight*CGFloat(lines.count),label.bounds.height+1,text)
                }
                let legend = try XCTUnwrap(view.subviews.compactMap { $0 as? UIStackView }.first)
                let sizes = legend.arrangedSubviews.compactMap { ($0 as? UIButton)?.titleLabel?.font.pointSize }
                XCTAssertEqual(sizes.count,3)
                XCTAssertEqual(Set(sizes).count,1)
                for case let button as UIButton in legend.arrangedSubviews {
                    button.layoutIfNeeded()
                    let label = try XCTUnwrap(button.titleLabel)
                    let title = try XCTUnwrap(button.currentTitle)
                    let lines = title.components(separatedBy:"\n")
                    XCTAssertEqual(lines.count,label.numberOfLines,title)
                    for line in lines {
                        let actual = (line as NSString).size(withAttributes:[.font:label.font as Any])
                        XCTAssertLessThanOrEqual(actual.width,label.bounds.width+1,title)
                    }
                }
            }
        }
    }

    func testBinsRetainPeaksAndDoNotInventOneForEmptyFilters() throws {
        var reader = try InspectorTrack.Reader(capacity: 10000)
        for n in 0..<10000 { try add(&reader,n+1,Int64(n),n == 5000 ? 100 : 0,"system") }
        let track = try reader.finish(), p = track.profile
        XCTAssertEqual(p.same.pairs.count,9999)
        XCTAssertEqual(p.all.zeros,9997)
        XCTAssertEqual(p.all.columns(100,duration: 9999)[50],4999)
        XCTAssertNil(p.changed.peak)
        XCTAssertNil(p.changed.near(0,stops: track.stops))
        XCTAssertNil(p.changed.columns(100,duration: 9999)[50])
    }
}
