import Foundation

/// A rolling receipt-time view. Observation payloads remain in the history store.
struct InspectorBackgroundTimeline {
    static let windowMs: Int64 = 60_000

    /// Alternating hidden / visible edges, starting in the foreground. A hidden app need not be locked.
    struct Visibility: Codable {
        private(set) var knownFrom: Int64
        private(set) var edges: [Int64] = []
        init(start: Int64) { knownFrom = start }

        mutating func set(hidden: Bool, at time: Int64) {
            if time < (edges.last ?? knownFrom) {
                edges.removeAll()
                knownFrom = time
            }
            guard hidden != isHidden else { return }
            edges.append(time)
            if edges.count > 512 {
                knownFrom = edges[1]
                edges.removeFirst(2)
            }
        }
        var isHidden: Bool { !edges.count.isMultiple(of: 2) }

        func hidden(at receipt: Int64) -> Bool {
            guard let index = edges.lastIndex(where: { $0 <= receipt }) else { return false }
            return index.isMultiple(of: 2)
        }
    }

    struct Mark {
        let time: Int64
        let category: String
    }
    private(set) var recent: [Mark] = []
    private var from: Int64
    private var newest: Int64
    init(start: Int64) {
        from = start
        newest = start
    }

    mutating func append(_ receipt: Int64, category: String) {
        newest = max(receipt, newest)
        from = max(from, newest - Self.windowMs)
        guard receipt >= from else { return }
        recent.append(Mark(time: receipt, category: category))
        var remove = 0
        while remove < recent.count && (recent.count - remove > 2048 || recent[remove].time < from) {
            from = max(from, recent[remove].time)
            remove += 1
        }
        if remove > 0 { recent.removeFirst(remove) }
    }

    struct Column {
        var accepted = 0, discarded = 0, errors = 0
        mutating func add(_ mark: Mark) {
            switch mark.category {
            case "accepted": accepted += 1
            case "discarded": discarded += 1
            default: errors += 1
            }
        }
    }
    struct Band {
        let start, end: Int64
        let entered, returned: Bool

        // Only a complete interval has a duration we can put on the ruler.
        var duration: String? {
            guard entered, returned else { return nil }
            let tenths = (end - start + 50) / 100
            return tenths == 0 ? "<0.1 s" : "\(tenths / 10).\(tenths % 10) s"
        }
    }

    struct Window {
        let start, end: Int64
        var bands: [Band] = []
        var columns: [Column]
        var latest: Mark?
        func fraction(_ time: Int64) -> CGFloat {
            CGFloat(time - start) / CGFloat(max(1, end - start))
        }
    }

    func startTime(_ visibility: Visibility, until: Int64) -> Int64 {
        max(from, visibility.knownFrom, until - Self.windowMs)
    }

    func window(_ visibility: Visibility, until: Int64, count: Int) -> Window {
        let first = startTime(visibility, until: until)
        var view = Window(
            start: first, end: max(first, until), columns: Array(repeating: Column(), count: max(2, count)))
        let edges = visibility.edges
        for i in stride(from: 0, to: edges.count, by: 2) {
            let start = max(first, edges[i])
            let end = i + 1 < edges.count ? min(until, edges[i + 1]) : until
            if end > start {
                view.bands.append(
                    Band(
                        start: start, end: end, entered: edges[i] >= first,
                        returned: i + 1 < edges.count && edges[i + 1] <= until))
            }
        }
        for mark in recent where mark.time >= first && mark.time <= until {
            let index = Int((view.fraction(mark.time) * CGFloat(view.columns.count - 1)).rounded())
            view.columns[index].add(mark)
            if view.latest == nil || mark.time >= view.latest!.time { view.latest = mark }
        }
        return view
    }
}
