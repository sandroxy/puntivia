import Foundation
import PuntiviaLocation

/// A read-only slice of a single request in delivery order, independent of list pagination.
struct InspectorTrack {
    let playback: TrackPlayback?
    let receiptTimeline: Bool
    let retained, measured, sections: Int
    let distanceMeters: Double?

    /// Adjacent sections share a playback time. Keep both observations addressable by index.
    struct Stop {
        let coordinate: GeoPoint
        let timeMs, progressMs: Int64
        let section: Int
        let source: String?
        let accuracy: Double?
    }
    let stops: [Stop]

    /// Presentation only. Identical reports do not prove that the device stayed still.
    private let repeats: [ClosedRange<Int>?]
    let singlePlace: Bool

    private static func same(_ a: GeoPoint, _ b: GeoPoint) -> Bool {
        a.coordinateSystem == b.coordinateSystem && a.latitude == b.latitude && a.longitude == b.longitude
    }

    private init(playback: TrackPlayback?, receiptTimeline: Bool, retained: Int, sections: Int,
                 distanceMeters: Double?, stops: [Stop]) {
        self.playback = playback
        self.receiptTimeline = receiptTimeline
        self.retained = retained
        self.sections = sections
        self.distanceMeters = distanceMeters
        self.stops = stops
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
    }

    func repeated(at index: Int, between: Bool) -> ClosedRange<Int>? {
        guard let range = repeats[index], !between || index < range.upperBound else { return nil }
        return range
    }

    func lastStop(at ms: Int64) -> Int {
        var lo = 0, hi = stops.count
        while lo < hi {
            let mid = (lo + hi) / 2
            if stops[mid].progressMs <= ms { lo = mid + 1 } else { hi = mid }
        }
        return lo - 1
    }

    // Buffer only playback fields. The last retained fix can change the clock for the entire request.
    private struct Fix {
        let coordinate: GeoPoint
        let sampled: Int64?
        let received: Int64
        let source, building, floor: String?
        let accuracy: Double?
        let continues: Bool
    }

    struct Reader {
        private let capacity: Int
        private var fixes = [Fix]()
        private var receiptTimeline = false
        private var retained = 0, sequence = 0
        private var session, attempt: String?
        private var connected = false

        init(capacity: Int) throws {
            guard capacity > 0 else { throw LocationProblem("invalidCapacity", stage: "track") }
            self.capacity = capacity
        }

        mutating func accept(_ row: InspectorHistoryRecord) throws {
            retained += 1
            let f = row.fields
            guard let owner = f["session"], let run = f["attempt"], let index = f["sequence"] else {
                connected = false
                return
            }
            guard let next = Int(index) else { throw LocationProblem("invalidSample", stage: "track") }
            connected = connected && owner == session && run == attempt && sequence < Int.max && next == sequence + 1
            session = owner
            attempt = run
            sequence = next
            // These callbacks account for a sequence number but never replace a live fix.
            switch row.outcome {
            case "sampleTimeRepeated", "sampleOutOfOrder", "networkCacheReplay": return
            case "fixAccepted": break
            default: connected = false; return
            }
            guard let lat = f["latitude"], let lon = f["longitude"], let crs = f["coordinateSystem"] else {
                connected = false
                return
            }
            guard fixes.count < capacity else { throw LocationProblem("capacityReached", stage: "track") }
            guard let latitude = Double(lat), let longitude = Double(lon),
                  let system = CoordinateSystem(rawValue: crs) else { throw LocationProblem("invalidSample", stage: "track") }
            let sampled = try f["sampledAtMs"].map { raw -> Int64 in
                guard let ms = Int64(raw), ms >= 0 else { throw LocationProblem("invalidSample", stage: "track") }
                return ms
            }
            let coordinate = try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: system)
            fixes.append(Fix(coordinate: coordinate, sampled: sampled, received: row.receivedAtMs,
                             source: f["source"], building: f["buildingID"], floor: f["floor"],
                             accuracy: f["accuracyMeters"].flatMap(Double.init), continues: connected))
            if sampled == nil { receiptTimeline = true }
            connected = true
        }

        func finish() throws -> InspectorTrack {
            var recorder = try TrackRecorder(policy: .init(), capacity: capacity)
            var heads = [Int]()
            var previous: Fix?
            var last: Int64 = -1
            var knownSample: Int64?
            for (i, fix) in fixes.enumerated() {
                let time: Int64
                if receiptTimeline { time = fix.received }
                else if let sampled = fix.sampled { time = sampled }
                else { throw LocationProblem("invalidSample", stage: "track") }
                var joins = previous != nil && fix.continues && previous?.building == fix.building && previous?.floor == fix.floor
                let coincident = joins && time == last && previous.map { InspectorTrack.same($0.coordinate, fix.coordinate) } == true
                // A receipt timeline must not conceal a known reversal of provider time.
                if joins, let knownSample, let sampled = fix.sampled,
                   sampled < knownSample || (!coincident && sampled == knownSample) { joins = false }
                if !joins || time < last || (time == last && !coincident) { knownSample = nil }
                if let sampled = fix.sampled { knownSample = sampled }
                previous = fix
                if joins && coincident { continue }
                try recorder.append(TrackAnalysis.Sample(coordinate: fix.coordinate, sampledAtMs: time,
                                                         accuracyMeters: fix.accuracy, startsSegment: !joins || time <= last))
                heads.append(i)
                last = time
            }
            let analysis = recorder.finish()
            let segments = analysis.segments.filter { $0.count > 1 }
            var stops = [Stop]()
            var elapsed: Int64 = 0
            for (section, indices) in segments.enumerated() {
                var previousTime: Int64?
                for index in indices {
                    let sample = analysis.samples[index]
                    guard let time = sample.sampledAtMs else { throw LocationProblem("invalidSample", stage: "track") }
                    if let previousTime { elapsed += time - previousTime }
                    // Several observations can share one instant without adding a zero-duration edge.
                    let end = index + 1 < heads.count ? heads[index + 1] : fixes.count
                    for fix in fixes[heads[index]..<end] {
                        stops.append(Stop(coordinate: sample.coordinate, timeMs: time, progressMs: elapsed,
                                          section: section, source: fix.source, accuracy: fix.accuracy))
                    }
                    previousTime = time
                }
            }
            return InspectorTrack(playback: analysis.durationMs == nil ? nil : try TrackPlayback(analysis),
                                  receiptTimeline: receiptTimeline || fixes.isEmpty, retained: retained,
                                  sections: segments.count, distanceMeters: analysis.distanceMeters, stops: stops)
        }
    }
}
