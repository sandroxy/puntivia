import Foundation

/// Tracks projected progress on one continuous section. Never assumes forward travel or road identity.
public struct RouteProgress: Sendable {
    public enum Evidence: Sendable {
        case unique, continuous, ambiguous, unreachable, outside, untimed, repeatedTime, outOfOrder
    }
    public struct Update: Sendable {
        public let evidence: Evidence
        public let candidates: [RoutePath.Match]
        /// Present only for a single plausible projection. All geometric alternatives survive.
        public let selected: RoutePath.Match?
    }
    private let path: RoutePath
    private let offset, ambiguity, speed: Double
    private let gap: Int64
    private var latest, anchorTime: Int64?
    private var progress = 0.0

    public init(path: RoutePath, maxOffsetMeters: Double, ambiguityMeters: Double,
                maxSpeedMetersPerSecond: Double, maxGapMs: Int64) throws {
        try RoutePath.validateTolerances(maxOffsetMeters, ambiguityMeters)
        guard maxSpeedMetersPerSecond.isFinite, maxSpeedMetersPerSecond > 0, maxGapMs > 0 else {
            throw LocationProblem("invalidPolicy", stage: "routeProgress")
        }
        self.path = path
        offset = maxOffsetMeters
        ambiguity = ambiguityMeters
        speed = maxSpeedMetersPerSecond
        gap = maxGapMs
    }

    /// The speed bound applies to projected distance. An ambiguous fix cannot move the anchor.
    public mutating func observe(_ sample: TrackAnalysis.Sample) throws -> Update {
        let all = try path.matches(sample.coordinate, maxOffsetMeters: offset, ambiguityMeters: ambiguity)
        if sample.startsSegment { latest = nil; anchorTime = nil }
        guard let time = sample.sampledAtMs else {
            anchorTime = nil
            return Update(evidence: .untimed, candidates: all, selected: nil)
        }
        if let latest, time <= latest {
            return Update(evidence: time == latest ? .repeatedTime : .outOfOrder, candidates: all, selected: nil)
        }
        latest = time
        if all.isEmpty {
            anchorTime = nil
            return Update(evidence: .outside, candidates: all, selected: nil)
        }
        if let anchorTime, time - anchorTime > gap { self.anchorTime = nil }
        let reach = anchorTime.map { speed * (Double(time - $0) / 1000) } ?? .infinity
        var match: RoutePath.Match?
        for candidate in all where abs(candidate.progressMeters - progress) <= reach {
            if match != nil { return Update(evidence: .ambiguous, candidates: all, selected: nil) }
            match = candidate
        }
        guard let match else { return Update(evidence: .unreachable, candidates: all, selected: nil) }
        let reason: Evidence = anchorTime == nil ? .unique : .continuous
        anchorTime = time
        progress = match.progressMeters
        return Update(evidence: reason, candidates: all, selected: match)
    }
}
