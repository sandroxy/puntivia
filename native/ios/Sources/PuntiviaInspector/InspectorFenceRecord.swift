import Foundation

struct InspectorFenceEvent: Codable, Identifiable {
    var id = UUID().uuidString
    let session: String
    let region: String?
    let kind: String
    let received: Int64
    var providerTime: Double? = nil
    var nativeStatus: Int? = nil
    var nativeID: String? = nil
    var problem: String? = nil
    var evidence: [String: String] = [:]
}

struct InspectorFenceRecord: Identifiable {
    let id: String
    let session: String
    let region: String?
    let started: Int64
    var updated: Int64
    var ended: Int64?
    // Observation completion is independent of an SDK departure.
    var observationEnded: Int64? = nil
    var endReason: String? = nil
    var arrivalKnown: Bool
    var status: String
    var events: [String]
    var duration: Int64? { guard arrivalKnown, let ended, ended >= started else { return nil }; return ended - started }
    var observationDuration: Int64? {
        guard let observationEnded, observationEnded >= started else { return nil }
        return observationEnded - started
    }
}

/// Events remain immutable. Projection groups observations without filtering jitter or merging regions.
struct InspectorFenceProjection {
    private(set) var records = [InspectorFenceRecord]()
    private(set) var events = [String: InspectorFenceEvent]()
    // A retained duplicate enter is not proof of arrival after older events were pruned.
    var historyStartsMidSession = false
    private var completeSessions = Set<String>()
    private var open = [String: Int]()
    private var lastVisit = [String: Int]()
    private var transitions = [String: [Int64]]()
    private var lastState = [String: String]()

    mutating func consume(_ event: InspectorFenceEvent) {
        guard events[event.id] == nil else { return }
        events[event.id] = event
        if event.kind == "start" { completeSessions.insert(event.session) }
        let key = event.session + ":" + (event.region ?? "")
        if ["enter", "exit", "stay", "initialInside", "initialOutside"].contains(event.kind), event.region != nil {
            let isOutside = event.kind == "exit" || event.kind == "initialOutside"
            let state = isOutside ? "outside" : "inside", previous = lastState[key]
            if let previous, previous != state { transitions[key, default: []].append(event.received) }
            lastState[key] = state
            if isOutside {
                if let index = open.removeValue(forKey: key) {
                    records[index].ended = event.received; records[index].updated = event.received
                    records[index].observationEnded = event.received
                    records[index].status = "left"; records[index].events.append(event.id)
                    lastVisit[key] = index
                } else if previous == "outside", let index = lastVisit[key] {
                    records[index].events.append(event.id)
                } else {
                    append(event, status: event.kind == "initialOutside" ? "outside" : "left", known: false,
                           ended: event.kind == "exit" ? event.received : nil)
                    lastVisit[key] = records.count - 1
                }
            } else if let index = open[key] {
                records[index].updated = event.received; records[index].events.append(event.id)
            } else {
                append(event, status: "inside", known: event.kind == "enter"
                    && (!historyStartsMidSession || completeSessions.contains(event.session) || previous == "outside"))
                open[key] = records.count - 1; lastVisit[key] = records.count - 1
            }
            return
        }
        if ["stop", "failed", "interrupted"].contains(event.kind) {
            for (current, index) in open where records[index].session == event.session
                && (event.region == nil || records[index].region == event.region) {
                records[index].status = event.kind == "stop" ? "stopped" : "interrupted"
                records[index].observationEnded = event.kind == "stop" ? event.received : nil
                records[index].endReason = event.evidence["reason"] ?? (event.kind == "failed" ? "providerFailure" : nil)
                records[index].updated = event.received
                records[index].events.append(event.id); open.removeValue(forKey: current)
                lastVisit.removeValue(forKey: current); lastState.removeValue(forKey: current)
            }
        }
        append(event, status: event.kind, known: false)
    }
    private mutating func append(_ event: InspectorFenceEvent, status: String, known: Bool, ended: Int64? = nil) {
        records.append(InspectorFenceRecord(id: event.id, session: event.session, region: event.region,
            started: event.received, updated: event.received, ended: ended, arrivalKnown: known, status: status, events: [event.id]))
    }
    /// Restoration closes incomplete observations without inventing an exit or termination time.
    func restorationEvents() -> [InspectorFenceEvent] {
        var sessions = [String: Int64]()
        for index in open.values {
            let record = records[index]
            sessions[record.session] = max(sessions[record.session] ?? record.updated, record.updated)
        }
        return sessions.map { session, observed in
            InspectorFenceEvent(session: session, region: nil, kind: "interrupted", received: observed, evidence: ["reason": "processEnded"])
        }
    }
    func transitionCount(session: String, region: String, now: Int64) -> Int {
        transitions[session + ":" + region, default: []].filter { $0 <= now && $0 >= now - 60_000 }.count
    }
}
