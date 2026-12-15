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

        fileprivate func excluded(_ sample: Sample) -> Decision? {
            guard let limit = maxAccuracyMeters else { return nil }
            guard let value = sample.accuracyMeters else { return .accuracyUnknown }
            return value > limit ? .poorAccuracy : nil
        }
        fileprivate func gap(_ delta: Int64) -> Bool { maxGapMs.map { delta > $0 } ?? false }
        fileprivate func fast(_ a: Sample, _ b: Sample, _ delta: Int64) throws -> Bool {
            guard let limit = maxSpeedMetersPerSecond else { return false }
            return try a.coordinate.distance(to: b.coordinate) / (Double(delta) / 1000) > limit
        }
        // A single excursion is removable only if its replacement edge passes every test.
        fileprivate func spike(_ a: Sample, _ b: Sample, _ c: Sample) throws -> Bool {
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
        let policy = try policy ?? Policy()
        if let first = samples.first, samples.contains(where: { $0.coordinate.coordinateSystem != first.coordinate.coordinateSystem }) {
            throw LocationProblem("coordinateSystemMismatch", stage: "track")
        }
        self.samples = samples
        var results = [Decision](), groups = [[Int]]()
        var previous: Sample?, watermark: Int64?
        var metres = 0.0, duration: Int64 = 0
        for (i, sample) in samples.enumerated() {
            if sample.startsSegment { previous = nil; watermark = nil }
            if let time = sample.sampledAtMs {
                if let last = watermark, time <= last {
                    results.append(time == last ? .repeatedTime : .outOfOrder)
                    continue
                }
                watermark = time
            }
            if let exclusion = policy.excluded(sample) {
                results.append(exclusion)
                previous = nil
                continue
            }
            let decision: Decision
            if let a = previous, let last = a.sampledAtMs, let time = sample.sampledAtMs {
                let delta = time - last
                if policy.gap(delta) { decision = .gap }
                else if try policy.fast(a, sample, delta) {
                    if i+1 < samples.count, try policy.spike(a, sample, samples[i+1]) {
                        results.append(.isolatedSpike)
                        continue
                    }
                    decision = .speedBreak
                } else {
                    decision = .continued
                    metres += try a.coordinate.distance(to: sample.coordinate)
                    let (sum, overflow) = duration.addingReportingOverflow(delta)
                    if overflow { throw LocationProblem("durationOverflow", stage: "track") }
                    duration = sum
                }
            } else { decision = sample.sampledAtMs == nil ? .untimed : .start }
            if decision == .continued { groups[groups.count-1].append(i) }
            else { groups.append([i]) }
            results.append(decision)
            previous = sample.sampledAtMs == nil ? nil : sample
        }
        decisions = results
        segments = groups
        durationMs = duration == 0 ? nil : duration
        distanceMeters = duration == 0 ? nil : metres
    }

    /// Order-aware Douglas–Peucker per segment. Zero disables simplification. Totals never use the display path.
    public func simplified(toleranceMeters: Double) throws -> [[Int]] {
        guard toleranceMeters.isFinite, toleranceMeters >= 0 else {
            throw LocationProblem("invalidTolerance", stage: "track")
        }
        if toleranceMeters == 0 { return segments }
        return try segments.map { group -> [Int] in
            guard group.count > 2 else { return group }
            let last = group.count - 1
            var keep = [Bool](repeating: false, count: group.count)
            keep[0] = true
            keep[last] = true
            var ranges = [(0, last)]
            while let (left, right) = ranges.popLast() {
                guard let split = try splitIndex(group, left: left, right: right, tolerance: toleranceMeters)
                else { continue }
                keep[split] = true
                if left+1 < split { ranges.append((left, split)) }
                if split+1 < right { ranges.append((split, right)) }
            }
            return group.indices.compactMap { keep[$0] ? group[$0] : nil }
        }
    }

    private func splitIndex(_ group: [Int], left: Int, right: Int, tolerance: Double) throws -> Int? {
        let arc: GreatCircleArc
        do {
            arc = try GreatCircleArc(samples[group[left]].coordinate, samples[group[right]].coordinate)
        } catch let problem as LocationProblem where problem.code == "ambiguousArc" {
            // Opposite ends have no unique shortcut. Retain a real intermediate observation.
            return left + (right - left) / 2
        }
        var furthest = 0.0, largest = tolerance, split: Int?
        for k in (left+1)..<right {
            let sample = samples[group[k]].coordinate
            let station = arc.along(GreatCircleArc.Vector(sample))
            // A replacement line must pass the observations in order, even on the same street.
            if station.isFinite { furthest = max(furthest, station) }
            let error = try sample.distance(to: arc.point(furthest))
            if error > largest {
                split = k
                largest = error
            }
        }
        return split
    }
}
