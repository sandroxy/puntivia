import Foundation
import SQLite3

enum ObservationFocus: Equatable {
    case source(String)
    case interval(Int64, Int64)

}

/// An overview covers one retained source and receipt window before any in-chart selection.
struct ObservationScope: Equatable {
    let source: String?
    let from, until: Int64?
    let ceiling: Int64
    let zone: TimeZone

    init(_ filter: InspectorHistoryFilter, ceiling: Int64) {
        source = filter.source
        from = filter.from
        until = filter.until
        self.ceiling = ceiling
        zone = .current
    }
}

struct ObservationDistribution {
    private struct Tally {
        var counts = [0, 0, 0]
        var reasons = [String: Int](), sources = [String: Int]()
        mutating func accept(_ report: Report) {
            counts[report.kind] += 1
            if report.kind == 1 { reasons[report.reason, default: 0] += 1 }
            if report.kind == 0 { sources[report.source, default: 0] += 1 }
        }
    }
    private struct Report {
        let time: Int64
        let kind: Int
        let reason, source: String
    }
    private var whole = Tally(), selected = Tally(), bySource = [String: Tally](), byTime = [Tally]()
    var counts: [Int] { whole.counts }
    var detail: [Int] { selected.counts }
    var reasons: [String: Int] { selected.reasons }
    var sources: [String: Int] { selected.sources }
    private var rows = [Report]()
    private(set) var focus: ObservationFocus?
    static let kinds = ["accepted", "discarded", "error"]
    private static let order = ["gnss", "network", "wifi", "cellular", "system", "offline", "cache", "unknown", ""]
    var flows = [String: [Int]](), origins = [String]()
    var bins = [[Int]](), days = [[Int]](), dates = [String](), periods = [String](), boundaries = [Int64]()
    var start: Int64 = 0, end: Int64 = 0
    var total = 0, maxBin = 0, perGroup = 1
    var first = "", last = ""
    var daily = false, hasFlow = false
    mutating func add(_ time: Int64, _ category: String, _ outcome: String, _ source: String) throws {
        guard let k = Self.kinds.firstIndex(of: category), k != 1 || !outcome.isEmpty else {
            throw InspectorHistoryDatabase.Failure(
                code: SQLITE_CORRUPT, message: "Invalid observation metadata for " + category)
        }
        if total == 0 { start = time }
        total += 1
        end = time
        let report = Report(time: time, kind: k, reason: outcome, source: source)
        rows.append(report)
        whole.accept(report)
        bySource[source, default: Tally()].accept(report)
    }
    func selecting(_ selection: ObservationFocus?) -> Self? {
        var copy = self
        copy.focus = selection
        switch selection {
        case .source(let key):
            guard let tally = bySource[key] else { return nil }
            copy.selected = tally
        case .interval(let a, let b):
            guard let i = boundaries.dropLast().firstIndex(of: a), boundaries[i + 1] == b else { return nil }
            copy.selected = byTime[i]
        case nil: copy.selected = whole
        }
        return copy
    }

    mutating func finish(zone: TimeZone = .current) {
        guard total > 0 else { return }
        flows = bySource.mapValues(\.counts)
        selected = whole
        origins = flows.keys.sorted {
            (Self.order.firstIndex(of: $0) ?? Int.max, $0) < (Self.order.firstIndex(of: $1) ?? Int.max, $1)
        }
        let known = origins.filter { Self.order.contains($0) && !$0.isEmpty && $0 != "unknown" }
        hasFlow = known.count >= 2 && known.contains { (flows[$0] ?? []).filter { $0 > 0 }.count > 1 }
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        let step = max(1, Int(ceil((Double(end) - Double(start)) / (8 * 86_400_000))))
        var day = cal.startOfDay(for: Date(timeIntervalSince1970: Double(start) / 1000))
        boundaries.append(Int64((day.timeIntervalSince1970 * 1000).rounded()))
        while let next = cal.date(byAdding: .day, value: step, to: day) {
            let time = Int64((next.timeIntervalSince1970 * 1000).rounded())
            boundaries.append(time)
            if time > end { break }
            day = next
        }
        daily = boundaries.count > 2
        let unit: Int64 = end - start >= 360000 ? 60000 : 1000
        if !daily {
            let a = start / unit
            let b = end / unit + 1
            boundaries = stride(from: a, to: b, by: Int((b - a + 5) / 6)).map { $0 * unit } + [b * unit]
        }
        let n = boundaries.count - 1
        let fmt = DateFormatter()
        fmt.timeZone = zone
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.dateFormat = daily ? "M/d" : (unit == 60000 ? "HH:mm" : "HH:mm:ss")
        func format(_ t: Int64) -> String { fmt.string(from: Date(timeIntervalSince1970: Double(t) / 1000)) }
        dates = boundaries.dropLast().map(format)
        for i in dates.indices {
            let full = daily ? step == 1 : boundaries[i + 1] - boundaries[i] == unit
            periods.append(full ? dates[i] : dates[i] + "–" + format(boundaries[i + 1]))
        }
        fmt.dateFormat = daily ? "MM/dd HH:mm" : "HH:mm:ss"
        first = format(start)
        last = format(end)
        perGroup = max(1, Int((44 / Double(n)).rounded()))
        bins = Array(repeating: [0, 0, 0], count: n * perGroup)
        days = Array(repeating: [0, 0, 0], count: n)
        var j = 0
        byTime = Array(repeating: Tally(), count: n)
        for report in rows {
            let t = report.time
            let k = report.kind
            while j + 1 < n && t >= boundaries[j + 1] { j += 1 }
            byTime[j].accept(report)
            days[j][k] += 1
            let lo = boundaries[j]
            let hi = boundaries[j + 1]
            let idx = j * perGroup + Int((t - lo) * Int64(perGroup) / (hi - lo))
            bins[idx][k] += 1
            maxBin = max(maxBin, bins[idx].reduce(0, +))
        }
        rows = []
    }

    var origin: Int {
        guard case .source(let key) = focus else { return -1 }
        return origins.firstIndex(of: key) ?? -1
    }
    var period: Int {
        guard case .interval(let a, _) = focus else { return -1 }
        return boundaries.dropLast().firstIndex(of: a) ?? -1
    }
}
