import Foundation

/// Diagnostics belong to a provider attempt, even if several requests use that same attempt.
struct InspectorServiceRun: Identifiable {
    typealias Record = InspectorHistoryRecord
    let id: String
    let requests, events: [Record]
    let current: Int
    let start, stop: Int64?
    let failures: Int

    static func keys(_ request: Record) -> [String] {
        guard let session = request.fields["session"], !session.isEmpty,
              let raw = request.fields["attemptKeys"] else { return [] }
        let prefix = session + ":"
        let numbers = raw.split(separator:"\n").compactMap { key -> Int? in
            guard key.hasPrefix(prefix), let value = Int(key.dropFirst(prefix.count)),
                  value > 0, key == prefix + String(value) else { return nil }
            return value
        }
        return Set(numbers).sorted().map { prefix + String($0) }
    }

    static func group(_ selected: Record, peers: [Record], events: [Record]) -> [Self] {
        let attempts = keys(selected)
        var members = Dictionary(uniqueKeysWithValues:attempts.map { ($0,[selected]) })
        for peer in peers where peer.isRequest && peer.id != selected.id {
            for key in keys(peer) { members[key]?.append(peer) }
        }
        var logs: [String: [Record]] = [:]
        for event in events {
            if let key = event.fields["attemptKey"], members[key] != nil { logs[key,default:[]].append(event) }
        }
        return attempts.map { key in
            let rows = members[key]!.sorted { ($0.receivedAtMs,$0.id) < ($1.receivedAtMs,$1.id) }
            let log = logs[key] ?? []
            let starts = log.filter { $0.outcome == "checkingPermission" }
            let stops = log.filter { $0.outcome == "providerStopped" }
            return Self(id:key,requests:rows,events:log,current:rows.firstIndex { $0.id == selected.id }!,
                        start:starts.count == 1 ? starts[0].receivedAtMs : nil,
                        stop:stops.count == 1 ? stops[0].receivedAtMs : nil,
                        failures:log.filter(Self.failed).count)
        }
    }
    static func failed(_ event: Record) -> Bool { event.fields["failure"] == "true" }
    var duration: Int64? {
        guard let start, let stop, stop > start else { return nil }
        return stop-start
    }
    /// Draw only the known overlap. A multi-attempt request has no per-attempt subscription timestamps.
    func span(_ r: Record) -> ClosedRange<Double>? {
        guard let start, let stop, let duration, Self.keys(r).count == 1,
              let a = r.fields["startedAtMs"].flatMap(Int64.init), let b = r.fields["endedAtMs"].flatMap(Int64.init),
              b >= a, a <= stop, b >= start else { return nil }
        return (Double(max(start,a)-start)/Double(duration))...(Double(min(stop,b)-start)/Double(duration))
    }
}
