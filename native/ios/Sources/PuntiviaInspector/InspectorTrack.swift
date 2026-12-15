import Foundation
import PuntiviaLocation

/// A read-only slice of a single request in delivery order, independent of list pagination.
struct InspectorTrack {
    let playback: TrackPlayback?
    let retained, measured, sections: Int
    let distanceMeters: Double?

    struct Reader {
        private var recorder: TrackRecorder
        private var retained = 0, sequence = 0
        private var session, attempt, building, floor: String?
        private var lastTime: Int64 = 0

        init(capacity: Int) throws { recorder = try TrackRecorder(policy: .init(), capacity: capacity) }

        mutating func accept(_ row: InspectorHistoryRecord) throws {
            retained += 1
            let f = row.fields
            guard row.outcome == "fixAccepted", let owner = f["session"], let run = f["attempt"],
                  let index = f["sequence"], let ms = f["sampledAtMs"], let lat = f["latitude"],
                  let lon = f["longitude"], let crs = f["coordinateSystem"] else {
                session = nil
                return
            }
            guard let next = Int(index), let time = Int64(ms), let latitude = Double(lat), let longitude = Double(lon),
                  let system = CoordinateSystem(rawValue: crs) else { throw LocationProblem("invalidSample", stage: "track") }
            let continuous = owner == session && run == attempt && sequence < Int.max && next == sequence + 1
                && time > lastTime && building == f["buildingID"] && floor == f["floor"]
            let point = try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: system)
            try recorder.append(TrackAnalysis.Sample(coordinate: point, sampledAtMs: time, startsSegment: !continuous))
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
            return InspectorTrack(playback: analysis.durationMs == nil ? nil : try TrackPlayback(analysis),
                                  retained: retained, measured: segments.reduce(0) { $0 + $1.count },
                                  sections: segments.count, distanceMeters: analysis.distanceMeters)
        }
    }
}
