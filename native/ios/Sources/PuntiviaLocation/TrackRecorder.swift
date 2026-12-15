import Foundation

/// Single-owner recording of one ordered stream. Location subscription and persistence remain host-owned.
public struct TrackRecorder: Sendable {
    public enum State: Sendable { case recording, paused, finished }
    public struct Update: Sendable {
        public let index: Int
        public let decision: TrackAnalysis.Decision
        /// A speed break can be reclassified only by its immediate successor.
        public let isolatedSpikeIndex: Int?
        public let edgeSpeedMetersPerSecond: Double?
    }

    private let capacity: Int
    private let policy: TrackAnalysis.Policy
    private var samples = [TrackAnalysis.Sample]()
    private var decisions = [TrackAnalysis.Decision]()
    private var previous: TrackAnalysis.Sample?
    private var beforeJump: TrackAnalysis.Sample?
    private var watermark: Int64?
    private var duration: Int64 = 0
    private var distance = 0.0
    private var resumed = false
    public private(set) var state: State = .recording
    public var sampleCount: Int { samples.count }
    public var durationMs: Int64? { duration > 0 ? duration : nil }
    public var distanceMeters: Double? { duration > 0 ? distance : nil }
    /// Includes stationary intervals and excludes interruptions.
    public var averageSpeedMetersPerSecond: Double? { duration > 0 ? distance / (Double(duration)/1000) : nil }

    /// No samples are evicted. At capacity, finish and start a new segment explicitly.
    public init(policy: TrackAnalysis.Policy, capacity: Int) throws {
        guard capacity > 0 else { throw LocationProblem("invalidCapacity", stage: "track") }
        self.capacity = capacity
        self.policy = policy
    }

    public mutating func pause() throws {
        guard state == .recording else { throw LocationProblem("invalidState", stage: "track") }
        state = .paused
    }

    public mutating func resume() throws {
        guard state == .paused else { throw LocationProblem("invalidState", stage: "track") }
        state = .recording
        resumed = true
    }

    public mutating func finish() -> TrackAnalysis {
        state = .finished
        return snapshot()
    }

    public func snapshot() -> TrackAnalysis {
        TrackAnalysis(samples: samples, decisions: decisions, durationMs: durationMs, distanceMeters: distanceMeters)
    }

    @discardableResult public mutating func append(_ fix: LocationFix) throws -> Update {
        try append(TrackAnalysis.Sample(fix))
    }

    /// Amortized constant work. Failed appends leave the entire stream unchanged.
    @discardableResult public mutating func append(_ input: TrackAnalysis.Sample) throws -> Update {
        guard state == .recording else { throw LocationProblem("invalidState", stage: "track") }
        let index = samples.count
        guard index < capacity else { throw LocationProblem("capacityReached", stage: "track") }
        if let first = samples.first, input.coordinate.coordinateSystem != first.coordinate.coordinateSystem {
            throw LocationProblem("coordinateSystemMismatch", stage: "track")
        }
        let sample = resumed && !input.startsSegment
            ? try TrackAnalysis.Sample(coordinate: input.coordinate, sampledAtMs: input.sampledAtMs,
                                       accuracyMeters: input.accuracyMeters, startsSegment: true) : input
        var anchor = sample.startsSegment ? nil : previous
        let last = sample.startsSegment ? nil : watermark
        var spike = false
        if let beforeJump, let previous, try policy.spike(beforeJump, previous, sample) {
            anchor = beforeJump
            spike = true
        }
        let next: TrackAnalysis.Decision
        var speed: Double?
        if let time = sample.sampledAtMs, let last, time <= last {
            next = time == last ? .repeatedTime : .outOfOrder
        } else if let reason = policy.excluded(sample) {
            next = reason
        } else if let anchor, let start = anchor.sampledAtMs, let time = sample.sampledAtMs {
            let delta = time - start
            if policy.gap(delta) { next = .gap }
            else if try policy.fast(anchor, sample, delta) { next = .speedBreak }
            else {
                let (sum, overflow) = duration.addingReportingOverflow(delta)
                guard !overflow else { throw LocationProblem("durationOverflow", stage: "track") }
                let edge = try anchor.coordinate.distance(to: sample.coordinate)
                distance += edge
                duration = sum
                speed = edge / (Double(delta) / 1000)
                next = .continued
            }
        } else { next = sample.sampledAtMs == nil ? .untimed : .start }
        if spike { decisions[index - 1] = .isolatedSpike }
        beforeJump = next == .speedBreak ? anchor : nil
        if next != .repeatedTime && next != .outOfOrder {
            watermark = sample.sampledAtMs ?? last
            previous = next == .accuracyUnknown || next == .poorAccuracy || sample.sampledAtMs == nil ? nil : sample
        }
        resumed = false
        samples.append(sample)
        decisions.append(next)
        return Update(index: index, decision: next, isolatedSpikeIndex: spike ? index - 1 : nil, edgeSpeedMetersPerSecond: speed)
    }
}
