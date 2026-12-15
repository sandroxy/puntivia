import Foundation

/// The complete list uses stored metadata, never the viewport's rendered-star subset.
@MainActor final class InspectorDrawingCatalog {
    struct Entry: Identifiable {
        let drawing: InspectorDrawing.Shape?
        let star: InspectorStar?
        var id: String { star.map { $0.regionID ?? $0.id } ?? drawing!.regionID }
        var key: String { star.map { "star." + $0.id } ?? drawing!.id }
        var title: String { star?.title ?? drawing!.name }
        var kind: InspectorDrawing.Kind? { star.flatMap { InspectorDrawing.Kind(rawValue: $0.kind) } ?? drawing?.kind }
        var kindLabel: String { kind?.label ?? "unknown" }
    }
    private var order = [String: Int]()
    private var sequence = 0
    func entries(drawings: [InspectorDrawing.Shape], stars: [InspectorStar]) -> [Entry] {
        var entries = [String: Entry]()
        var identities = [String]()
        for drawing in drawings where drawing.starID == nil {
            let entry = Entry(drawing: drawing, star: nil)
            if entries[entry.id] == nil { identities.append(entry.id) }
            entries[entry.id] = entry
        }
        for star in stars {
            let entry = Entry(drawing: nil, star: star)
            if entries[entry.id] == nil { identities.append(entry.id) }
            entries[entry.id] = entry
        }
        order = order.filter { entries[$0.key] != nil }
        for id in identities where order[id] == nil { order[id] = sequence; sequence += 1 }
        return entries.values.sorted { order[$0.id]! < order[$1.id]! }
    }
    func clear() { order.removeAll(); sequence = 0 }
}
