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
        @MainActor func draw(on map: PuntiviaMap, preview: Bool = false) throws {
            guard let first = points.first else { return }
            let type = preview ? Kind(rawValue: min(kind.rawValue, points.count - 1)) ?? .point : kind
            let paint: MapDrawing
            switch type {
            case .point: paint = .marker(first, title: name)
            case .line: paint = .line(points, color: .pvSuccess, width: 3)
            case .polygon:
                paint = .polygon(points, fill: UIColor.pvSuccess.withAlphaComponent(0.18), stroke: .pvSuccess, width: 2)
            }
            try map.putObject(id, paint, order: 7)
        }
    }
    @Published private(set) var objects = [Shape]()
    @Published var removed: Shape?
    private var sequence = 0
    func save(id: String?, starID: String? = nil, name: String, unnamed: String, kind: Kind, points: [GeoPoint], map: PuntiviaMap) throws {
        guard points.count >= kind.rawValue + 1 else { throw LocationProblem("missingVertices", stage: "drawing") }
        if id == nil { sequence += 1 }
        let key = starID.map { "star." + $0 } ?? id ?? "shape-\(sequence)"
        if let id, id != key { try map.removeObject(id); objects.removeAll { $0.id == id } }
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let shape = Shape(id: key, name: trimmed.isEmpty ? unnamed + " " + key.replacingOccurrences(of: "shape-", with: "") : trimmed, kind: kind, points: points, starID: starID)
        try shape.draw(on: map)
        if let index = objects.firstIndex(where: { $0.id == key }) {
            objects[index] = shape
        } else {
            objects.append(shape)
        }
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
        objects = []
        removed = nil
    }
}
