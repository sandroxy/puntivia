import Foundation

/// Display-only geometry and receipt density. Never used to count fixes or rebuild a track.
struct InspectorRecordingPreview {
    static let bins = 64
    static let error: UInt8 = 64, pause: UInt8 = 128
    let distance: Double?
    let data: [UInt8]

    init(distance: Double?, data: [UInt8]) throws {
        guard data.count >= Self.bins*2, data.count.isMultiple(of:2) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        self.distance = distance
        self.data = data
    }

    init(_ capture: InspectorRecording.Capture) {
        self.init(started: capture.started, until: capture.frozen, reports: capture.reports,
                  path: capture.path, pauses: capture.pauses)
    }

    init(started: Int64, until: Int64, reports: [InspectorTrackReports.Entry],
         path: [InspectorTrack.Vertex], pauses: [ClosedRange<Int64>] = []) {
        distance = path.last?.distance
        var bytes = [UInt8](repeating:0,count:Self.bins*2)
        let span = max(1,until-started)
        func bin(_ time: Int64) -> Int {
            min(Self.bins-1,Int(Double(Self.bins)*Double(max(0,time-started))/Double(span)))
        }
        for report in reports {
            let i = bin(report.received)*2
            switch report.category {
            case "accepted": if bytes[i] & 63 < 63 { bytes[i] += 1 }
            case "discarded": if bytes[i+1] < 255 { bytes[i+1] += 1 }
            default: bytes[i] |= Self.error
            }
        }
        for pause in pauses {
            for i in bin(pause.lowerBound)...bin(pause.upperBound) { bytes[2*i] |= Self.pause }
        }
        Self.sketch(path, into:&bytes)
        data = bytes
    }

    // North up, uniform scale, at least 24 m across. Coordinates use half-points.
    // The high bit of Y marks a pen lift. A pause or gap never invents a connecting edge.
    private static func sketch(_ path: [InspectorTrack.Vertex], into bytes: inout [UInt8]) {
        guard !path.isEmpty else { return }
        var x = [Double](repeating:0,count:path.count)
        var west = 0.0, east = 0.0, north = -90.0, south = 90.0
        for (i,v) in path.enumerated() {
            if i > 0 {
                x[i] = x[i-1]+(v.point.longitude-path[i-1].point.longitude).remainder(dividingBy:360)
            }
            west = min(west,x[i])
            east = max(east,x[i])
            north = max(north,v.point.latitude)
            south = min(south,v.point.latitude)
        }
        let cosine = cos((north+south)/2 * .pi/180)
        let scale = min(160*111195.0/24,160/((east-west)*cosine),120/(north-south))
        var last: (Int,Int) = (-1,-1)
        for (i,v) in path.enumerated() {
            let u = Int((80+(x[i]-(east+west)/2)*cosine*scale).rounded())
            let w = Int((60+((north+south)/2-v.point.latitude)*scale).rounded())
            guard (u,w) != last else { continue }
            bytes.append(UInt8(u))
            bytes.append(UInt8(w) | (i == 0 || v.link != .continuous ? 128 : 0))
            last = (u,w)
        }
    }

    var points: Int { data.count/2 - Self.bins }
    func x(_ index: Int) -> Int { Int(data[(Self.bins+index)*2]) }
    func y(_ index: Int) -> Int { Int(data[(Self.bins+index)*2+1] & 127) }
    func starts(_ index: Int) -> Bool { data[(Self.bins+index)*2+1] & 128 != 0 }
}
