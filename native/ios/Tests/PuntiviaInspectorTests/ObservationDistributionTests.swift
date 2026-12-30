import PuntiviaLocation
import SwiftUI
import XCTest

@testable import PuntiviaInspector

final class ObservationDistributionTests: XCTestCase {
    private func report(_ id: Int, _ time: Int64, _ outcome: String, _ source: String?) -> InspectorHistoryRecord {
        var fields = ["requestIDs": "request"]
        fields["source"] = source
        return .init(id: String(id), receivedAtMs: time, outcome: outcome, fields: fields, arguments: [:], actual: [:])
    }

    func testIndependentOfPageAndReasonButNotReceiptWindowOrSource() throws {
        let db = try InspectorHistoryDatabase(url: nil)
        let t: Int64 = 1_704_000_000_000
        XCTAssertEqual(try db.read(filter: .init(), now: t).distribution?.total, 0)
        var rows = [InspectorHistoryRecord]()
        for i in 0..<120 {
            rows.append(
                report(
                    i, t + Int64(i) * 1000, i % 3 == 0 ? "sampleTimeRepeated" : "fixAccepted",
                    i % 2 == 0 ? "WiFi" : "network"))
        }
        rows.append(report(120, t + 119000, "providerFailed", nil))
        try db.append(rows, now: t + 120000)
        let first = try db.read(filter: .init(), now: t + 120000)
        let d = try XCTUnwrap(first.distribution)
        XCTAssertEqual(d.counts, [80, 40, 1])
        XCTAssertTrue(d.hasFlow)
        XCTAssertEqual(d.flows[""], [0, 0, 1])
        XCTAssertEqual(first.records.count, 50)
        try db.append(report(121, t + 121000, "sampleTimeRepeated", "wifi"), now: t + 121000)
        let focused = InspectorHistoryFilter(
            focus: .source("wifi"), category: "discarded", outcome: "sampleTimeRepeated", ceiling: first.ceiling)
        let hit = try db.read(filter: focused, now: t + 121000)
        XCTAssertEqual(hit.distribution?.counts, [80, 40, 1])
        XCTAssertEqual(hit.distribution?.detail, [40, 20, 0])
        XCTAssertEqual(hit.distribution?.reasons, ["sampleTimeRepeated": 20])
        XCTAssertEqual(hit.newer, 1)
        XCTAssertEqual(hit.records.count, 20)
        XCTAssertNil(try db.read(filter: focused, now: t + 121000, metadataOnly: true).distribution)
        let second = try db.read(filter: .init(ceiling: first.ceiling), offset: 50, now: t + 121000)
        XCTAssertEqual(second.distribution?.detail, d.counts)
        var total = 0
        for i in d.days.indices {
            let selection = ObservationFocus.interval(d.boundaries[i], d.boundaries[i + 1])
            let p = try db.read(filter: .init(focus: selection, ceiling: first.ceiling), now: t + 121000)
            XCTAssertEqual(p.distribution?.detail, d.days[i])
            XCTAssertEqual(p.total, d.days[i].reduce(0, +))
            total += p.total
        }
        XCTAssertEqual(total, 121)
        let single = try XCTUnwrap(db.read(filter: .init(source: "wifi"), now: t + 121000).distribution)
        XCTAssertEqual(single.total, 61)
        XCTAssertFalse(single.hasFlow)
        XCTAssertEqual(try db.read(filter: .init(), now: t + 121000).distribution?.total, 122)
        XCTAssertNil(try db.read(filter: .init(request: "request"), now: t + 121000).distribution)
    }

    func testOldBoundaryRejectsReusedIdentifiersWhenEntireWindowExpires() throws {
        let db = try InspectorHistoryDatabase(url: nil, limits: .init(ageMs: 100))
        try db.append(report(1, 100, "fixAccepted", "system"), now: 100)
        let before = try db.read(filter: .init(), now: 100)
        try db.append(report(2, 201, "fixAccepted", "system"), now: 201)
        let old = try db.read(filter: .init(focus: .source("system"), ceiling: before.ceiling), now: 201)
        XCTAssertTrue(old.selectionExpired)
        XCTAssertEqual(old.total, 0)
        XCTAssertEqual(old.newer, 1)
        XCTAssertGreaterThan(old.retentionRevision, before.retentionRevision)
        XCTAssertEqual(try db.read(filter: .init(), now: 201).total, 1)
    }

