import Foundation

/// A region's monitoring run, independent of its zero or more inside visits.
struct InspectorFenceRun: Identifiable {
    let id: String
    let session: String
    let region: String?
    var requested: Int64?
    var started: Int64?
    var finished: Int64?
    var updated: Int64
    var status = "preparing"
    var reason: String?
    var events = [String]()
    var duration: Int64? {
        guard let started, let finished, finished >= started else { return nil }
        return finished - started
    }
    mutating func consume(_ event: InspectorFenceEvent) {
        events.append(event.id); updated = event.received
        switch event.kind {
        case "start", "requested": requested = requested ?? event.received
        case "registered": started = started ?? event.received; status = "running"
        case "enter", "exit", "stay", "initialInside", "initialOutside": status = "running"
        case "stop": finished = event.received; status = "stopped"; reason = event.evidence["reason"]
        case "failed", "interrupted":
            status = event.kind; reason = event.evidence["reason"] ?? (event.kind == "failed" ? "providerFailure" : nil)
        default: break
        }
    }
}

/// Replays immutable events in receipt order, including lifecycle events shared by a batch.
struct InspectorFenceRunProjection {
    private var runs = [InspectorFenceRun]()
    private var indices = [String: Int]()
    private var sessionIndices = [String: [Int]]()
    private var shared = [String: [InspectorFenceEvent]]()
    private var live = [String: Int64]()
    private var closed = Set<String>()
    var records: [InspectorFenceRun] {
        runs.filter { $0.region != nil || sessionIndices[$0.session, default: []].count == 1 }
    }
    mutating func consume(_ event: InspectorFenceEvent) {
        if !closed.contains(event.session) { live[event.session] = event.received }
        if event.region == nil && (event.kind == "stop" || event.kind == "failed"
            || ["hostClosed", "consentWithdrawn", "processEnded"].contains(event.evidence["reason"] ?? "")) {
            live.removeValue(forKey: event.session); closed.insert(event.session)
        }
        let key = event.session + ":" + (event.region ?? "")
        if event.region == nil {
            if sessionIndices[event.session] == nil { add(session: event.session, region: event.region, received: event.received) }
            for index in sessionIndices[event.session, default: []] { runs[index].consume(event) }
            shared[event.session, default: []].append(event)
        } else {
            if indices[key] == nil {
                // An unassociated row remains visible only if no region was ever recorded.
                if sessionIndices[event.session] == nil {
                    add(session: event.session, region: nil, received: event.received)
                }
                add(session: event.session, region: event.region, received: event.received)
                let index = indices[key]!
                for previous in shared[event.session, default: []] where event.kind != "requested" || previous.kind != "start" {
                    runs[index].consume(previous)
                }
            }
            runs[indices[key]!].consume(event)
        }
    }
    private mutating func add(session: String, region: String?, received: Int64) {
        let key = session + ":" + (region ?? "")
        indices[key] = runs.count; sessionIndices[session, default: []].append(runs.count)
        runs.append(InspectorFenceRun(id: key, session: session, region: region, updated: received))
    }
    /// Process termination has no known stop time; retain only the last observed timestamp.
    func restorationEvents() -> [InspectorFenceEvent] {
        live.map { session, time in
            InspectorFenceEvent(session: session, region: nil, kind: "interrupted", received: time, evidence: ["reason": "processEnded"])
        }
    }
}
