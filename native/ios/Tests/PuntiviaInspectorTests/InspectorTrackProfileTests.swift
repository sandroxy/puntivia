import XCTest
import UIKit
@testable import PuntiviaInspector

final class InspectorTrackProfileTests: XCTestCase {
    private func add(_ reader: inout InspectorTrack.Reader, _ n: Int, _ time: Int64, _ x: Int,
                     _ source: String?, _ outcome: String = "fixAccepted", accuracy: Double? = nil) throws {
        var fields = ["session": "session", "attempt": "1", "sequence": String(n),
                      "coordinateSystem": "wgs84", "latitude": "0", "longitude": String(Double(x)/100000)]
        fields["source"] = source
        fields["accuracyMeters"] = accuracy.map(String.init(describing:))
        try reader.accept(.init(id: "f\(n)", receivedAtMs: time, outcome: outcome,
                                fields: fields, arguments: [:], actual: [:]))
    }

    func testAccuracyPreservesFixIdentityAndBoundariesWhenChangingMetrics() throws {
        var reader = try InspectorTrack.Reader(capacity: 8)
        try add(&reader,1,0,0,"network",accuracy:0)
        try add(&reader,2,10,90,"wifi",accuracy:6)
        try add(&reader,3,10,90,"wifi","sampleOutOfOrder",accuracy:99)
        try add(&reader,4,10,90,"wifi",accuracy:12)
        try add(&reader,5,20,90,"wifi")
        try add(&reader,6,30,0,"gnss","providerUnavailable")
        try add(&reader,7,40,50,"gnss",accuracy:20)
        try add(&reader,8,50,51,"gnss")
        let track = try reader.finish(), stats = track.profile.accuracy
        XCTAssertEqual(stats.count,4)
        XCTAssertEqual(stats.minimum,0)
        XCTAssertEqual(stats.median,9)
        XCTAssertEqual(stats.maximum,20)
        XCTAssertEqual(stats.largest,4)
        let bins = InspectorTrackProfile.Accuracy.columns(track.stops,width:30,duration:30)
        XCTAssertEqual(bins[0],0)
        XCTAssertEqual(bins[10],2)
        XCTAssertEqual(bins[20],4)
        XCTAssertEqual(bins[30],5)
        var focus = InspectorTrackProfile.Focus(track:track)
        focus.compare(.changed,at:1)
        focus.metric = .accuracy
        XCTAssertEqual(focus.selection,1)
        focus.select(2)
        XCTAssertEqual(track.stops[focus.point].report,4)
        XCTAssertEqual(focus.filter,.all)
        XCTAssertEqual(focus.pair?.end,2)
        focus.select(3)
        XCTAssertNil(track.stops[focus.point].accuracy)
        XCTAssertEqual(focus.pair?.end,3)
        focus.select(4)
        focus.metric = .spacing
        XCTAssertEqual(focus.pair?.end,5)
        focus.metric = .accuracy
        XCTAssertEqual(focus.selection,4)
    }

