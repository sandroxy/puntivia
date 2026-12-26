import Foundation
import PuntiviaLocation

/// Geometry comes from the visible links, not the clock groups used to check rules.
/// Identifiers are always indices into replay, even after a shortcut or a hard break.
final class InspectorLineSource: Sendable {
    let processed: Bool
    let groups: [[Int]]
    let rank: [Int]
    let count, sections: Int
    let adjustable: Bool
    let times: [Double]

    init(_ data: InspectorTrackProcessing,processed: Bool) {
        self.processed = processed
        let stops = data.track.stops
        var groups = [[Int]](), rank = [Int](repeating:-1,count:stops.count)
        var n = 0
        for i in stops.indices {
            if processed && data.effects[i].removed { continue }
            let prior = processed ? data.from[i] : (data.before[i] == nil ? nil : i-1)
            if prior == nil { groups.append([]) }
            else { precondition(groups.last?.last == prior) }
            groups[groups.count-1].append(i)
            rank[i] = n
            n += 1
        }
        self.rank = rank
        self.groups = groups
        count = n
        sections = groups.reduce(0) { $0+($1.count > 1 ? 1 : 0) }
        adjustable = groups.contains { $0.count > 2 }
        times = stops.map { Double($0.progressMs)/Double(data.originalDuration) }
    }
}

final class InspectorTrackLine: Sendable {
    let source: InspectorLineSource
    private final class Shape: Sendable {}
    private let shape: Shape
    let tolerance: Double
    let groups: [[Int]]
    let kept: [Bool]
    let spans: [ClosedRange<Int>?]
    let shortcuts: [Int]
    let count: Int

    init(_ source: InspectorLineSource,tolerance: Double = 0,vertices: [[Int]]? = nil) {
        self.source = source
        shape = Shape()
        self.tolerance = tolerance
        let lines = vertices ?? source.groups
        groups = lines
        var kept = [Bool](repeating:false,count:source.rank.count)
        var spans = [ClosedRange<Int>?](repeating:nil,count:kept.count)
        var shortcuts = [Int](), n = 0
        for line in lines {
            var previous: Int?
            for i in line {
                kept[i] = true
                n += 1
                if let a = previous {
                    let span = a...i
                    if spans[a] == nil { spans[a] = span }
                    for k in a+1...i where source.rank[k] >= 0 { spans[k] = span }
                    if source.rank[i] > source.rank[a]+1 {
                        shortcuts.append(i)
                    }
                }
                previous = i
            }
        }
        self.spans = spans
        self.shortcuts = shortcuts
        self.kept = kept
        count = n
    }

    private init(_ other: InspectorTrackLine,tolerance: Double) {
        self.tolerance = tolerance
        source = other.source
        groups = other.groups
        kept = other.kept
        spans = other.spans
        shortcuts = other.shortcuts
        count = other.count
        shape = other.shape
    }
    func matches(_ other: InspectorTrackLine?) -> Bool { shape === other?.shape }

    func skipped(_ span: ClosedRange<Int>) -> Int {
        source.rank[span.upperBound]-source.rank[span.lowerBound]-1
    }

    func nextChange(after i: Int) -> Int? {
        let end = spans[i]?.upperBound ?? i
        if let first = shortcuts.first(where:{ $0 > end }) { return first }
        return shortcuts.first
    }

    /// Cancelled drags reuse complete geometry splits but cannot deliver stale vertex sets.
    actor Engine {
        private let source: InspectorLineSource
        private let coordinates: [GeoPoint]
        private var lines: [TrackSimplifier?]
        private var last: InspectorTrackLine?
        init(_ source: InspectorLineSource, coordinates: [GeoPoint]) {
            self.source = source
            self.coordinates = coordinates
            lines = Array(repeating:nil,count:source.groups.count)
        }
        func render(_ tolerance: Double) throws -> InspectorTrackLine {
            try Task.checkCancellation()
            if tolerance == 0 {
                let complete = InspectorTrackLine(source)
                last = complete
                return complete
            }
            var result = [[Int]]()
            for (k,group) in source.groups.enumerated() {
                if group.count <= 2 { result.append(group); continue }
                let line: TrackSimplifier
                if let ready = lines[k] { line = ready }
                else {
                    line = try TrackSimplifier(group.map { coordinates[$0] })
                    lines[k] = line
                }
                let indices = try line.indices(toleranceMeters:tolerance)
                result.append(indices.map { group[$0] })
            }
            try Task.checkCancellation()
            let next: InspectorTrackLine
            if let last, result == last.groups { next = InspectorTrackLine(last,tolerance:tolerance) }
            else { next = InspectorTrackLine(source,tolerance:tolerance,vertices:result) }
            last = next
            return next
        }
    }
}

extension InspectorTrackLine {
    func scope(_ i: Int,track: InspectorTrack) -> ClosedRange<Int> {
        let span = spans[i] ?? i...i
        return track.stops[span.lowerBound].report...track.stops[span.upperBound].report
    }

    @MainActor func readings(_ i: Int,data: InspectorTrackProcessing,t: InspectorText) -> [InspectorTrackAnalysis.Reading] {
        let track = data.track
        let state = source.rank[i] < 0 ? "track_line_outside" : !kept[i] ? "track_line_skipped" :
            spans[i] == nil ? "track_line_isolated" : "track_line_kept"
        var rows = [InspectorTrackAnalysis.Reading]()
        func value(_ key: String,_ text: String) { rows.append(.init(.value,t(key)+"    "+text)) }
        rows.append(.init(.heading,String(format:t("track_report_point"),i+1)+"   ·   "+t(state)))
        value(track.receiptTimeline ? "track_received" : "track_sampled",InspectorHistoryText(t:t).date(track.stops[i].timeMs,precise:true))
        if let span = spans[i] {
            value("track_line_span","\(span.lowerBound+1) → \(span.upperBound+1)    ·    "+String(format:t("track_line_omitted"),skipped(span)))
        }
        rows.append(.init(.note,t("track_line_guide")))
        rows.append(.init(.trace,t("track_inspect_reports")))
        rows.append(.init(.heading,t("track_line_base")+"   ·   "+t(source.processed ? "track_line_result" : "track_line_raw")))
        value("track_line_tolerance",InspectorLineTolerance.decimal(tolerance)+" m")
        value("track_line_count","\(source.count) → \(count)")
        value("track_segments",String(source.sections))
        value("track_singles",String(groups.count-source.sections))
        value("track_line_raw",InspectorTrackAnalysis.distance(data.originalMeters)+"    ·    "+InspectorReportSheet.interval(data.originalDuration))
        if track.receiptTimeline { rows.append(.init(.note,t("track_line_receipts"))) }
        rows.append(.init(.note,t("track_line_order")))
        rows.append(.init(.note,t("track_line_repeat")))
        return rows
    }
}
