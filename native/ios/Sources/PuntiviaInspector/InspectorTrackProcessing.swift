import Foundation
import PuntiviaLocation

/// A reversible projection of replay stops. All references remain indices into the original snapshot.
final class InspectorTrackProcessing {
    enum Layer: Int, CaseIterable { case original, overlay, result }
    enum Rule: Int, CaseIterable {
        case gap, accuracy, speed
        var id: String { ["trackGapLimit","trackAccuracyLimit","trackSpeedLimit"][rawValue] }
        var key: String { ["track_limit_gap","track_limit_accuracy","track_limit_speed"][rawValue] }
        var unit: String { ["s","m","m/s"][rawValue] }
        var error: String { ["track_invalid_gap","track_invalid_accuracy","track_invalid_speed"][rawValue] }

        func accepts(_ text: String) -> Bool {
            let value = text.trimmingCharacters(in:.whitespacesAndNewlines)
            if value.isEmpty { return true }
            guard value.utf8.allSatisfy({ (48...57).contains($0) || $0 == 46 }),
                  let number = Double(value), number.isFinite else { return false }
            if self == .gap { return Self.milliseconds(value) != nil }
            return number > 0 || (self == .accuracy && !value.contains(where:{ $0 != "0" && $0 != "." }))
        }

        static func milliseconds(_ text: String) -> Int64? {
            let parts = text.split(separator:".",omittingEmptySubsequences:false)
            guard parts.count <= 2, !parts.isEmpty else { return nil }
            let fraction = parts.count == 2 ? String(parts[1]) : ""
            guard fraction.count <= 3, let ms = Int64(String(parts[0])+fraction+String(repeating:"0",count:3-fraction.count)),
                  ms > 0 else { return nil }
            return ms
        }
    }

    struct Rules: Codable, Equatable {
        var gap = "", accuracy = "", speed = ""
        subscript(_ rule: Rule) -> String {
            get { switch rule { case .gap: return gap; case .accuracy: return accuracy; case .speed: return speed } }
            set { switch rule { case .gap: gap = newValue; case .accuracy: accuracy = newValue; case .speed: speed = newValue } }
        }
        var count: Int { Rule.allCases.filter { !self[$0].isEmpty }.count }
        var usesClock: Bool { !gap.isEmpty || !speed.isEmpty }

        func policy() throws -> TrackAnalysis.Policy {
            guard Rule.allCases.allSatisfy({ $0.accepts(self[$0]) }) else { throw LocationProblem("invalidPolicy",stage:"track") }
            return try .init(maxGapMs:Rule.milliseconds(gap), maxAccuracyMeters:Double(accuracy), maxSpeedMetersPerSecond:Double(speed))
        }
    }

    enum Effect {
        case kept, gap, speedBreak, accuracyUnknown, poorAccuracy, spike
        var removed: Bool { self == .spike || self == .accuracyUnknown || self == .poorAccuracy }
        var cut: Bool { self == .gap || self == .speedBreak }
        var key: String {
            switch self {
            case .kept: return "track_kept"
            case .gap: return "track_gap_cut"
            case .speedBreak: return "track_speed_cut"
            case .accuracyUnknown: return "track_accuracy_unknown"
            case .poorAccuracy: return "track_accuracy_cut"
            case .spike: return "track_spike"
            }
        }
    }

    let track: InspectorTrack
    let rules: Rules
    let effects: [Effect]
    let changes: [Int]
    let timedEdges: Int
    let retained, sections, singles: Int
    let meters: Double?
    let durationMs: Int64?
    /// An after-edge ends at the array index and starts at this original stop.
    let from: [Int?]
    let before, after: [Double?]
    let ceiling, originalMeters: Double
    let originalDuration: Int64

