import Foundation

/// Immutable analysis of host samples in acquisition order. Does not start or change a watch.
public struct TrackAnalysis: Sendable {
    public struct Sample: Sendable {
        public let coordinate: GeoPoint
        public let sampledAtMs: Int64?
        public let accuracyMeters: Double?
        /// Mark the first sample after resuming or changing the acquisition session.
        public let startsSegment: Bool

        public init(_ fix: LocationFix, startsSegment: Bool = false) throws {
            try self.init(coordinate: fix.coordinate, sampledAtMs: fix.sampledAtMs,
                          accuracyMeters: fix.horizontalAccuracyMeters, startsSegment: startsSegment)
        }

        public init(coordinate: GeoPoint, sampledAtMs: Int64?, accuracyMeters: Double? = nil,
                    startsSegment: Bool = false) throws {
            if let time = sampledAtMs, time < 0 { throw LocationProblem("invalidSample", stage: "track") }
            if let value = accuracyMeters, !value.isFinite || value < 0 {
                throw LocationProblem("invalidSample", stage: "track")
            }
            self.coordinate = coordinate
            self.sampledAtMs = sampledAtMs
            self.accuracyMeters = accuracyMeters
            self.startsSegment = startsSegment
        }
    }

    /// Nil disables the corresponding test. No thresholds inferred from the travel mode.
    public struct Policy: Sendable {
        public let maxGapMs: Int64?
        public let maxAccuracyMeters, maxSpeedMetersPerSecond: Double?

        public init(maxGapMs: Int64? = nil, maxAccuracyMeters: Double? = nil,
                    maxSpeedMetersPerSecond: Double? = nil) throws {
            if let gap = maxGapMs, gap <= 0 { throw LocationProblem("invalidPolicy", stage: "track") }
            if let value = maxAccuracyMeters, !value.isFinite || value < 0 {
                throw LocationProblem("invalidPolicy", stage: "track")
            }
            if let speed = maxSpeedMetersPerSecond, !speed.isFinite || speed <= 0 {
                throw LocationProblem("invalidPolicy", stage: "track")
            }
            self.maxGapMs = maxGapMs
            self.maxAccuracyMeters = maxAccuracyMeters
            self.maxSpeedMetersPerSecond = maxSpeedMetersPerSecond
        }

        func excluded(_ sample: Sample) -> Decision? {
            guard let limit = maxAccuracyMeters else { return nil }
            guard let value = sample.accuracyMeters else { return .accuracyUnknown }
            return value > limit ? .poorAccuracy : nil
        }
        func gap(_ delta: Int64) -> Bool { maxGapMs.map { delta > $0 } ?? false }
        func fast(_ a: Sample, _ b: Sample, _ delta: Int64) throws -> Bool {
            guard let limit = maxSpeedMetersPerSecond else { return false }
            return try a.coordinate.distance(to: b.coordinate) / (Double(delta) / 1000) > limit
        }
        // A single excursion is removable only if its replacement edge passes every test.
        func spike(_ a: Sample, _ b: Sample, _ c: Sample) throws -> Bool {
            guard !c.startsSegment, let start = a.sampledAtMs, let middle = b.sampledAtMs,
                  let end = c.sampledAtMs, end > middle, excluded(c) == nil, !gap(end - start) else { return false }
            return try fast(b, c, end - middle) && !fast(a, c, end - start)
        }
    }

    public enum Decision: Sendable {
        case start, continued, gap, speedBreak, untimed
        case repeatedTime, outOfOrder, accuracyUnknown, poorAccuracy, isolatedSpike
    }

    public let samples: [Sample]
    /// One decision per input, including excluded samples.
    public let decisions: [Decision]
    /// Original zero-based sample indices. Segments never bridge a break.
    public let segments: [[Int]]
    /// Absent without a timed edge. A stationary edge measures zero metres.
    public let distanceMeters: Double?
    public let durationMs: Int64?

    public init(_ samples: [Sample], policy: Policy? = nil) throws {
        var recorder = try TrackRecorder(policy: policy ?? Policy(), capacity: max(1, samples.count))
        for sample in samples { try recorder.append(sample) }
        self = recorder.finish()
    }

    init(samples: [Sample], decisions: [Decision], durationMs: Int64?, distanceMeters: Double?) {
        self.samples = samples
        self.decisions = decisions
        self.durationMs = durationMs
        self.distanceMeters = distanceMeters
        var groups = [[Int]]()
        for (index, decision) in decisions.enumerated() {
            switch decision {
            case .start, .gap, .speedBreak, .untimed: groups.append([index])
            case .continued: groups[groups.count - 1].append(index)
            default: continue
            }
        }
        segments = groups
    }

    /// Order-aware Douglas–Peucker per segment. Zero disables simplification. Totals never use the display path.
    public func simplified(toleranceMeters: Double) throws -> [[Int]] {
        guard toleranceMeters.isFinite, toleranceMeters >= 0 else {
            throw LocationProblem("invalidTolerance", stage: "track")
        }
        if toleranceMeters == 0 { return segments }
        return try segments.map { group -> [Int] in
            guard group.count > 2 else { return group }
            let line = try TrackSimplifier(group.map { samples[$0].coordinate })
            return try line.indices(toleranceMeters,cancellable:false).map { group[$0] }
        }
    }
}
