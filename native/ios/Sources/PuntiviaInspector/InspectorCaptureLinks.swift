import Foundation

/// An open subscription can span several foreground changes. Its bounds are journal
/// ordinals. Wall time is only used to draw sections whose boundaries are known.
struct InspectorCaptureLinks {
    typealias Kind = InspectorRecordingArchive.Kind
    let item: InspectorRecordingArchive.Item
    struct Part {
        let request: String?
        let start: Int64
        var end: Int64?
        let ordinal: Int
        var limit: Int
        var count: Int
        var interruption = false
    }
    let parts: [Part]
    var drawable: Bool {
        guard parts.count > 1, item.updated > item.started else { return false }
        var last = item.started
        for part in parts {
            guard let end = part.end, part.start >= last, end >= part.start, end <= item.updated else { return false }
            last = end
        }
        return true
    }

    struct Match {
        let capture: InspectorCaptureLinks
        let index: Int
        /// A request link alone never proves that the receipt made it to the independent archive.
        let retained: Bool
    }

    /// The worker keeps just lifecycle data in memory. Opening a full or older archive
    /// never requires migrations or writes, and a growing journal only reads its suffix.
    struct Index {
        var checked = 0
        var edges = 0
        var parts = [Part]()
        mutating func add(_ event: InspectorRecordingArchive.Event, ordinal: Int) throws {
            let before = ordinal-1-edges
            guard ordinal > checked && before >= 0 else { throw CocoaError(.fileReadCorruptFile) }
            if event.kind == .open {
                guard parts.isEmpty || parts.last?.end != nil else { throw CocoaError(.fileReadCorruptFile) }
                parts.append(.init(request:event.row?.fields["request"],start:event.wall,
                                   ordinal:ordinal,limit:ordinal,count:before))
            } else if event.kind != .enterBackground && event.kind != .returnForeground,
                      let i = parts.indices.last, parts[i].end == nil {
                parts[i].end = event.wall
                parts[i].limit = ordinal
                parts[i].count = before-parts[i].count
                parts[i].interruption = event.kind == .failure
            }
            edges += 1
        }

        func snapshot(_ item: InspectorRecordingArchive.Item) throws -> InspectorCaptureLinks {
            guard !parts.isEmpty, checked == item.entries else { throw CocoaError(.fileReadCorruptFile) }
            var copy = parts
            let i = copy.count-1
            if copy[i].end == nil {
                copy[i].limit = checked+1
                copy[i].count = checked-edges-copy[i].count
            }
            guard copy.allSatisfy({ $0.count >= 0 }) else { throw CocoaError(.fileReadCorruptFile) }
            return .init(item:item,parts:copy)
        }
    }
}
