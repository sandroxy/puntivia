import PuntiviaLocation

/// Edges in playback order. Select existing edges, never join the survivors of a filter.
struct InspectorTrackProfile {
    enum Filter: Int, CaseIterable { case all, changed, same }

    struct Pair {
        let end: Int
        let progressMs: Int64
        let meters: Double
        /// A missing or unknown label is incomparable. A change does not establish a provider switch.
        let comparison: Filter?

        init(end: Int, from a: InspectorTrack.Stop, to b: InspectorTrack.Stop) throws {
            self.end = end
            progressMs = b.progressMs
            meters = try a.coordinate.distance(to: b.coordinate)
            func label(_ raw: String?) -> LocationDetails.Source {
                raw.flatMap { LocationDetails.Source(rawValue: $0.lowercased()) } ?? .unknown
            }
            let left = label(a.source), right = label(b.source)
            comparison = left == .unknown || right == .unknown ? nil : left == right ? .same : .changed
        }
    }

    struct Series {
        let pairs: [Pair]
        let meters: Double
        let peak: Int?
        let zeros: Int
        var maximum: Double { peak.map { pairs[$0].meters } ?? 0 }

        init(_ values: [Pair]) {
            pairs = values
            meters = values.reduce(0) { $0 + $1.meters }
            peak = values.indices.max { values[$0].meters < values[$1].meters }
            zeros = values.filter { $0.meters == 0 }.count
        }

        /// Prefer the pair leading to this fix. At a section start inspect the outgoing pair.
        func near(_ stop: Int, stops: [InspectorTrack.Stop]) -> Int? {
            guard !pairs.isEmpty else { return nil }
            var lo = 0, hi = pairs.count
            while lo < hi {
                let mid = (lo+hi)/2
                if pairs[mid].end < stop { lo = mid+1 } else { hi = mid }
            }
            if lo == pairs.count { return lo-1 }
            let end = pairs[lo].end
            if lo == 0 || end == stop || end == stop+1 { return lo }
            let now = stops[stop].progressMs
            return now-pairs[lo-1].progressMs <= pairs[lo].progressMs-now ? lo-1 : lo
        }

        /// One maximum per display column. All underlying readings remain individually addressable.
        func columns(_ width: Int, duration: Int64) -> [Int?] {
            var bins = [Int?](repeating: nil,count: width+1)
            for (k,p) in pairs.enumerated() {
                let x = Int((Double(p.progressMs) / Double(duration) * Double(width)).rounded())
                if let previous = bins[x], pairs[previous].meters >= p.meters { continue }
                bins[x] = k
            }
            return bins
        }
    }

    let all, changed, same: Series

    init(_ stops: [InspectorTrack.Stop]) throws {
        var edges = [Pair]()
        for i in stops.indices.dropFirst() where stops[i-1].section == stops[i].section {
            edges.append(try Pair(end: i,from: stops[i-1],to: stops[i]))
        }
        all = Series(edges)
        changed = Series(edges.filter { $0.comparison == .changed })
        same = Series(edges.filter { $0.comparison == .same })
    }

    func series(_ filter: Filter) -> Series {
        switch filter {
        case .all: return all
        case .changed: return changed
        case .same: return same
        }
    }
}
