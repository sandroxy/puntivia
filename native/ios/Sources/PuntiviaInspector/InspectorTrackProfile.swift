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
            let left = InspectorTrackSources.label(a.source), right = InspectorTrackSources.label(b.source)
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

    enum Metric: Int { case spacing, accuracy, intervals, speed, sources }

    /// Keep both identities across a metric change. A section's first fix owns its outgoing pair.
    struct Focus {
        let track: InspectorTrack
        var metric: Metric = .spacing {
            didSet { if metric != .sources { isolated = false } }
        }
        var isolated = false
        var source: InspectorTrackSources.Group { track.profile.sources.group(at:point) }
        func adjacent(_ step: Int) -> Int? {
            guard let selection else { return nil }
            if metric == .sources && isolated {
                return track.profile.sources.adjacent(to:point,step:step)
            }
            return (0..<count).contains(selection+step) ? selection+step : nil
        }
        private(set) var filter: Filter = .all
        private(set) var point = 0
        private(set) var pairIndex: Int?
        var series: Series { track.profile.series(filter) }
        var pair: Pair? { pairIndex.map { series.pairs[$0] } }
        var clock: InspectorTrackIntervals.Clock
        var speed: InspectorTrackSpeeds.Mode
        var singlePoint: Bool { metric == .sources || metric == .accuracy || (metric == .speed && speed == .reported) }
        // Time comparisons always cover the original pairs, even when the distance filter is empty.
        var intervalIndex: Int? {
            if filter == .all { return pairIndex }
            return track.profile.all.near(pair?.end ?? point,stops:track.stops)
        }
        var intervalPair: Pair? { intervalIndex.map { track.profile.all.pairs[$0] } }
        var displayedPair: Pair? { metric == .intervals || metric == .speed ? intervalPair : pair }
        var selection: Int? {
            switch metric {
            case .accuracy, .sources: return point
            case .spacing: return pairIndex
            case .intervals: return intervalIndex
            case .speed: return singlePoint ? point : intervalIndex
            }
        }
        var count: Int {
            switch metric {
            case .accuracy, .sources: return track.stops.count
            case .spacing: return series.pairs.count
            case .intervals: return track.profile.all.pairs.count
            case .speed: return track.profile.speeds[speed].values.count
            }
        }

        init(track: InspectorTrack) {
            self.track = track
            let speeds = track.profile.speeds
            speed = speeds.reported.count == 0 && speeds.between.count > 0 ? .between : .reported
            clock = track.receiptTimeline ? .received : .sampled
        }

        mutating func compare(_ group: Filter, at anchor: Int) {
            metric = .spacing
            filter = group
            pairIndex = series.near(anchor,stops:track.stops)
            point = pair?.end ?? anchor
        }

        /// Viewing the outgoing edge at a section start must not change the inspected fix.
        mutating func showSpacing(endingAt index: Int? = nil) {
            metric = .spacing
            filter = .all
            if let index { point = index }
            pairIndex = series.near(point,stops:track.stops)
        }

        mutating func select(_ index: Int) {
            if metric == .spacing {
                pairIndex = index
                point = series.pairs[index].end
            } else {
                point = singlePoint ? index : track.profile.all.pairs[index].end
                // A previous source filter must never redirect a new point to a distant edge.
                let all = track.profile.all
                let incoming = all.near(point,stops:track.stops)
                if filter != .all, let incoming, all.pairs[incoming].comparison != filter { filter = .all }
                pairIndex = filter == .all ? incoming : series.near(point,stops:track.stops)
            }
        }
    }

    /// One value per replay stop, including coincident fixes. Missing radii are not zero.
    struct Accuracy {
        let count: Int
        let largest: Int?
        let minimum, median, maximum: Double?

        init(_ stops: [InspectorTrack.Stop]) {
            let values = stops.compactMap(\.accuracy).sorted()
            let n = values.count
            count = n
            minimum = values.first
            maximum = values.last
            if let max = values.last {
                largest = stops.firstIndex { $0.accuracy == max }
                let low = values[(n-1)/2]
                median = low + (values[n/2]-low)/2
            } else {
                largest = nil
                median = nil
            }
        }

        // A column can be empty, occupied only by missing fixes, or show the widest radius.
        static func columns(_ stops: [InspectorTrack.Stop], width: Int, duration: Int64) -> [Int?] {
            var result = [Int?](repeating:nil,count:width+1)
            for (index, stop) in stops.enumerated() {
                let x = Int((Double(stop.progressMs)/Double(duration)*Double(width)).rounded())
                if let previous = result[x] {
                    guard let radius = stop.accuracy, radius > (stops[previous].accuracy ?? -1) else { continue }
                }
                result[x] = index
            }
            return result
        }
    }

    let sources: InspectorTrackSources
    let speeds: InspectorTrackSpeeds
    let intervals: InspectorTrackIntervals
    let accuracy: Accuracy
    let all, changed, same: Series

    init(_ stops: [InspectorTrack.Stop], reports: InspectorTrackReports) throws {
        var edges = [Pair]()
        for i in stops.indices.dropFirst() where stops[i-1].section == stops[i].section {
            edges.append(try Pair(end: i,from: stops[i-1],to: stops[i]))
        }
        intervals = InspectorTrackIntervals(pairs:edges,stops:stops,reports:reports)
        speeds = InspectorTrackSpeeds(pairs:edges,stops:stops,reports:reports,intervals:intervals)
        sources = InspectorTrackSources(stops:stops,edges:edges)
        accuracy = Accuracy(stops)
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
