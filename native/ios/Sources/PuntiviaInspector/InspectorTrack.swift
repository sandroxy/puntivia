import Foundation
import PuntiviaLocation

/// A read-only slice of a single request in delivery order, independent of list pagination.
struct InspectorTrack {
    let playback: TrackPlayback?
    let receiptTimeline: Bool
    private enum Link { case continuous, gap, separate }
    let retained, measured, sections: Int
    let reports: InspectorTrackReports
    let distanceMeters: Double?

    /// Adjacent sections share a playback time. Keep both observations addressable by index.
    struct Stop {
        let coordinate: GeoPoint
        let timeMs, progressMs: Int64
        let section, report: Int
        let gapBefore: Bool
        let source: String?
        let accuracy: Double?
    }
    let stops: [Stop]
    /// Indices of the first stop after each cut, including hard breaks.
    let cuts: [Int]
    let hasGaps: Bool

    /// Presentation only. Identical reports do not prove that the device stayed still.
    private let repeats: [ClosedRange<Int>?]
    let singlePlace: Bool
    let profile: InspectorTrackProfile

    private static func same(_ a: GeoPoint, _ b: GeoPoint) -> Bool {
        a.coordinateSystem == b.coordinateSystem && a.latitude == b.latitude && a.longitude == b.longitude
    }

    private init(playback: TrackPlayback?, receiptTimeline: Bool, entries: [InspectorTrackReports.Entry], sections: Int,
                 distanceMeters: Double?, stops: [Stop]) throws {
        self.playback = playback
        self.receiptTimeline = receiptTimeline
        retained = entries.count
        reports = InspectorTrackReports(entries:entries,stops:stops)
        self.sections = sections
        self.distanceMeters = distanceMeters
        self.stops = stops
        cuts = stops.indices.dropFirst().filter { stops[$0].section != stops[$0 - 1].section }
        hasGaps = cuts.contains { stops[$0].gapBefore }
        measured = stops.count
        var groups = [ClosedRange<Int>?](repeating: nil,count: stops.count)
        var a = 0, one = !stops.isEmpty
        while a < stops.count {
            let start = stops[a]
            one = one && Self.same(stops[0].coordinate,start.coordinate)
            var b = a+1
            while b < stops.count, stops[b].section == start.section, Self.same(start.coordinate,stops[b].coordinate) { b += 1 }
            if b-a > 1 {
                let group = a...(b-1)
                for index in group { groups[index] = group }
            }
            a = b
        }
        repeats = groups
        singlePlace = one
        profile = try InspectorTrackProfile(stops,reports:reports)
    }

    func repeated(at index: Int, between: Bool) -> ClosedRange<Int>? {
        guard let range = repeats[index], !between || index < range.upperBound else { return nil }
        return range
    }

    func displacesAcrossGap(_ index: Int) -> Bool {
        stops[index].gapBefore && !Self.same(stops[index-1].coordinate,stops[index].coordinate)
    }

    func lastStop(at ms: Int64) -> Int {
        var lo = 0, hi = stops.count
        while lo < hi {
            let mid = (lo + hi) / 2
            if stops[mid].progressMs <= ms { lo = mid + 1 } else { hi = mid }
        }
        return lo - 1
    }

    // Keep playback inputs separate from reports that never become stops. The last retained fix can change the clock for the entire request.
    private struct Fix {
        let coordinate: GeoPoint
        let sampled: Int64?
        let report: Int
        let received: Int64
        let source, building, floor: String?
        let accuracy: Double?
        let link: Link
    }

    struct Reader {
        private let capacity: Int
        private var fixes = [Fix]()
        private var receiptTimeline = false
        private var entries = [InspectorTrackReports.Entry]()
        private var sequence = 0
        private var session, attempt: String?
        private var pending = Link.separate

        init(capacity: Int) throws {
            guard capacity > 0 else { throw LocationProblem("invalidCapacity", stage: "track") }
            self.capacity = capacity
        }

        private mutating func markGap() {
            if pending == .continuous { pending = .gap }
        }