    func testAbsenceIsNotAZeroRadius() throws {
        var reader = try InspectorTrack.Reader(capacity: 2)
        try add(&reader,1,0,0,"system")
        try add(&reader,2,20,0,"system")
        let stats = try reader.finish().profile.accuracy
        XCTAssertEqual(stats.count,0)
        XCTAssertNil(stats.median)
        XCTAssertNil(stats.maximum)
        XCTAssertNil(stats.largest)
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
        let legend = try XCTUnwrap(view.subviews.compactMap { $0 as? UIStackView }.first)
        let changed = try XCTUnwrap(legend.arrangedSubviews[1] as? UIButton)
        changed.sendActions(for:.touchUpInside)
        XCTAssertEqual(view.pairHint,t("track_no_changes"))
        view.show(.accuracy)
        XCTAssertEqual(view.pairHint,t("track_no_changes"))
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

    @MainActor func testNarrowTitleKeepsTheArrowAndPointNumbersSeparate() throws {
        for language in ["en","zh-Hans"] {
            let t = InspectorText(locale:Locale(identifier:language))
            let row = InspectorTrackMetricTitle(count:10000,t:t)
            row.frame = CGRect(x:0,y:0,width:117,height:22)
            let arrow = try XCTUnwrap(row.subviews.compactMap { $0 as? UIImageView }.first)
            let labels = row.subviews.compactMap { $0 as? UILabel }
            let pairs = ["1 → 2","9999 → 10000"]
            let singles = [1,10000].map { String(format:t("track_report_point"),$0) }
            let cases: [(String,String?,[String])] = [
                ("track_receipt_delta","track_receipt_clock",pairs),("track_sample_delta","track_sample_clock",pairs),
                ("track_pair",nil,pairs),("track_accuracy",nil,singles)
            ]
            for (key,compact,references) in cases {
                var leading: CGFloat?
                for pair in references {
                    row.show(t(key),pair,compact:compact.map { t($0) })
                    row.layoutIfNeeded()
                    let numbers = try XCTUnwrap(labels.last)
                    XCTAssertEqual(numbers.text?.replacingOccurrences(of:" ",with:""),pair.replacingOccurrences(of:" ",with:""))
                    if let leading { XCTAssertEqual(numbers.frame.minX,leading) }
                    leading = numbers.frame.minX
                    XCTAssertLessThan(arrow.frame.maxX,numbers.frame.minX)
                    XCTAssertEqual(arrow.frame.midY,numbers.frame.midY)
                    for label in labels {
                        XCTAssertGreaterThanOrEqual(label.font.pointSize,9)
                        XCTAssertLessThanOrEqual(label.intrinsicContentSize.width,label.frame.width+1,label.text ?? "")
                    }
                }
            }
        }
    }

    @MainActor func testAccuracyControlsKeepDigitsAndViewportAcrossMetricChanges() throws {
        var reader = try InspectorTrack.Reader(capacity:250)
        for n in 1...246 {
            try add(&reader,n,Int64(n)*700,0,"system",accuracy:n == 123 ? nil : n == 124 ? 25 : 100)
        }
        let track = try reader.finish(), duration = try XCTUnwrap(track.playback).durationMs
        for language in ["en","zh-Hans"] {
            let t = InspectorText(locale:Locale(identifier:language))
            let view = InspectorTrackAnalysis(track:track,duration:duration,t:t)
            var seeks = [Int]()
            view.change = { focus,seek in if seek { seeks.append(focus.point) } }
            view.enter(at:122)
            let plot = try XCTUnwrap(view.subviews.first { $0.accessibilityIdentifier == "puntivia.trackPlot" })
            let toggle = try XCTUnwrap(view.subviews.first { $0.accessibilityIdentifier == "puntivia.trackMetric" })
            let step = try XCTUnwrap(view.subviews.first { $0.accessibilityIdentifier == "puntivia.trackPairNext" } as? UIButton)
            let peak = try XCTUnwrap(view.subviews.first { $0.accessibilityIdentifier == "puntivia.trackPeak" } as? UIButton)
            for width in [CGFloat(248),268,308,338,362] {
                view.frame = CGRect(x:0,y:0,width:width,height:254)
                view.layoutIfNeeded()
                let original = plot.frame
                view.show(.accuracy)
                view.layoutIfNeeded()
                XCTAssertEqual(view.accuracyReading,t("track_report_missing"))
                XCTAssertEqual(view.point,122)
                XCTAssertEqual(original,plot.frame)
                XCTAssertGreaterThanOrEqual(toggle.bounds.height,44)
                for button in view.subviews.compactMap({$0 as? UIButton}) where
                    ["puntivia.trackPairInfo","puntivia.trackPeak"].contains(button.accessibilityIdentifier ?? "") {
                    button.layoutIfNeeded()
                    let label = try XCTUnwrap(button.titleLabel)
                    XCTAssertGreaterThanOrEqual(label.font.pointSize,9)
                    for line in (button.currentTitle ?? "").components(separatedBy:"\n") {
                        XCTAssertLessThanOrEqual((line as NSString).size(withAttributes:[.font:label.font as Any]).width,label.bounds.width+1,line)
                    }
                }
                view.show(.intervals)
                view.layoutIfNeeded()
                XCTAssertEqual(original,plot.frame)
                XCTAssertEqual(view.pair?.end,122)
                XCTAssertEqual(view.intervalReading,"0.700 s")
                let bar = view.subviews.flatMap { $0.subviews }.compactMap { $0 as? UIButton }
                for key in ["SampleClock","ReceiptClock","Between"] {
                    let item = try XCTUnwrap(bar.first { $0.accessibilityIdentifier == "puntivia.track"+key })
                    XCTAssertGreaterThanOrEqual(item.frame.height,44)
                    XCTAssertEqual(item.isEnabled,key != "SampleClock")
                    XCTAssertEqual(item.accessibilityTraits.contains(.selected),key == "ReceiptClock")
                    XCTAssertTrue(item.superview?.bounds.contains(item.frame) == true)
                }
                view.show(.speed)
                for key in ["ReportedSpeed","BetweenSpeed"] {
                    let button = try XCTUnwrap(bar.first { $0.accessibilityIdentifier == "puntivia.track"+key })
                    button.sendActions(for:.touchUpInside)
                    view.layoutIfNeeded()
                    XCTAssertTrue(button.accessibilityTraits.contains(.selected))
                    XCTAssertGreaterThanOrEqual(button.frame.height,44)
                    XCTAssertTrue(button.superview?.bounds.contains(button.frame) == true)
                    XCTAssertEqual(view.point,122)
                    XCTAssertEqual(original,plot.frame)
                    XCTAssertEqual(view.speedReading,t(key == "ReportedSpeed" ? "track_report_missing" : "track_speed_missing"))
                    XCTAssertFalse(peak.isEnabled)
                }
                view.show(.sources)
                view.layoutIfNeeded()
                XCTAssertEqual(view.point,122)
                XCTAssertEqual(original,plot.frame)
                XCTAssertTrue(peak.isEnabled)
                XCTAssertEqual(view.sourceReading,t("track_source_ios"))
                let stats = try XCTUnwrap(view.subviews.first { $0.accessibilityIdentifier == "puntivia.trackPairInfo" } as? UIButton)
                for button in [stats,peak] {
                    button.layoutIfNeeded()
                    let label = try XCTUnwrap(button.titleLabel)
                    XCTAssertEqual(label.numberOfLines,1)
                    XCTAssertGreaterThanOrEqual(label.font.pointSize,9)
                    let text = try XCTUnwrap(button.currentTitle) as NSString
                    XCTAssertLessThanOrEqual(text.size(withAttributes:[.font:label.font as Any]).width,button.bounds.width-8)
                }
                XCTAssertFalse(bar.contains { $0.accessibilityIdentifier == "puntivia.trackOnlySource" && !$0.isHidden })
                peak.sendActions(for:.touchUpInside)
                XCTAssertEqual(view.metric,.spacing)
                view.show(.spacing)
                XCTAssertEqual(view.pair?.end,122)
            }
            XCTAssertTrue(seeks.isEmpty)
            view.show(.accuracy)
            step.sendActions(for:.touchUpInside)
            XCTAssertEqual(view.accuracyReading,"25.0 m")
            peak.sendActions(for:.touchUpInside)
            XCTAssertEqual(seeks,[123,0])
            XCTAssertEqual(view.point,0)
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
