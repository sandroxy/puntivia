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

    private init(playback: TrackPlayback?, receiptTimeline: Bool, retained: Int, sections: Int,
                 distanceMeters: Double?, stops: [Stop]) {
        self.playback = playback
        self.receiptTimeline = receiptTimeline
        self.retained = retained
        self.sections = sections
        self.distanceMeters = distanceMeters
        self.stops = stops
        measured = stops.count
        func same(_ a: GeoPoint, _ b: GeoPoint) -> Bool {
            a.coordinateSystem == b.coordinateSystem && a.latitude == b.latitude && a.longitude == b.longitude
        }
        var groups = [ClosedRange<Int>?](repeating: nil,count: stops.count)
        var a = 0, one = !stops.isEmpty
        while a < stops.count {
            let start = stops[a]
            one = one && same(stops[0].coordinate,start.coordinate)
            var b = a+1
            while b < stops.count, stops[b].section == start.section, same(start.coordinate,stops[b].coordinate) { b += 1 }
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

    struct Reader {
        private var sources = [String?]()
        private let capacity: Int
        private var recorder: TrackRecorder
        private var receiptTimeline = true
        private var retained = 0, sequence = 0
        private var session, attempt, building, floor: String?
        private var lastTime: Int64 = 0

        init(capacity: Int) throws {
            self.capacity = capacity
            recorder = try TrackRecorder(policy: .init(), capacity: capacity)
        }

        mutating func accept(_ row: InspectorHistoryRecord) throws {
            retained += 1
            let f = row.fields
            guard row.outcome == "fixAccepted", let owner = f["session"], let run = f["attempt"],
                  let index = f["sequence"], receiptTimeline || f["sampledAtMs"] != nil, let lat = f["latitude"],
                  let lon = f["longitude"], let crs = f["coordinateSystem"] else {
                session = nil
                return
            }
            // A provider timestamp invalidates the entire tentative receipt timeline.
            let time: Int64
            if let ms = f["sampledAtMs"] {
                guard let value = Int64(ms) else { throw LocationProblem("invalidSample", stage: "track") }
                if receiptTimeline && !sources.isEmpty {
                    recorder = try TrackRecorder(policy: .init(), capacity: capacity)
                    sources.removeAll()
                    session = nil
                }
                receiptTimeline = false
                time = value
            } else { time = row.receivedAtMs }
            guard let next = Int(index), let latitude = Double(lat), let longitude = Double(lon),
                  let system = CoordinateSystem(rawValue: crs) else { throw LocationProblem("invalidSample", stage: "track") }
            let continuous = owner == session && run == attempt && sequence < Int.max && next == sequence + 1
                && time > lastTime && building == f["buildingID"] && floor == f["floor"]
            let point = try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: system)
            let accuracy = f["accuracyMeters"].flatMap(Double.init)
            try recorder.append(TrackAnalysis.Sample(coordinate: point, sampledAtMs: time,
                                                     accuracyMeters: accuracy, startsSegment: !continuous))
            sources.append(f["source"])
            sequence = next
            lastTime = time
            session = owner
            attempt = run
            building = f["buildingID"]
            floor = f["floor"]
        }

        mutating func finish() throws -> InspectorTrack {
            let analysis = recorder.finish()
            let segments = analysis.segments.filter { $0.count > 1 }
            var stops = [Stop]()
            var elapsed: Int64 = 0
            for (section, indices) in segments.enumerated() {
                var previous: Int64?
                for index in indices {
                    let sample = analysis.samples[index]
                    guard let time = sample.sampledAtMs else { throw LocationProblem("invalidSample", stage: "track") }
                    if let previous { elapsed += time - previous }
                    stops.append(Stop(coordinate: sample.coordinate, timeMs: time, progressMs: elapsed,
                                      section: section, source: sources[index], accuracy: sample.accuracyMeters))
                    previous = time
                }
            }
            return InspectorTrack(playback: analysis.durationMs == nil ? nil : try TrackPlayback(analysis),
                                  receiptTimeline: receiptTimeline, retained: retained,
                                  sections: segments.count, distanceMeters: analysis.distanceMeters, stops: stops)
        }
    }
}
