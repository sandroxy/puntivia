import Foundation

/// Membership is resolved on a single bounded snapshot before paging, independent of receipt filters.
struct InspectorEventJournal {
    typealias Record = InspectorHistoryRecord
    enum Kind: String, CaseIterable {
        case all, failure, shared, retry, stale, incomplete, independent
        var title: String { "journal_kind_" + rawValue }
    }
    struct Filter {
        var time = InspectorHistoryFilter()
        var kind = Kind.all
        var search = ""
        var active: Bool { time.from != nil || (time.range ?? .all) != .all || kind != .all || !search.isEmpty }
    }

    struct Entry {
        let run: InspectorServiceRun?
        let events: [Record]
        var last: Record { events[events.count-1] }
        func accepts(_ kind: Kind) -> Bool {
            switch kind {
            case .independent: return run == nil
            case .incomplete: return run != nil && run?.duration == nil
            case .shared: return (run?.requests.count ?? 0) > 1
            default: return true
            }
        }
    }
    struct Match {
        let entry: Entry
        let hits: [Record]
        var emphasis: Record? {
            hits.last(where:InspectorServiceRun.failed) ?? hits.last(where:{ retry($0) || stale($0) })
        }
    }
    struct Selection {
        var groups = [Match]()
        var events = [Record]()
        var groupByEvent = [String:Int]()
        var independent = 0, failures = 0
    }

    let activity: InspectorHistoryActivity
    let entries: [Entry]
    let simultaneous: Set<Int64>
    init(events: [Record], requests: [Record], now: Int64, age: Int64) {
        var activity = InspectorHistoryActivity(captured:now,age:age,byReport:false)
        let ordered = events.sorted { ($0.receivedAtMs,$0.id) < ($1.receivedAtMs,$1.id) }
        var entries = [Entry](), logs = [String:[Record]](), members = [String:[Record]]()
        var simultaneous = Set<Int64>(), previous: Int64?
        for e in ordered {
            if previous == e.receivedAtMs { simultaneous.insert(e.receivedAtMs) }
            previous = e.receivedAtMs
            if let key = InspectorServiceRun.eventKey(e) { logs[key,default:[]].append(e) }
            else { entries.append(Entry(run:nil,events:[e])) }
        }
        for request in requests where request.isRequest {
            for key in InspectorServiceRun.keys(request) where logs[key] != nil { members[key,default:[]].append(request) }
        }
        for (key,events) in logs {
            let run = InspectorServiceRun(key:key,members:members[key] ?? [],events:events)
            entries.append(Entry(run:run,events:run.events))
            activity.service(run)
        }
        for e in ordered { activity.receipt(e.receivedAtMs,requests:InspectorServiceRun.eventKey(e)) }
        activity.finish()
        self.entries = entries.sorted { ($0.last.receivedAtMs,$0.last.id) > ($1.last.receivedAtMs,$1.last.id) }
        self.simultaneous = simultaneous
        self.activity = activity
    }

    static func retry(_ e: Record) -> Bool { ["recoveryRestart","recoveryRequest","singleRetry"].contains(e.outcome) }
    static func stale(_ e: Record) -> Bool { e.outcome == "watchStale" || e.outcome == "watchRecovered" }

    func select(_ f: Filter, label: (Record)->String) -> Selection {
        var result = Selection()
        let from = f.time.from ?? f.time.range?.start(at:activity.captured,calendar:.current) ?? Int64.min
        let until = f.time.until ?? Int64.max
        let q = f.search.trimmingCharacters(in:.whitespacesAndNewlines).lowercased()
        let code = q.range(of:"^[+-]?[0-9]+$", options:.regularExpression) != nil
        let eventsOnly = !q.isEmpty || [.failure,.retry,.stale].contains(f.kind)
        for entry in entries where entry.accepts(f.kind) {
            let hits = entry.events.filter { e in
                guard from <= e.receivedAtMs, e.receivedAtMs < until else { return false }
                if f.kind == .failure && !InspectorServiceRun.failed(e) || f.kind == .retry && !Self.retry(e)
                    || f.kind == .stale && !Self.stale(e) { return false }
                if code { return q == e.fields["nativeCode"] }
                return q.isEmpty || e.outcome.lowercased().contains(q) || label(e).lowercased().contains(q)
            }
            if hits.isEmpty {
                // An interval can cover a silent window. It is never a manufactured event hit.
                guard !eventsOnly, let run = entry.run, run.duration != nil, let a = run.start, let b = run.stop,
                      a < until, b > from else { continue }
            }
            if entry.run == nil { result.independent += 1 }
            for e in hits {
                result.groupByEvent[e.id] = result.groups.count
                if InspectorServiceRun.failed(e) { result.failures += 1 }
            }
            result.groups.append(Match(entry:entry,hits:hits))
            result.events += hits
        }
        result.events.sort { ($0.receivedAtMs,$0.id) > ($1.receivedAtMs,$1.id) }
        return result
    }
}
