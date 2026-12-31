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

    static func eventKey(_ event: Record) -> String? {
        guard let key = event.fields["attemptKey"], let colon = key.firstIndex(of:":"), colon != key.startIndex else { return nil }
        let suffix = key[key.index(after:colon)...]
        guard let n = Int(suffix), n > 0, suffix == String(n) else { return nil }
        if let reported = event.fields["attempt"], reported != suffix { return nil }
        return key
    }

    static func group(_ selected: Record, peers: [Record], events: [Record]) -> [Self] {
        let attempts = keys(selected)
        var members = Dictionary(uniqueKeysWithValues:attempts.map { ($0,[selected]) })
        for peer in peers where peer.isRequest && peer.id != selected.id {
            for key in keys(peer) { members[key]?.append(peer) }
        }
        var logs: [String: [Record]] = [:]
        for event in events {
            if let key = eventKey(event), members[key] != nil { logs[key,default:[]].append(event) }
        }
        return attempts.map { key in
            Self(key:key, members:members[key]!, events:logs[key] ?? [], focus:selected.id)
        }
    }

    init(key: String, members: [Record], events: [Record], focus: String? = nil) {
        id = key
        requests = members.sorted { ($0.receivedAtMs,$0.id) < ($1.receivedAtMs,$1.id) }
        current = requests.firstIndex { $0.id == focus } ?? -1
        // This is a stable display order, not evidence of precedence within a millisecond.
        self.events = events.sorted { ($0.receivedAtMs,$0.id) < ($1.receivedAtMs,$1.id) }
        let starts = events.filter { $0.outcome == "checkingPermission" }
        let stops = events.filter { $0.outcome == "providerStopped" }
        start = starts.count == 1 ? starts[0].receivedAtMs : nil
        stop = stops.count == 1 ? stops[0].receivedAtMs : nil
        failures = events.filter(Self.failed).count
    }
    func simultaneous(_ i: Int) -> Bool {
        let time = events[i].receivedAtMs
        return (i > 0 && events[i-1].receivedAtMs == time) || (i+1 < events.count && events[i+1].receivedAtMs == time)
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
