import Foundation

/// Only the effective conditions, observed outcome and a bounded set of receipt references
/// are retained. Local sketches resolve their coordinates from the original archive.
struct InspectorTrial: Codable, Equatable {
    typealias Processing = InspectorTrackProcessing
    enum Base: String, Codable { case rules, raw, processed }
    enum Decision: String, Codable {
        case kept, gap, speedBreak, accuracyUnknown, poorAccuracy, spike, join, unchecked
        case outside, isolated, vertex, omitted

        init(_ effect: Processing.Effect) {
            switch effect {
            case .kept: self = .kept
            case .gap: self = .gap
            case .speedBreak: self = .speedBreak
            case .accuracyUnknown: self = .accuracyUnknown
            case .poorAccuracy: self = .poorAccuracy
            case .spike: self = .spike
            }
        }

        var title: String {
            switch self {
            case .kept: return "track_kept"
            case .gap: return "track_gap_cut"
            case .speedBreak: return "track_speed_cut"
            case .accuracyUnknown: return "track_accuracy_unknown"
            case .poorAccuracy: return "track_accuracy_cut"
            case .spike: return "track_spike"
            case .join: return "trial_joined"
            case .unchecked: return "trial_unchecked"
            case .outside: return "track_line_outside"
            case .isolated: return "track_line_isolated"
            case .vertex: return "track_line_kept"
            case .omitted: return "track_line_skipped"
            }
        }
    }

    let base: Base
    let rules: Processing.Rules
    let tolerance: Double
    let report: Int
    let identity: String
    let decision: Decision
    let original, baseline, result, skipped: Int
    let samples: [Int]
    /// Bits in receipt order, for at most three adjacent fixes in the rule comparison.
    let retained, links: Int

    var key: String {
        let gap = Processing.Rule.milliseconds(rules.gap).map { String($0) } ?? ""
        func number(_ value: String) -> String { Double(value).map { String($0.bitPattern) } ?? "" }
        return [base.rawValue,String(report),gap,number(rules.accuracy),number(rules.speed),String(tolerance.bitPattern)].joined(separator:":")
    }

    static func mark(_ data: Processing, _ line: InspectorTrackLine?, _ i: Int) -> InspectorReviewMark? {
        guard line != nil || data.rules.count > 0 else { return nil }
        let track = data.track, stops = track.stops, selected = stops[i].report
        let span = line?.scope(i,track:track) ?? data.scope(at:i)
        let base: Base, decision: Decision, count: Int, result: Int
        var samples = [Int](), retained = 0, links = 0, skipped = 0
        if let line {
            base = line.source.processed ? .processed : .raw
            count = line.source.count
            result = line.count
            let edge = line.spans[i]
            decision = line.source.rank[i] < 0 ? .outside : !line.kept[i] ? .omitted : edge == nil ? .isolated : .vertex
            if let edge { skipped = line.skipped(edge) }
            let a = edge?.lowerBound ?? i, b = edge?.upperBound ?? i, step = 1+skipped/96
            for j in a...b where j == a || j == i || j == b ||
                (line.source.rank[j] >= 0 && (line.source.rank[j]-line.source.rank[a]) % step == 0) {
                samples.append(stops[j].report)
            }
        } else {
            base = .rules
            if let start = data.from[i], start < i-1 { decision = .join }
            else if data.effects[i] == .kept && data.unchecked(i) { decision = .unchecked }
            else { decision = Decision(data.effects[i]) }
            count = track.measured
            result = data.retained
            let first = decision == .join ? i-2 : max(0,i-1)
            let last = decision == .join ? i : min(stops.count-1,i+1)
            var previous: Int?
            for j in first...last where stops[j].section == stops[i].section {
                if !data.effects[j].removed {
                    retained |= 1 << samples.count
                    if let previous, data.from[j] == previous { links |= 1 << samples.count }
                    previous = j
                }
                samples.append(stops[j].report)
            }
        }
        let trial = Self(base:base,rules:base == .raw ? .init() : data.rules,tolerance:line?.tolerance ?? 0,
                         report:selected,identity:track.reports[selected].id,decision:decision,original:track.measured,
                         baseline:count,result:result,skipped:skipped,samples:samples,retained:retained,links:links)
        return .init(id:UUID(),reading:base == .rules ? .rules : .line,first:span.lowerBound,last:span.upperBound,
                     startID:track.reports[span.lowerBound].id,endID:track.reports[span.upperBound].id,
                     frame:nil,name:"",period:track.recording?.period,trial:trial)
    }

    func valid(_ track: InspectorTrack, span: ClosedRange<Int>) -> Bool {
        guard span.contains(report), track.reports[report].id == identity, original == track.measured,
              samples.count <= 99, samples.contains(report), tolerance.isFinite, tolerance >= 0,
              (base == .raw) == (rules.count == 0) else { return false }
        var previous = 0, section: Int?
        for n in samples {
            guard n > previous, n <= track.reports.count, let j = track.reports.stop(n),
                  section == nil || section == track.stops[j].section else { return false }
            section = track.stops[j].section
            previous = n
        }
        return base == .rules ? samples.count <= 3 : samples.first == span.lowerBound && samples.last == span.upperBound
    }

    struct Calculation {
        let data: Processing
        let line: InspectorTrackLine?
        let current: InspectorReviewMark
    }

    /// Materialize only on explicit request. No work is scheduled for collapsed rows.
    func calculate(_ track: InspectorTrack) async throws -> Calculation {
        try Task.checkCancellation()
        let data = try Processing(track,rules:rules)
        var line: InspectorTrackLine?
        if base != .rules {
            let source = InspectorLineSource(data,processed:base == .processed)
            guard source.sections > 0 else { throw CocoaError(.fileReadCorruptFile) }
            let engine = InspectorTrackLine.Engine(source,coordinates:track.stops.map(\.coordinate))
            line = try await engine.render(tolerance)
        }
        try Task.checkCancellation()
        guard let i = track.reports.stop(report), let current = Self.mark(data,line,i) else { throw CocoaError(.fileReadCorruptFile) }
        return .init(data:data,line:line,current:current)
    }
}
