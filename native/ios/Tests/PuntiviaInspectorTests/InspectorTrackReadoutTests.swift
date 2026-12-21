import XCTest
import UIKit
@testable import PuntiviaInspector

final class InspectorTrackReadoutTests: XCTestCase {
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
                for state in [(1, 1, 20), (12, 40, 3), (12, 40, 0)] {
                    row.showSection(state.0, of: state.1, repeated: state.2 == 0 ? nil : state.2)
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
