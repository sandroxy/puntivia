import Foundation

/// Display indices for one continuous line with no time or filtering policy.
/// Use one instance per segment, serially off the main thread. Only completed
/// splits are cached, so cancellation never exposes an incomplete result.
public final class TrackSimplifier {
    private let points: [GeoPoint]
    private struct Range {
        let start, end: Int
        var error: Double
        var children = 0
        init(_ start: Int, _ end: Int) {
            self.start = start
            self.end = end
            error = end-start < 2 ? 0 : -1
        }
    }
    // Flat storage keeps teardown iterative even for highly unbalanced lines.
    private var ranges: [Range]

    public init(_ coordinates: [GeoPoint]) throws {
        if let first = coordinates.first, coordinates.contains(where: { $0.coordinateSystem != first.coordinateSystem }) {
            throw LocationProblem("coordinateSystemMismatch",stage:"track")
        }
        points = coordinates
        ranges = [Range(0,coordinates.count-1)]
    }

    /// Return indices in order. Zero preserves all vertices. Supports task cancellation.
    public func indices(toleranceMeters: Double) throws -> [Int] {
        try indices(toleranceMeters,cancellable:true)
    }

    func indices(_ tolerance: Double,cancellable: Bool) throws -> [Int] {
        guard tolerance.isFinite, tolerance >= 0 else { throw LocationProblem("invalidTolerance",stage:"track") }
        if cancellable { try Task.checkCancellation() }
        guard tolerance > 0, points.count > 2 else { return Array(points.indices) }
        var output = [0], pending = [0]
        while let i = pending.popLast() {
            if cancellable { try Task.checkCancellation() }
            if ranges[i].error < 0 {
                let range = ranges[i]
                let (split,maxError) = try evaluate(range,cancellable:cancellable)
                if let split {
                    ranges[i].children = ranges.count
                    ranges.append(Range(range.start,split))
                    ranges.append(Range(split,range.end))
                }
                ranges[i].error = maxError
            }
            let range = ranges[i]
            if range.error > tolerance {
                pending.append(range.children+1)
                pending.append(range.children)
            } else { output.append(range.end) }
        }
        return output
    }

    private func evaluate(_ range: Range,cancellable: Bool) throws -> (Int?,Double) {
        let arc: GreatCircleArc
        do { arc = try GreatCircleArc(points[range.start],points[range.end]) }
        catch let problem as LocationProblem where problem.code == "ambiguousArc" {
            return (range.start+(range.end-range.start)/2,.infinity)
        }
        var furthest = 0.0, largest = 0.0, split: Int?
        for i in (range.start+1)..<range.end {
            if cancellable && i & 127 == 0 { try Task.checkCancellation() }
            let sample = points[i]
            let station = arc.along(GreatCircleArc.Vector(sample))
            // A shortcut must visit the samples in order, including a same-road reversal.
            if station.isFinite { furthest = max(furthest,station) }
            let error = try sample.distance(to:arc.point(furthest))
            if error > largest { split = i; largest = error }
        }
        return (split,largest)
    }
}
