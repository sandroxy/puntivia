import Foundation

/// Local geometry of one continuous directed polyline. No network or location permission is used.
public struct RoutePath: Sendable {
    // Below this distance, rotation and coordinate round trips can change an exact match.
    private static let roundOffMeters = 1e-7

    private struct Leg: Sendable {
        let index: Int
        let start: Double
        let arc: GreatCircleArc
    }

    public struct Match: Sendable {
        /// Zero-based input vertex index. At a shared vertex the incoming leg wins.
        public let segmentIndex: Int
        public let coordinate: GeoPoint
        public let progressMeters, remainingMeters, offsetMeters: Double
    }

    public struct Section: Sendable {
        public let path: RoutePath
        /// Maps a match's segmentIndex to the original zero-based step index.
        public let stepIndices: [Int]
    }

    /// Supply one entry per route step, including empty steps. Never pass rendered connectors.
    public static func sections(_ steps: [[GeoPoint]]) throws -> [Section] {
        var result = [Section](), vertices = [GeoPoint](), indices = [Int]()
        var system: CoordinateSystem?
        func flush() throws {
            guard !vertices.isEmpty else { return }
            result.append(Section(path: try RoutePath(vertices), stepIndices: indices))
            vertices = []
            indices = []
        }
        for (index, step) in steps.enumerated() {
            var distinct = [GeoPoint]()
            for point in step {
                if let system, system != point.coordinateSystem {
                    throw LocationProblem("coordinateSystemMismatch", stage: "routePath")
                }
                system = point.coordinateSystem
                if let last = distinct.last, try GreatCircleArc(last, point).length == 0 { continue }
                distinct.append(point)
            }
            guard distinct.count > 1 else { try flush(); continue }
            let first = distinct[0]
            if let last = vertices.last, last.latitude != first.latitude || last.longitude != first.longitude {
                try flush()
            }
            if vertices.isEmpty { vertices.append(first) }
            for point in distinct.dropFirst() {
                vertices.append(point)
                indices.append(index)
            }
        }
        try flush()
        return result
    }

    public let coordinateSystem: CoordinateSystem
    public let lengthMeters: Double
    private let legs: [Leg]

    public init(_ vertices: [GeoPoint]) throws {
        guard let first = vertices.first else { throw LocationProblem("invalidPath", stage: "routePath") }
        coordinateSystem = first.coordinateSystem
        var length = 0.0, segments = [Leg]()
        for index in vertices.indices.dropFirst() {
            guard vertices[index].coordinateSystem == coordinateSystem else {
                throw LocationProblem("coordinateSystemMismatch", stage: "routePath")
            }
            let arc = try GreatCircleArc(vertices[index-1], vertices[index])
            if arc.length > 0 {
                segments.append(Leg(index: index-1, start: length, arc: arc))
                length += arc.length
            }
        }
        guard !segments.isEmpty else { throw LocationProblem("invalidPath", stage: "routePath") }
        legs = segments
        lengthMeters = length
    }

    /// Great-circle interpolation by distance, with no extrapolation beyond the route.
    public func point(at progressMeters: Double) throws -> GeoPoint {
        guard (0...lengthMeters).contains(progressMeters) else {
            throw LocationProblem("invalidProgress", stage: "routePath")
        }
        var low = 0, high = legs.count - 1
        while low < high {
            let mid = (low + high + 1) / 2
            if legs[mid].start <= progressMeters { low = mid } else { high = mid - 1 }
        }
        let leg = legs[low]
        return try leg.arc.point(progressMeters == lengthMeters ? leg.arc.length : progressMeters - leg.start)
    }

    /// Minimum distance to the finite path, including its ends, without choosing an along-route position.
    public func offsetMeters(_ sample: GeoPoint) throws -> Double {
        guard sample.coordinateSystem == coordinateSystem else {
            throw LocationProblem("coordinateSystemMismatch", stage: "routePath")
        }
        let vector = GreatCircleArc.Vector(sample)
        var minimum = Double.infinity
        for leg in legs {
            minimum = min(minimum, try leg.arc.offset(sample, vector: vector))
            if minimum < Self.roundOffMeters { return 0 }
        }
        return minimum
    }

    /// Local minima in travel order, inside the corridor and within ambiguityMeters of the best
    /// offset. Repeated visits remain distinct. An empty result means outside the corridor.
    public func matches(_ sample: GeoPoint, maxOffsetMeters: Double, ambiguityMeters: Double) throws -> [Match] {
        guard sample.coordinateSystem == coordinateSystem else {
            throw LocationProblem("coordinateSystemMismatch", stage: "routePath")
        }
        try Self.validateTolerances(maxOffsetMeters, ambiguityMeters)
        let target = GreatCircleArc.Vector(sample)
        var candidates = [Match](), nearest = maxOffsetMeters
        var along = legs[0].arc.along(target)
        for (i, leg) in legs.enumerated() {
            let next = i + 1 < legs.count ? legs[i+1].arc.along(target) : 0
            defer { along = next }
            // Neither incident segment may lead closer at an endpoint minimum.
            guard along.isFinite, i == 0 || along > 0, along < leg.arc.length || next == 0 else { continue }
            let point = try leg.arc.point(along)
            let distance = try sample.distance(to: point)
            let offset = distance < Self.roundOffMeters ? 0 : distance
            guard offset <= maxOffsetMeters, offset <= nearest + ambiguityMeters + Self.roundOffMeters else { continue }
            nearest = min(nearest, offset)
            let progress = leg.start + along
            candidates.append(Match(segmentIndex: leg.index, coordinate: point, progressMeters: progress,
                remainingMeters: max(0, lengthMeters - progress), offsetMeters: offset))
        }
        return candidates.filter { $0.offsetMeters <= nearest + ambiguityMeters + Self.roundOffMeters }
    }

    static func validateTolerances(_ maxOffsetMeters: Double, _ ambiguityMeters: Double) throws {
        guard maxOffsetMeters >= 0, maxOffsetMeters < .pi * GreatCircleArc.radius / 2,
              ambiguityMeters.isFinite, ambiguityMeters >= 0 else {
            throw LocationProblem("invalidTolerance", stage: "routePath")
        }
    }
}
