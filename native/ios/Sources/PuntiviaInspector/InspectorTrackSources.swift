import PuntiviaLocation

/// Index the original observations. A label is neither a time span nor a provider diagnosis.
struct InspectorTrackSources {
    typealias Source = LocationDetails.Source
    typealias Pair = InspectorTrackProfile.Pair
    static func label(_ value: String?) -> Source {
        value.flatMap { Source(rawValue:$0.lowercased()) } ?? .unknown
    }

    struct Group {
        let label: Source
        let points: [Int]
        let accuracy: InspectorTrackProfile.Accuracy
        let sequence: InspectorTrackProfile.Series

        /// Prefer the nearest observation in recording order, including at equal timestamps.
        func nearest(to point: Int) -> Int {
            var lo = 0, hi = points.count
            while lo < hi {
                let mid = (lo+hi)/2
                if points[mid] < point { lo = mid+1 } else { hi = mid }
            }
            if lo == 0 { return points[0] }
            if lo == points.count || point-points[lo-1] <= points[lo]-point { return points[lo-1] }
            return points[lo]
        }
    }

    let groups: [Group]
    private let rows, ranks: [Int]
    func group(at point: Int) -> Group { groups[rows[point]] }
    func row(at point: Int) -> Int { rows[point] }
    func adjacent(to point: Int, step: Int) -> Int? {
        let list = group(at:point).points, next = ranks[point] + step
        return list.indices.contains(next) ? list[next] : nil
    }

    init(stops: [InspectorTrack.Stop], edges: [Pair]) {
        let keys = stops.map { Self.label($0.source) }
        let byLabel = Dictionary(grouping:stops.indices) { keys[$0] }
        let same = Dictionary(grouping:edges.filter { $0.comparison == .same }) { keys[$0.end] }
        let order: [Source] = [.gnss,.wifi,.cellular,.network,.system,.offline,.cache,.unknown]
        var rows = [Int](repeating:0,count:stops.count), ranks = rows
        var groups = [Group]()
        for label in order {
            guard let points = byLabel[label] else { continue }
            for (index,point) in points.enumerated() {
                ranks[point] = index
                rows[point] = groups.count
            }
            groups.append(Group(label:label,points:points,accuracy:.init(points.map { stops[$0] }),
                                sequence:.init(same[label] ?? [])))
        }
        self.rows = rows
        self.ranks = ranks
        self.groups = groups
    }
}
