import Foundation

/// One SDK reading per replay observation and one independent estimate per original, unbroken edge.
struct InspectorTrackSpeeds {
    enum Mode: Int, CaseIterable {
        case reported, between
        var other: Self { self == .reported ? .between : .reported }
        var title: String { self == .reported ? "track_reported_speed" : "track_between_speed" }
        var caption: String { self == .reported ? "track_speed_reported" : "track_speed_between" }
    }

    static func format(_ v: Double) -> String {
        if v == 0 { return "0 m/s" }
        if v < 0.01 { return "<0.01 m/s" }
        return String(format:v >= 100000 ? "%.3g m/s" : "%.2f m/s",v)
    }

    struct Readings {
        let values: [Double?]
        let count, zeros: Int
        let peak: Int?
        let median: Double?
        var maximum: Double? { peak.flatMap { values[$0] } }

        init(_ readings: [Double?]) {
            values = readings
            let valid = readings.compactMap { $0 }.sorted()
            count = valid.count
            zeros = valid.filter { $0 == 0 }.count
            peak = valid.last.flatMap { readings.firstIndex(of: $0) }
            if valid.isEmpty { median = nil }
            else {
                let low = valid[(valid.count-1)/2]
                median = low + (valid[valid.count/2]-low)/2
            }
        }

        /// Keep a real maximum in each occupied column. Missing readings never conceal a measured zero.
        func columns(width: Int, duration: Int64, time: (Int) -> Int64) -> [Int?] {
            var bins = [Int?](repeating:nil,count:width+1)
            for k in values.indices {
                let x = Int((Double(time(k))/Double(duration)*Double(width)).rounded())
                if let old = bins[x], (values[k] ?? -1) <= (values[old] ?? -1) { continue }
                bins[x] = k
            }
            return bins
        }
    }

    let reported, between: Readings
    let meters, seconds: Double
    var average: Double? { seconds > 0 ? meters/seconds : nil }
    var ceiling: Double { max(reported.maximum ?? 0, between.maximum ?? 0) }
    subscript(_ mode: Mode) -> Readings { mode == .reported ? reported : between }

    init(pairs: [InspectorTrackProfile.Pair], stops: [InspectorTrack.Stop],
         reports: InspectorTrackReports, intervals: InspectorTrackIntervals) {
        reported = Readings(stops.map { reports[$0.report].speedMetersPerSecond })
        var distance = 0.0, duration = 0.0
        var estimates = [Double?]()
        // Replay may run on receipt time. Only the two saved sample clocks may time this edge.
        for (k,pair) in pairs.enumerated() {
            guard let ms = intervals.sampled.values[k], ms > 0 else {
                estimates.append(nil)
                continue
            }
            let elapsed = Double(ms)/1000
            estimates.append(pair.meters/elapsed)
            distance += pair.meters
            duration += elapsed
        }
        between = Readings(estimates)
        meters = distance
        seconds = duration
    }
}
