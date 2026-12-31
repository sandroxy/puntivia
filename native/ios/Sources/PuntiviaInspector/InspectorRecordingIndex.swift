import Foundation

/// Report numbers and journal ordinals diverge at each lifecycle event. Both start at one.
struct InspectorRecordingIndex {
    typealias Kind = InspectorRecordingArchive.Kind
    struct Resume {
        let reason: Kind
        let elapsed: Int64
        let after: Int
    }

    struct Address {
        let ordinal, settings: Int
        let resume: Resume?
    }

    struct Edge {
        let kind: Kind
        let time: Int64
        let after: Int
    }
    // Only lifecycle edges are stored here. Receipt times decide visibility within each subscription.
    private(set) var edges = [Edge]()
    var period: InspectorPeriodKey?
    private(set) var vertexBase = 0
    let id: UUID
    private(set) var count = 0
    private var settings = 0
    private var arguments, actual: [String:String]?
    private var rows = [Address]()
    private var last: Kind?
    private var stopped: Int64 = 0
    private var resume: Resume?

    init(_ id: UUID) { self.id = id }

    mutating func event(_ kind: Kind, wall: Int64) {
        count += 1
        edges.append(Edge(kind:kind, time:wall, after:rows.count))
        if kind == .enterBackground || kind == .returnForeground { return }
        if kind == .open {
            if let last, last == .pause || last == .background || last == .failure {
                resume = Resume(reason: last,elapsed: wall-stopped,after: rows.count)
            } else { resume = nil }
        } else { stopped = wall }
        last = kind
    }

    mutating func report(_ row: InspectorHistoryRecord) {
        count += 1
        // The first observation of each identical configuration run is self-contained.
        if row.arguments != arguments || row.actual != actual {
            settings = count
            arguments = row.arguments
            actual = row.actual
        }
        rows.append(Address(ordinal: count,settings: settings,resume: resume))
    }

    /// A phase never crosses a subscription boundary. Keep original journal and settings addresses.
    func slice(_ span: Range<Int>, vertexBase: Int) -> Self {
        var selected = Self(id)
        selected.count = count
        selected.vertexBase = vertexBase
        selected.rows = rows[span].map { Address(ordinal:$0.ordinal,settings:$0.settings,resume:nil) }
        return selected
    }

    func address(_ number: Int) -> Address { rows[number-1] }

    func boundary(previous: Int, current: Int) -> Resume? {
        guard let value = address(current).resume, previous <= value.after else { return nil }
        return value
    }
}