    func testUnknownAndMissingSourcesDoNotCreateASplit() throws {
        var d = ObservationDistribution()
        for (i, label) in ["wifi", "wifi", "", "unknown", "unsupported"].enumerated() {
            try d.add(
                1000 + Int64(i), i == 1 ? "discarded" : "accepted", i == 1 ? "sampleTimeRepeated" : "fixAccepted", label
            )
        }
        d.finish()
        XCTAssertFalse(d.hasFlow)
        XCTAssertEqual(d.selecting(.source(""))?.detail, [1, 0, 0])
        XCTAssertEqual(d.selecting(.source("unknown"))?.detail, [1, 0, 0])
        XCTAssertEqual(d.selecting(.source("wifi"))?.reasons["sampleTimeRepeated"], 1)
        XCTAssertNil(d.selecting(.source("system")))
        XCTAssertEqual(d.days.count, 1)
    }

    @MainActor
    func testEmbeddedChartFitsNarrowEnglishLayoutAndUnevenSourceCounts() throws {
        let history = InspectorHistory(runtime: try PuntiviaLocation.configure(), persistent: false)
        defer { history.close() }
        let query = InspectorHistoryQuery(source: history, task: nil, title: nil)
        var graph = ObservationDistribution()
        for (i, source) in ["network", "network", "gnss", "wifi", "offline", "cellular", ""].enumerated() {
            try graph.add(
                1_704_000_000_000 + Int64(i) * 40000, i == 1 ? "discarded" : "accepted",
                i == 1 ? "sampleOutOfOrder" : "fixAccepted", source)
        }
        graph.finish()
        XCTAssertTrue(graph.hasFlow)
        let layout = ObservationChartLayout(graph)
        for centers in [layout.sourceCenters, layout.resultCenters] {
            for (a, b) in zip(centers, centers.dropFirst()) { XCTAssertGreaterThanOrEqual(b - a, 50) }
        }
        let copy = InspectorText(locale: Locale(identifier: "en"))
        XCTAssertEqual(copy.reportCount(1), "1 report")
        XCTAssertEqual(copy.reportCount(10000), "10,000 reports")
        for mode in [ObservationPanel.overview, .time, .relations] {
            let model = InspectorObservationChart(history: query, data: graph, copy: copy, requested: .constant(mode))
            let chart =
                model
                .frame(width: 288).fixedSize(horizontal: false, vertical: true).environment(
                    \.dynamicTypeSize, .accessibility5)
            let host = UIHostingController(rootView: chart)
            let size = host.sizeThatFits(in: CGSize(width: 288, height: 1000))
            XCTAssertEqual(size.width, 288, accuracy: 1)
            XCTAssertEqual(size.height, (mode == .relations ? layout.extent : 294) + 12 + 48 + 44, accuracy: 1)
            let face = ObservationChartFace(frame: CGRect(origin: .zero, size: size))
            if #available(iOS 17, *) {
                face.traitOverrides.preferredContentSizeCategory = .accessibilityExtraExtraExtraLarge
            }
            face.configure(model, mode, true)
            let image = UIGraphicsImageRenderer(size: size).image { _ in face.draw(face.bounds) }
            // A hosting view laid out without a window may have a size but no rendered backing.
            let bitmap = try XCTUnwrap(image.cgImage)
            let center = try XCTUnwrap(
                bitmap.cropping(to: CGRect(x: bitmap.width / 2, y: bitmap.height / 3, width: 1, height: 1)))
            var pixel = [UInt8](repeating: 0, count: 4)
            try pixel.withUnsafeMutableBytes { bytes in
                let context = try XCTUnwrap(
                    CGContext(
                        data: bytes.baseAddress, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4,
                        space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
                context.draw(center, in: CGRect(x: 0, y: 0, width: 1, height: 1))
            }
            XCTAssertEqual(pixel[3], 255)
            XCTAssertLessThan(pixel[0], 255)
            if ProcessInfo.processInfo.environment["PUNTIVIA_CAPTURE_UI"] == "1" {
                let attachment = XCTAttachment(image: image)
                attachment.name = "overview-\(mode)"
                attachment.lifetime = .keepAlways
                add(attachment)
            }
        }
    }

    func testLocalDayGapsAndRepeatedTimestampsPreserveCounts() throws {
        var d = ObservationDistribution()
        let zone = try XCTUnwrap(TimeZone(identifier: "America/New_York"))
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        let day = try XCTUnwrap(cal.date(from: .init(year: 2026, month: 3, day: 7, hour: 23, minute: 59, second: 59)))
        let t = Int64(day.timeIntervalSince1970 * 1000)
        for _ in 0..<9999 { try d.add(t, "accepted", "fixAccepted", "system") }
        try d.add(t + 86_400_000, "discarded", "sampleTimeRepeated", "system")
        d.finish(zone: zone)
        XCTAssertFalse(d.hasFlow)
        XCTAssertEqual(d.days, [[9999, 0, 0], [0, 0, 0], [0, 1, 0]])
        XCTAssertEqual(d.boundaries[2] - d.boundaries[1], 23 * 3_600_000)
        XCTAssertEqual(d.bins.flatMap { $0 }.reduce(0, +), 10000)
    }
}
