import Foundation

/// Random access on the measured timeline. Never injects positions or starts a timer.
public struct TrackPlayback: Sendable {
    public struct Frame: Sendable {
        public let segmentIndex, fromIndex, toIndex: Int
        public let progressMs, sampledAtMs: Int64
        public let coordinate: GeoPoint
        public let interpolated: Bool
    }
    private struct Edge: Sendable {
        let segment, from, to: Int
        let start: Int64
    }
    private let analysis: TrackAnalysis
    private let edges: [Edge]
    public let durationMs: Int64

    public init(_ analysis: TrackAnalysis) throws {
        guard let duration = analysis.durationMs else { throw LocationProblem("missingTimedEdge", stage: "playback") }
        var edges = [Edge](), time: Int64 = 0
        for (index, group) in analysis.segments.enumerated() {
            for (a, b) in zip(group, group.dropFirst()) {
                guard let start = analysis.samples[a].sampledAtMs, let end = analysis.samples[b].sampledAtMs else {
                    throw LocationProblem("missingTimedEdge", stage: "playback")
                }
                edges.append(Edge(segment: index, from: a, to: b, start: time))
                time += end - start
            }
        }
        self.analysis = analysis
        self.edges = edges
        durationMs = duration
    }

    /// A shared boundary belongs to the next measured segment. The last frame is inclusive.
    public func frame(at progressMs: Int64) throws -> Frame {
        guard (0...durationMs).contains(progressMs) else { throw LocationProblem("invalidProgress", stage: "playback") }
        var low = 0, high = edges.count - 1
        while low < high {
            let mid = low + (high - low + 1) / 2
            if edges[mid].start <= progressMs { low = mid } else { high = mid - 1 }
        }
        let edge = edges[low], from = analysis.samples[edge.from], to = analysis.samples[edge.to]
        guard let first = from.sampledAtMs, let last = to.sampledAtMs else {
            throw LocationProblem("missingTimedEdge", stage: "playback")
        }
        let elapsed = progressMs - edge.start
        let interpolated = elapsed > 0 && elapsed < last - first
        let point: GeoPoint
        if interpolated {
            let arc = try GreatCircleArc(from.coordinate, to.coordinate)
            point = try arc.point(arc.length * (Double(elapsed) / Double(last - first)))
        } else { point = elapsed == 0 ? from.coordinate : to.coordinate }
        return Frame(segmentIndex: edge.segment, fromIndex: edge.from, toIndex: edge.to,
                     progressMs: progressMs, sampledAtMs: first + elapsed, coordinate: point, interpolated: interpolated)
    }

    /// Supply elapsed host time since the last seek or rate change, excluding pauses.
    public func advance(fromMs: Int64, elapsedMs: Int64, rate: Double) throws -> Frame {
        guard (0...durationMs).contains(fromMs), elapsedMs >= 0 else {
            throw LocationProblem("invalidProgress", stage: "playback")
        }
        guard rate.isFinite, rate > 0 else { throw LocationProblem("invalidRate", stage: "playback") }
        let delta = rate == 1 ? elapsedMs : Int64(exactly: (Double(elapsedMs) * rate).rounded(.down)) ?? .max
        return try frame(at: fromMs + min(durationMs - fromMs, delta))
    }
}
