import XCTest
import UIKit
import PuntiviaLocation
@testable import PuntiviaInspector

final class InspectorTrackReadoutTests: XCTestCase {
    @MainActor func testRecordingShortcutYieldsTickSpaceBeforeTheClockOrChevron() throws {
        let recording = InspectorRecording()
        for language in ["en","zh-Hans"] {
            let t = InspectorText(locale:Locale(identifier:language))
            let button = InspectorRecordingReturn(recording,t,.map)
            if #available(iOS 17.0, *) {
                button.traitOverrides.preferredContentSizeCategory = .accessibilityExtraExtraExtraLarge
            }
            let labels = button.subviews.compactMap { $0 as? UILabel }
            XCTAssertEqual(labels.count,2)
            for width: CGFloat in [166,144,137,112,166] {
                button.frame = CGRect(x:0,y:0,width:width,height:48)
                button.layoutIfNeeded()
                XCTAssertEqual(button.scale.isHidden,width<144)
                for label in labels {
                    if !button.scale.isHidden { XCTAssertGreaterThan(label.frame.minX,button.scale.frame.maxX) }
                    XCTAssertLessThanOrEqual(label.frame.maxX,width-23)
                    let value = label.frame.height > 20 ? "148:59:59" : t("recording_return_unsaved")
                    let required = (value as NSString).size(withAttributes:[.font:label.font!]).width
                    XCTAssertLessThanOrEqual(required*label.minimumScaleFactor,label.bounds.width)
                }
            }
        }
    }

    @MainActor func testReviewModesShareOneRowAtNarrowWidths() throws {
        let inspector = PuntiviaInspectorController(runtime: try PuntiviaLocation.configure(), locale: Locale(identifier: "en"))
        defer { inspector.disconnect() }
        let choices = InspectorDock()
        defer { choices.control.close() }
        let ids = ["trackReplay","trackAnalysis","trackProcess"]
        for locale in ["en","zh-Hans"] {
            let t = InspectorText(locale: Locale(identifier: locale))
            let labels = [t("track_replay"),t("track_analysis"),t("track_process")]
            for category in [UIContentSizeCategory.large,.accessibilityExtraExtraExtraLarge] {
                if #available(iOS 17.0, *) { choices.traitOverrides.preferredContentSizeCategory = category }
                for width: CGFloat in [162,182,237,248] {
                    choices.frame = CGRect(x:0,y:0,width:width,height:44)
                    choices.configure(names:labels, identifiers:ids, selected:1, palette:inspector.display.palette, singleRow:true)
                    choices.layoutIfNeeded()
                    choices.control.layoutIfNeeded()
                    let buttons = choices.control.subviews.compactMap { $0 as? UIButton }
                    XCTAssertEqual(buttons.count,3)
                    for button in buttons {
                        XCTAssertEqual(button.frame.midY,22,accuracy:1,"\(locale) \(category) \(width)")
                        let label = try XCTUnwrap(button.titleLabel)
                        XCTAssertLessThanOrEqual(ceil(label.intrinsicContentSize.width)+12,button.bounds.width+0.1)
                    }
                }
            }
        }
    }

    @MainActor func testBothEndsShareRecordingPrecisionWhilePlayingAndSeeking() {
        let t = InspectorText(locale: Locale(identifier: "en"))
        for (duration, text) in [(Int64(1), "00:00.001"), (837, "00:00.837"), (999, "00:00.999"),
                                 (1000, "00:01"), (1999, "00:01"), (3_661_000, "1:01:01")] {
            let row = InspectorTrackReadout(duration: duration, t: t)
            let start = duration < 1000 ? "00:00.000" : "00:00"
            row.display(0)
            XCTAssertEqual(row.elapsed.text, start)
            XCTAssertEqual(row.total.text, text)
            if duration > 326 {
                row.display(326)
                XCTAssertEqual(row.elapsed.text, duration < 1000 ? "00:00.326" : "00:00")
            }
            row.display(duration)
            XCTAssertEqual(row.elapsed.text, text)
            row.display(0)
            XCTAssertEqual(row.elapsed.text, start)
        }
    }

    @MainActor func testNarrowLargeTypeKeepsBothClocksAndTheFullSpokenStatus() throws {
        for language in ["en", "zh-Hans"] {
            let t = InspectorText(locale: Locale(identifier: language))
            let row = InspectorTrackReadout(duration: 837, t: t)
            for label in [row.elapsed, row.total, row.section] {
                label.font = label.font.withSize(12 * InspectorStyle.maximumTextScale)
            }
            row.display(326)
            for width in [CGFloat(248), 268, 308, 362] {
                row.frame = CGRect(x: 0, y: 0, width: width, height: 20)
                row.showSection(1, of: 1, repeated: 20)
                row.layoutIfNeeded()
                let frame = row.elapsed.frame
                let full = t("track_same") + " · " + String(format: t("track_count"), 20)
                XCTAssertEqual(row.section.accessibilityLabel, full)
                if language == "en" && width == 268 { XCTAssertNotEqual(row.section.text, full) }
                for state in [(1, 1, 20), (12, 40, 3), (12, 40, 0), (12, 40, -1)] {
                    if state.2 < 0 {
                        row.showResume(12,of:40,reason:t("recording_foreground"),pause:"01:05:27")
                        XCTAssertTrue(row.section.accessibilityLabel?.hasSuffix("01:05:27") == true)
                    } else { row.showSection(state.0, of: state.1, repeated: state.2 == 0 ? nil : state.2) }
                    row.layoutIfNeeded()
                    XCTAssertEqual(row.elapsed.frame, frame)
                    XCTAssertEqual(row.elapsed.text, "00:00.326")
                    XCTAssertEqual(row.total.text, "00:00.837")
                    XCTAssertEqual(row.total.frame.maxX, width, accuracy: 0.01)
                    XCTAssertLessThan(row.elapsed.frame.maxX, row.section.frame.minX)
                    XCTAssertLessThan(row.section.frame.maxX, row.total.frame.minX)
                    for label in [row.elapsed, row.section, row.total] {
                        let text = try XCTUnwrap(label.text)
                        let size = (text as NSString).size(withAttributes: [.font: label.font as Any])
                        XCTAssertLessThanOrEqual(size.width * label.minimumScaleFactor, label.bounds.width)
                        XCTAssertLessThanOrEqual(size.height, label.bounds.height)
                        XCTAssertEqual(label.numberOfLines, 1)
                    }
                }
            }
        }
    }
}