    init(_ track: InspectorTrack, rules draft: Rules = Rules()) throws {
        guard let playback = track.playback, playback.durationMs > 0, let total = track.distanceMeters else {
            throw LocationProblem("invalidSample",stage:"track")
        }
        originalDuration = playback.durationMs
        originalMeters = total
        self.track = track
        var rules = draft
        for rule in Rule.allCases { rules[rule] = draft[rule].trimmingCharacters(in:.whitespacesAndNewlines) }
        self.rules = rules
        let stops = track.stops, count = stops.count
        let policy = try rules.policy()
        var timed = 0, samples = [TrackAnalysis.Sample]()
        samples.reserveCapacity(count)
        // The public recorder splits at untimed samples and drops repeated clocks. Isolate
        // these boundaries for rule evaluation, preserving the replay's own adjacency below.
        for (i,p) in stops.enumerated() {
            let time = track.reports[p.report].sampled
            let adjacent = i > 0 && stops[i-1].section == p.section
            let checked = adjacent && Self.interval(track,i-1,i) != nil
            if checked { timed += 1 }
            samples.append(try .init(coordinate:p.coordinate,sampledAtMs:time,accuracyMeters:p.accuracy,startsSegment:!checked))
        }
        guard !rules.usesClock || timed > 0 else { throw LocationProblem("invalidPolicy",stage:"track") }
        timedEdges = timed
        let analysis = try TrackAnalysis(samples,policy:policy)
        effects = try analysis.decisions.map { decision in
            switch decision {
            case .gap: return .gap
            case .speedBreak: return .speedBreak
            case .accuracyUnknown: return .accuracyUnknown
            case .poorAccuracy: return .poorAccuracy
            case .isolatedSpike: return .spike
            case .start,.continued,.untimed: return .kept
            case .outOfOrder,.repeatedTime: throw LocationProblem("invalidSample",stage:"track")
            }
        }
        var edits = [Int](), edges = [Int?](repeating:nil,count:count)
        var original = [Double?](repeating:nil,count:count), result = original
        for pair in track.profile.all.pairs { original[pair.end] = pair.meters }
        var points = 0, runs = 0, alone = 0, elapsed: Int64 = 0, distance = 0.0
        for i in stops.indices {
            let effect = effects[i]
            if effect != .kept { edits.append(i) }
            if effect.removed { continue }
            points += 1
            // Only a confirmed isolated excursion permits a replacement edge.
            let a = i > 0 && effects[i-1] == .spike ? i-2 : i-1
            guard a >= 0, !effect.cut, !effects[a].removed, stops[a].section == stops[i].section else {
                alone += 1
                continue
            }
            if edges[a] == nil { runs += 1; alone -= 1 }
            edges[i] = a
            let d = try original[i].flatMap { a == i-1 ? $0 : nil } ?? stops[a].coordinate.distance(to:stops[i].coordinate)
            result[i] = d
            distance += d
            elapsed += stops[i].progressMs-stops[a].progressMs
        }
        changes = edits
        retained = points
        sections = runs
        singles = alone
        from = edges
        before = original
        after = result
        meters = runs > 0 ? distance : nil
        durationMs = runs > 0 ? elapsed : nil
        ceiling = max(track.profile.all.maximum,result.compactMap { $0 }.max() ?? 0)
    }

    static func interval(_ track: InspectorTrack,_ a: Int,_ b: Int) -> Int64? {
        guard let start = track.reports[track.stops[a].report].sampled,
              let end = track.reports[track.stops[b].report].sampled, end > start else { return nil }
        return end-start
    }

    func unchecked(_ i: Int) -> Bool {
        rules.usesClock && before[i] != nil && Self.interval(track,i-1,i) == nil
    }

    /// Report numbers include unused callbacks between the fixes that support the decision.
    func scope(at i: Int) -> ClosedRange<Int> {
        let start: Int
        if let prior = from[i] { start = prior }
        else if before[i] != nil && (!effects[i].removed || effects[i] == .spike || unchecked(i)) { start = i-1 }
        else { start = i }
        let end = effects[i] == .spike ? i+1 : i
        return track.stops[start].report...track.stops[end].report
    }

    func nextChange(after point: Int) -> Int? {
        changes.first { $0 > point } ?? changes.first
    }

    func nearest(_ fraction: Double) -> Int {
        let stops = track.stops
        let position = (Double(originalDuration)*min(1,max(0,fraction))).rounded()
        let time = Int64(exactly:position) ?? originalDuration
        let i = track.lastStop(at:time)
        if i+1 < stops.count && time-stops[i].progressMs > stops[i+1].progressMs-time { return i+1 }
        return i
    }
}
