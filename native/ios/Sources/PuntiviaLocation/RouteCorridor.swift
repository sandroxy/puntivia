import Foundation

/// Feed one ordered stream into this value. Observations describe distance to a path,
/// independently of provider fences, road assignments and navigation decisions.
public struct RouteCorridor: Sendable {
    public enum Margin: Sendable { case coordinateOnly, reportedAccuracy }
    public enum Side: Sendable { case inside, outside }
    public enum Crossing: Sendable { case entered, exited }
    public enum Evidence: Sendable {
        case inside, outside, unresolved, accuracyUnknown, untimed, repeatedTime, outOfOrder
    }

    public struct Update: Sendable {
        /// Evidence from this sample only. A previous side can survive an unresolved observation.
        public let evidence: Evidence
        public let offsetMeters: Double?
        public let lastConfirmed: Side?
        public let lastConfirmedAtMs: Int64?
        /// Nil on the first firm observation, after breaks and while the side is unchanged.
        public let crossing: Crossing?
        public let exceededGap: Bool
    }

    private let path: RoutePath
    private let margin: Margin
    private let enterMeters: Double
    private let exitMeters: Double
    private let maxGapMs: Int64?
    private var latest: Int64?
    private var confirmedAt: Int64?
    private var side: Side?

    /// Distances are measured from the path. The optional gap runs from the last firm observation.
    public init(path: RoutePath, enterMeters: Double, exitMeters: Double, margin: Margin, maxGapMs: Int64?) throws {
        guard enterMeters.isFinite, exitMeters.isFinite, enterMeters >= 0, enterMeters <= exitMeters,
              maxGapMs.map({ $0 > 0 }) ?? true else {
            throw LocationProblem("invalidPolicy", stage: "routeCorridor")
        }
        self.path = path
        self.enterMeters = enterMeters
        self.exitMeters = exitMeters
        self.margin = margin
        self.maxGapMs = maxGapMs
    }

    public mutating func reset() {
        latest = nil
        confirmedAt = nil
        side = nil
    }

    private func update(_ evidence: Evidence, offset: Double? = nil, crossing: Crossing? = nil, gap: Bool = false) -> Update {
        Update(evidence: evidence, offsetMeters: offset, lastConfirmed: side, lastConfirmedAtMs: confirmedAt,
               crossing: crossing, exceededGap: gap)
    }

    /// Repeated and stale timestamps never advance the stream or refresh a confirmation.
    public mutating func observe(_ sample: TrackAnalysis.Sample) throws -> Update {
        guard sample.coordinate.coordinateSystem == path.coordinateSystem else {
            throw LocationProblem("coordinateSystemMismatch", stage: "routeCorridor")
        }
        if sample.startsSegment { reset() }
        guard let time = sample.sampledAtMs else {
            confirmedAt = nil
            side = nil
            return update(.untimed)
        }
        if let latest, time <= latest {
            return update(time == latest ? .repeatedTime : .outOfOrder)
        }
        let offset = try path.offsetMeters(sample.coordinate)
        latest = time
        var gap = false
        if let maxGapMs, let previous = confirmedAt, time - previous > maxGapMs {
            confirmedAt = nil
            side = nil
            gap = true
        }
        let allowance: Double
        switch margin {
        case .coordinateOnly: allowance = 0
        case .reportedAccuracy:
            guard let accuracy = sample.accuracyMeters else {
                return update(.accuracyUnknown, offset: offset, gap: gap)
            }
            allowance = accuracy
        }
        let current: Side
        if offset + allowance <= enterMeters { current = .inside }
        else if offset - allowance > exitMeters { current = .outside }
        else { return update(.unresolved, offset: offset, gap: gap) }
        var crossing: Crossing?
        if let side, side != current { crossing = current == .inside ? .entered : .exited }
        side = current
        confirmedAt = time
        return update(current == .inside ? .inside : .outside, offset: offset, crossing: crossing, gap: gap)
    }
}
