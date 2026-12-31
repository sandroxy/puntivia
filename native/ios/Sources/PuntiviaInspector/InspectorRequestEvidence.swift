import Foundation

/// A drill-down owns its reading boundary. Request journal row numbers are never observation row numbers.
struct InspectorHistoryLink {
    let filter: InspectorHistoryFilter
    let open: [String: InspectorHistoryRecord]
    let anchor: String?

    init(_ scope: InspectorHistoryFilter, open: [String: InspectorHistoryRecord] = [:], anchor: String? = nil) {
        var f = scope.requests ? InspectorHistoryFilter() : scope
        f.request = nil
        if case let .interval(a,b) = f.focus {
            f.from = max(f.from ?? a,a)
            f.until = min(f.until ?? b,b)
            f.range = nil
            f.focus = nil
        }
        if case let .source(key) = f.focus, !key.isEmpty, f.source == nil {
            f.source = key
            f.focus = nil
        }
        filter = f
        self.open = open
        self.anchor = anchor
    }

    var narrowed: Bool {
        filter.source != nil || filter.category != nil || filter.outcome != nil || filter.focus != nil ||
            filter.from != nil || filter.until != nil || filter.task != nil
    }
    func reports(for id: String, matching: Bool) -> InspectorHistoryFilter {
        var next = matching ? filter : InspectorHistoryFilter(ceiling:filter.ceiling)
        next.request = id
        return next
    }
}

/// Projection of one retained request. Histograms count receipts by receive time, never inferred movement.
struct InspectorRequestEvidence: Identifiable {
    struct Receipt {
        let time: Int64
        let kind: String
        let match, anchor: Bool
    }
    struct Bin {
        var used = 0, skipped = 0, errors = 0
        mutating func add(_ kind: String) {
            switch kind {
            case "accepted": used += 1
            case "discarded": skipped += 1
            default: errors += 1
            }
        }
        var count: Int { used + skipped + errors }
    }
    // Retain the ordered identities of a playable snapshot, without duplicating its raw payloads.
    let identities: [String]
    let runs: [InspectorServiceRun]
    let request: InspectorHistoryRecord
    let link: InspectorHistoryLink
    let card: InspectorRequestReading.Card?
    var id: String { request.id }
    let start, end: Int64
    let total, hits: Bin
    let bins, matches: [Bin]
    let focus: Double?
    let anchorTime, onlyTime: Int64?
    let anchorKind: String?
    var hasDistribution: Bool {
        end > start && (total.count > 1 || (onlyTime != nil && start == request.receivedAtMs
            && end == request.fields["endedAtMs"].flatMap(Int64.init)))
    }
    func fraction(_ time: Int64) -> Double {
        end > start ? max(0,min(1,Double(time-start)/Double(end-start))) : 0.5
    }
    init(_ request: InspectorHistoryRecord, _ link: InspectorHistoryLink, receipts: [Receipt],
         card: InspectorRequestReading.Card?, identities: [String] = [], runs: [InspectorServiceRun] = []) {
        self.runs = runs
        self.identities = identities
        self.request = request
        self.link = link
        self.card = card
        let a = min(request.receivedAtMs, receipts.map(\.time).min() ?? request.receivedAtMs)
        let b = max(request.fields["endedAtMs"].flatMap(Int64.init) ?? request.receivedAtMs,
                    receipts.map(\.time).max() ?? request.receivedAtMs)
        start = a
        end = b
        var all = Bin(), selected = Bin(), marker: Double?
        var levels = Array(repeating:Bin(),count:InspectorRecordingPreview.bins)
        var picked = levels
        for receipt in receipts {
            let fraction = b > a ? Double(receipt.time-a)/Double(b-a) : 0.5
            let index = min(levels.count-1,Int(fraction*Double(levels.count)))
            levels[index].add(receipt.kind)
            all.add(receipt.kind)
            if receipt.match {
                picked[index].add(receipt.kind)
                selected.add(receipt.kind)
            }
            if receipt.anchor { marker = fraction }
        }
        total = all
        hits = selected
        bins = levels
        matches = picked
        focus = marker
        let anchor = receipts.first { $0.anchor }
        anchorTime = anchor?.time
        anchorKind = anchor?.kind
        onlyTime = receipts.count == 1 ? receipts[0].time : nil
    }
}