        mutating func accept(_ row: InspectorHistoryRecord) throws {
            entries.append(.init(row))
            let f = row.fields
            guard let owner = f["session"], let run = f["attempt"], let index = f["sequence"] else {
                pending = .separate
                return
            }
            guard let next = Int(index) else { throw LocationProblem("invalidSample", stage: "track") }
            if owner != session || run != attempt || next <= sequence || next <= 0 { pending = .separate }
            else if next > sequence + 1 { markGap() }
            session = owner
            attempt = run
            sequence = next
            // Replays account for a callback. No later outcome can undo a hard boundary.
            switch row.outcome {
            case "sampleTimeRepeated", "sampleOutOfOrder", "networkCacheReplay": return
            case "providerUnavailable": markGap(); return
            case "fixAccepted": break
            default: pending = .separate; return
            }
            guard let lat = f["latitude"], let lon = f["longitude"] else { markGap(); return }
            guard let crs = f["coordinateSystem"] else { pending = .separate; return }
            guard fixes.count < capacity else { throw LocationProblem("capacityReached", stage: "track") }
            guard let latitude = Double(lat), let longitude = Double(lon),
                  let system = CoordinateSystem(rawValue: crs) else { throw LocationProblem("invalidSample", stage: "track") }
            let sampled = try f["sampledAtMs"].map { raw -> Int64 in
                guard let ms = Int64(raw), ms >= 0 else { throw LocationProblem("invalidSample", stage: "track") }
                return ms
            }
            let coordinate = try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: system)
            fixes.append(Fix(coordinate: coordinate, sampled: sampled, report: entries.count, received: row.receivedAtMs,
                             source: f["source"], building: f["buildingID"], floor: f["floor"],
                             accuracy: f["accuracyMeters"].flatMap(Double.init), link: pending))
            if sampled == nil { receiptTimeline = true }
            pending = .continuous
        }

        private func time(_ fix: Fix) -> Int64 {
            if !receiptTimeline, let sampled = fix.sampled { return sampled }
            return fix.received
        }

        private func sameLevel(_ a: Fix, _ b: Fix) -> Bool {
            a.building == b.building && a.floor == b.floor
        }

        // A single missing label, bracketed by matching observations, need not split a floor.
        private func missingLabel(_ i: Int) -> Bool {
            guard i >= 1, i + 1 < fixes.count else { return false }
            let a = fixes[i-1], b = fixes[i], c = fixes[i+1]
            return b.link == .continuous && c.link == .continuous
                && time(a) < time(b) && time(b) < time(c) && sameLevel(a,c)
                && (b.building == nil || b.building == a.building)
                && (b.floor == nil || b.floor == a.floor)
        }

        func finish() throws -> InspectorTrack {
            var recorder = try TrackRecorder(policy: .init(), capacity: capacity)
            var heads = [Int]()
            var gaps = Set<Int>()
            var previous: Fix?
            var last: Int64 = -1
            var knownSample: Int64?
            for (i, fix) in fixes.enumerated() {
                let time = time(fix)
                var link = fix.link
                if let previous, !sameLevel(previous, fix), !missingLabel(i - 1), !missingLabel(i) { link = .separate }
                let coincident = link == .continuous && time == last && previous.map { InspectorTrack.same($0.coordinate, fix.coordinate) } == true
                if time < last || (time == last && !coincident) { link = .separate }
                // A receipt timeline must not conceal a known reversal of provider time.
                if let knownSample, let sampled = fix.sampled,
                   sampled < knownSample || (!coincident && sampled == knownSample) { link = .separate }
                if link != .continuous { knownSample = nil }
                if let sampled = fix.sampled { knownSample = sampled }
                previous = fix
                if link == .continuous && coincident { continue }
                if link == .gap { gaps.insert(heads.count) }
                try recorder.append(TrackAnalysis.Sample(coordinate: fix.coordinate, sampledAtMs: time,
                                                         accuracyMeters: fix.accuracy, startsSegment: link != .continuous))
                heads.append(i)
                last = time
            }
            let analysis = recorder.finish()
            let segments = analysis.segments.filter { $0.count > 1 }
            var stops = [Stop]()
            var elapsed: Int64 = 0
            var previousIndex: Int?
            for (section, indices) in segments.enumerated() {
                var previousTime: Int64?
                for index in indices {
                    let sample = analysis.samples[index]
                    guard let time = sample.sampledAtMs else { throw LocationProblem("invalidSample", stage: "track") }
                    if let previousTime { elapsed += time - previousTime }
                    // Several observations can share one instant without adding a zero-duration edge.
                    let end = index + 1 < heads.count ? heads[index + 1] : fixes.count
                    for k in heads[index]..<end {
                        let fix = fixes[k]
                        // A non-playable singleton between segments rules out a direct connector.
                        let gap = previousIndex == index - 1 && k == heads[index] && gaps.contains(index)
                        stops.append(Stop(coordinate: sample.coordinate, timeMs: time, progressMs: elapsed,
                                          section: section, report: fix.report, gapBefore: gap, source: fix.source, accuracy: fix.accuracy))
                    }
                    previousIndex = index
                    previousTime = time
                }
            }
            return try InspectorTrack(playback: analysis.durationMs == nil ? nil : try TrackPlayback(analysis),
                                  receiptTimeline: receiptTimeline || fixes.isEmpty, entries: entries,
                                  sections: segments.count, distanceMeters: analysis.distanceMeters, stops: stops)
        }
    }
}
