import UIKit
import XCTest
@testable import PuntiviaInspector
@testable import PuntiviaLocation

final class InspectorMapReadingsTests: XCTestCase {
    private func fix(sampled: Int64?, received: Int64) throws -> LocationFix {
        LocationFix(coordinate: try GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .gcj02),
                    sampledAtMs: sampled, receivedAtMs: received, horizontalAccuracyMeters: nil)
    }

    func testMissingValuesKeepTheirRowsAndNeverReuseOldMeasurements() throws {
        let t = InspectorText(locale: Locale(identifier: "zh-Hans"))
        var retained: Set<String> = []
        var previous = try fix(sampled: 123, received: 123)
        previous.details = LocationDetails(source: .system, environment: .indoor, floor: "F2")
        previous.details.speedMetersPerSecond = 0
        let first = t.mapSample(previous, heading: 0, retained: &retained)
        XCTAssertFalse(first.unavailable.contains("speed"))
        XCTAssertFalse(first.unavailable.contains("device_heading"))
        XCTAssertTrue(first.interval?.contains("0 ms") == true)
        let next = t.mapSample(try fix(sampled: nil, received: 321), heading: nil, retained: &retained)
        XCTAssertEqual(first.observations.map(\.0), next.observations.map(\.0))
        XCTAssertTrue(next.unavailable.isSuperset(of: ["device_heading", "speed", "environment", "floor"]))
        let readings = Dictionary(uniqueKeysWithValues: next.observations)
        XCTAssertEqual(readings["device_heading"], t("runtime_unavailable"))
        XCTAssertEqual(readings["floor"], t("field_absent"))
        XCTAssertEqual(readings["environment"], t("undetermined"))
        XCTAssertNil(next.sampled)
        XCTAssertNil(next.interval)
        let earlier = t.mapSample(try fix(sampled: 223, received: 200), heading: nil, retained: &retained)
        XCTAssertEqual(earlier.interval, "接收时间比采样时间早 23 ms")
        let delayed = t.mapSample(try fix(sampled: 0, received: 418351), heading: nil, retained: &retained)
        XCTAssertTrue(delayed.interval?.contains("6 分 58.351 秒") == true)
    }

    @MainActor func testDuplicateAddressKeepsTheCoordinateSystemAndDetailsLinkVisible() throws {
        let point = try GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .bd09ll)
        let panel = InspectorMapReadings()
        for language in ["en", "zh-Hans"] {
            let text = InspectorText(locale: Locale(identifier: language))
            panel.render(point: point, picked: true, label: "", fields: [], text: text)
            panel.setAddress("Street", retry: false, summary: "Street", text: text)
            panel.arrange(picked: true, recorded: false, geometry: false)
            for width: CGFloat in [248, 264, 280, 326] {
                let size = panel.content.systemLayoutSizeFitting(CGSize(width: width, height: 0),
                    withHorizontalFittingPriority: .required, verticalFittingPriority: .fittingSizeLevel)
                panel.content.frame = CGRect(origin: .zero, size: size)
                panel.content.layoutIfNeeded()
                XCTAssertTrue(panel.address.isHidden)
                XCTAssertFalse(panel.addressLink.isHidden)
                XCTAssertEqual(panel.addressLink.accessibilityLabel, text("map_address_details"))
                XCTAssertGreaterThanOrEqual(panel.addressLink.bounds.height, 48)
                let title = try XCTUnwrap(panel.addressLink.titleLabel)
                XCTAssertEqual(title.text, text("map_address_details"))
                XCTAssertLessThanOrEqual(title.intrinsicContentSize.width, title.bounds.width + 0.5)
                XCTAssertEqual(panel.caption.accessibilityLabel, text.row("geo_axes", "BD-09LL"))
                XCTAssertLessThanOrEqual(panel.caption.frame.maxX, panel.addressLink.frame.minX)
                let line = try XCTUnwrap(panel.caption.attributedText)
                let box = CGRect(origin: .zero, size: CGSize(width: panel.caption.bounds.width, height: 100))
                let frame = CTFramesetterCreateFrame(CTFramesetterCreateWithAttributedString(line),
                    CFRange(), CGPath(rect: box, transform: nil), nil)
                let last = try XCTUnwrap((CTFrameGetLines(frame) as? [CTLine])?.last)
                XCTAssertGreaterThanOrEqual(CTLineGetStringRange(last).length, "BD-09LL".count, "\(width)")
            }
        }
    }

    @MainActor func testExpandedCardStopsAtWholeRowsAndDetachesTimingWhenSelectingAPlace() throws {
        for language in ["zh-Hans", "en"] {
            let t = InspectorText(locale: Locale(identifier: language))
            let view = InspectorMapReadings()
            let details = UIStackView(arrangedSubviews: [view.content])
            details.axis = .vertical
            let point = try fix(sampled: 1234, received: 1300)
            var retained: Set<String> = []
            let sample = t.mapSample(point, heading: 0, retained: &retained)
            view.render(point: point.coordinate, picked: false, label: "", fields: [], sample: sample, text: t)
            view.setAddress("Street", retry: false, summary: "Place", text: t)
            view.arrange(picked: false, recorded: false, geometry: false)
            let width: CGFloat = language == "en" ? 250 : 320
            let size = details.systemLayoutSizeFitting(CGSize(width: width, height: 0),
              withHorizontalFittingPriority: .required, verticalFittingPriority: .fittingSizeLevel)
            details.frame = CGRect(origin: .zero, size: size)
            details.layoutIfNeeded()
            func labels(_ v: UIView) -> [UILabel] {
                if let label = v as? UILabel { return [label] }
                return v.subviews.flatMap(labels)
            }
            let facts = labels(details).filter { ($0.accessibilityIdentifier ?? "").hasPrefix("puntivia.mapFact.") }
            XCTAssertEqual(facts.count, sample.observations.count + 2)
            for limit in stride(from: CGFloat(210), through: 268, by: 2) {
                let height = view.readingHeight(limit: limit, in: details)
                XCTAssertLessThanOrEqual(height, limit)
                for value in facts {
                    let rect = value.convert(value.bounds, to: details)
                    XCTAssertFalse(rect.minY < height && rect.maxY > height, value.accessibilityIdentifier ?? "")
                }
            }
            view.render(point: point.coordinate, picked: true, label: "", fields: [], text: t)
            view.arrange(picked: true, recorded: false, geometry: false)
            XCTAssertFalse(labels(details).contains { $0.accessibilityIdentifier == "puntivia.mapFact.received" })
        }
    }
}
