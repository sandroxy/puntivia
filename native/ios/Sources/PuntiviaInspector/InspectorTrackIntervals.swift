/// Both clocks use the same original pair indices. Replay progress only controls horizontal placement.
struct InspectorTrackIntervals {
    enum Clock: CaseIterable {
        case sampled, received
        var other: Self { self == .sampled ? .received : .sampled }
        var caption: String { self == .sampled ? "track_sample_clock" : "track_receipt_clock" }
        var title: String { self == .sampled ? "track_sample_delta" : "track_receipt_delta" }
    }

    struct Readings {
        let values: [Int64?]
        let count, reversed: Int
        let longest: Int?
        let medianMs: Int64?
        var maximum: Int64? { longest.flatMap { values[$0] } }

        init(_ values: [Int64?]) {
            self.values = values
            let recorded = values.compactMap { $0 }
            let valid = recorded.filter { $0 >= 0 }.sorted()
            count = valid.count
            reversed = recorded.count - count
            if let peak = valid.last {
                longest = values.firstIndex(of:peak)
                // Keep the same millisecond precision as the report sheet, rounding ties up.
                let high = valid[count/2]
                medianMs = high - (high-valid[(count-1)/2])/2
            } else {
                longest = nil
                medianMs = nil
            }
        }

        /// A valid reading outranks a reversal, which in turn outranks an absent clock.
        func columns(_ pairs: [InspectorTrackProfile.Pair], width: Int, duration: Int64) -> [Int?] {
            var result = [Int?](repeating:nil,count:width+1)
            for (k,p) in pairs.enumerated() {
                let x = Int((Double(p.progressMs)/Double(duration)*Double(width)).rounded())
                if let old = result[x] {
                    guard let value = values[k] else { continue }
                    if let prior = values[old], value < 0 || value <= prior { continue }
                }
                result[x] = k
            }
            return result
        }
    }

    let sampled, received: Readings
    let ceilingMs: Int64
    subscript(clock: Clock) -> Readings { clock == .sampled ? sampled : received }

    init(pairs: [InspectorTrackProfile.Pair], stops: [InspectorTrack.Stop], reports: InspectorTrackReports) {
        var samples = [Int64?](), receipts = [Int64?]()
        for pair in pairs {
            let value = InspectorTrackReports.Interval(reports[stops[pair.end-1].report],reports[stops[pair.end].report])
            samples.append(value.sampled)
            receipts.append(value.received)
        }
        sampled = Readings(samples)
        received = Readings(receipts)
        ceilingMs = max(1,sampled.maximum ?? 0,received.maximum ?? 0)
    }
}
