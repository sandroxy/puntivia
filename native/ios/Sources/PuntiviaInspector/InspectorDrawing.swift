import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor final class InspectorDrawing: ObservableObject {
    enum Kind: Int, CaseIterable {
        case point, line, polygon
        var label: String { ["point_shape", "line_shape", "polygon_shape"][rawValue] }
    }
    struct Shape: Identifiable {
        let id, name: String
        let kind: Kind
        let points: [GeoPoint]
        var starID: String? = nil
        var saved: InspectorStar? = nil
        @MainActor func draw(on map: PuntiviaMap, selected: Bool = false) throws {
            try InspectorGeometryRenderer.draw(self, on: map, selected: selected)
        }
    }
    @Published private(set) var objects = [Shape]()
    @Published var removed: Shape?
    private var sequence = 0
    func defaultName(kind: Kind, id: String? = nil, text: InspectorText) -> String {
        guard let id else { return text(kind.label) + " \(sequence + 1)" }
        return text(kind.label) + (id.hasPrefix("shape-") ? " " + String(id.dropFirst(6)) : "")
    }
    private(set) var selectedID: String?
    func select(_ id: String?, on map: PuntiviaMap, excluding hiddenID: String? = nil) throws {
        guard selectedID != id else { return }
        let old = selectedID; selectedID = id
        for shape in objects where shape.id != hiddenID && (shape.id == old || shape.id == id) {
            try shape.draw(on: map, selected: shape.id == id)
        }
    }
    func render(on map: PuntiviaMap, excluding hiddenID: String? = nil) throws {
        for shape in objects where shape.id != hiddenID { try shape.draw(on: map, selected: shape.id == selectedID) }
    }
    @discardableResult func save(id: String?, starID: String? = nil, name: String, unnamed: String, kind: Kind, points: [GeoPoint], map: PuntiviaMap) throws -> Shape {
        guard points.count >= kind.rawValue + 1 else { throw LocationProblem("missingVertices", stage: "drawing") }
        if id == nil { sequence += 1 }
        let key = starID.map { "star." + $0 } ?? id ?? "shape-\(sequence)"
        if let id, id != key { try map.removeObject(id); objects.removeAll { $0.id == id } }
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let fallbackName = unnamed + (key.hasPrefix("shape-") ? " " + String(key.dropFirst(6)) : "")
        let shape = Shape(id: key, name: trimmed.isEmpty ? fallbackName : trimmed, kind: kind, points: points, starID: starID)
        try shape.draw(on: map, selected: shape.id == selectedID)
        if let index = objects.firstIndex(where: { $0.id == key }) {
            objects[index] = shape
        } else {
            objects.append(shape)
        }
        return shape
    }
    func remove(_ id: String, on map: PuntiviaMap) throws {
        guard let index = objects.firstIndex(where: { $0.id == id }) else { return }
        try map.removeObject(id)
        removed = objects.remove(at: index)
    }
    func undo(on map: PuntiviaMap) throws {
        guard let removed else { return }
        try removed.draw(on: map)
        objects.append(removed)
        self.removed = nil
    }
    func importStar(_ item: InspectorStar, runtime: PuntiviaLocation) throws -> Shape {
        guard let kind = Kind(rawValue: item.kind), item.points.count >= kind.rawValue + 1 else { throw LocationProblem("invalidGeometry", stage: "star") }
        let shape = Shape(id: "star." + item.id, name: item.title, kind: kind,
                          points: try item.points.map { try $0.mapPoint(runtime) }, starID: item.id, saved: item)
        if let index = objects.firstIndex(where: { $0.id == shape.id }) { objects[index] = shape } else { objects.append(shape) }
        return shape
    }
    func detachStar(_ id: String) {
        if removed?.starID == id { removed?.starID = nil; removed?.saved = nil }
        for index in objects.indices where objects[index].starID == id { objects[index].starID = nil; objects[index].saved = nil }
    }
    func clear() {
        selectedID = nil
        objects = []
        removed = nil
    }
}
