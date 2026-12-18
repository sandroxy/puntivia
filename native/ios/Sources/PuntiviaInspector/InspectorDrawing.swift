import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor final class InspectorDrawing: ObservableObject {
    enum Kind: Int, CaseIterable {
        case point, line, polygon, circle
        var label: String { ["point_shape", "line_shape", "polygon_shape", "circle_shape"][rawValue] }
        var minimumPoints: Int { self == .circle ? 1 : rawValue + 1 }
    }
    struct Shape: Identifiable {
        let id, name: String
        let kind: Kind
        let points: [GeoPoint]
        var starID: String? = nil
        var saved: InspectorStar? = nil
        var sourcePoints: [InspectorPlace]? = nil
        var radiusMeters: Double? = nil
        var regionID = UUID().uuidString
        var display = InspectorObjectDisplay()
        var bounds: [GeoPoint] { kind == .circle ? InspectorGeometryValidation.circleBounds(points[0], radius: radiusMeters!) : points }
        var layer: Layer { Layer(kind: kind.rawValue, starred: starID != nil) }
    }

    enum Layer: String, CaseIterable {
        case all, stars, points, lines, areas, ranges
        init(kind: Int, starred: Bool) {
            self = kind == 0 ? (starred ? .stars : .points) : kind == 1 ? .lines : .areas
        }
    }
    @Published var hiddenLayers = Set<Layer>()
    func visible(_ layer: Layer) -> Bool { !hiddenLayers.contains(.all) && !hiddenLayers.contains(layer) }
    func draw(_ shape: Shape, on map: PuntiviaMap) throws {
        let selected = shape.id == selectedID
        guard selected || (!shape.display.hidden && visible(shape.layer)) else {
            try InspectorGeometryRenderer.remove(shape.id, on: map)
            return
        }
        try InspectorGeometryRenderer.draw(shape, on: map, accent: accent, selected: selected)
        if shape.kind == .point, let point = shape.points.first {
            try InspectorGeometryRenderer.range(shape.id, point: point,
                meters: shape.display.rangeEnabled && visible(.ranges) ? shape.display.rangeMeters : nil,
                selected: selected, on: map)
        }
    }
    func updateDisplay(id: String, display: InspectorObjectDisplay, star: InspectorStar?) {
        guard let index = objects.firstIndex(where: { $0.id == id }) else { return }
        objects[index].display = display
        objects[index].saved = star
    }
    @Published private(set) var objects = [Shape]()
    let catalog = InspectorDrawingCatalog()
    @Published var removed: Shape?
    @Published var changing = Set<String>()
    var accent: UIColor = .pvAccent
    var unsavedObjects: [Shape] { objects.filter { $0.starID == nil } }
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
            try draw(shape, on: map)
        }
    }
    func render(on map: PuntiviaMap, excluding hiddenID: String? = nil) throws {
        for shape in objects where shape.id != hiddenID { try draw(shape, on: map) }
    }
    @discardableResult func save(id: String?, starID: String? = nil, name: String, unnamed: String, kind: Kind, points: [GeoPoint], sources: [InspectorPlace]? = nil, radiusMeters: Double? = nil, map: PuntiviaMap) throws -> Shape {
        guard points.count >= kind.minimumPoints else { throw LocationProblem("missingVertices", stage: "drawing") }
        let radius = radiusMeters ?? objects.first(where: { $0.id == id })?.radiusMeters
        if kind == .circle, !(radius.map { $0.isFinite && $0 > 0 } ?? false) { throw LocationProblem("invalidRadius", stage: "drawing") }
        if id == nil { sequence += 1 }
        let key = starID.map { "star." + $0 } ?? id ?? "shape-\(sequence)"
        if let id, id != key { try InspectorGeometryRenderer.remove(id, on: map); objects.removeAll { $0.id == id } }
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let fallbackName = unnamed + (key.hasPrefix("shape-") ? " " + String(key.dropFirst(6)) : "")
        let previous = objects.first { $0.id == id }
        let shape = Shape(id: key, name: trimmed.isEmpty ? fallbackName : trimmed, kind: kind, points: points, starID: starID, sourcePoints: sources ?? previous?.sourcePoints ?? points.map { InspectorPlace($0) }, radiusMeters: radius, regionID: previous?.regionID ?? UUID().uuidString, display: previous?.display ?? InspectorObjectDisplay())
        try draw(shape, on: map)
        if let index = objects.firstIndex(where: { $0.id == key }) {
            objects[index] = shape
        } else {
            objects.append(shape)
        }
        return shape
    }
    func remove(_ id: String, on map: PuntiviaMap?, undoable: Bool = true) throws {
        guard let index = objects.firstIndex(where: { $0.id == id }) else { return }
        try InspectorGeometryRenderer.remove(id, on: map)
        let shape = objects.remove(at: index)
        if selectedID == id { selectedID = nil }
        if undoable { removed = shape }
        else if removed?.id == id { removed = nil }
    }
    func undo(on map: PuntiviaMap) throws {
        guard let removed else { return }
        try draw(removed, on: map)
        objects.append(removed)
        self.removed = nil
    }
    func importStar(_ item: InspectorStar, runtime: PuntiviaLocation) throws -> Shape {
        try importStar(item, points: item.points.map { try $0.mapPoint(runtime) })
    }
    func importStar(_ item: InspectorStar, points: [GeoPoint]) throws -> Shape {
        guard let kind = Kind(rawValue: item.kind), item.points.count >= kind.minimumPoints,
              kind != .circle || item.radiusMeters.map({ $0.isFinite && $0 > 0 }) == true else { throw LocationProblem("invalidGeometry", stage: "star") }
        let shape = Shape(id: "star." + item.id, name: item.title, kind: kind,
                          points: points, starID: item.id, saved: item, sourcePoints: item.points, radiusMeters: item.radiusMeters, regionID: item.regionID ?? item.id, display: item.presentation)
        if let index = objects.firstIndex(where: { $0.id == shape.id }) { objects[index] = shape } else { objects.append(shape) }
        return shape
    }
    func detachStar(_ id: String) {
        if removed?.starID == id { removed?.starID = nil; removed?.saved = nil }
        for index in objects.indices where objects[index].starID == id { objects[index].starID = nil; objects[index].saved = nil }
    }
    func clear() {
        hiddenLayers = []
        selectedID = nil
        objects = []
        catalog.clear()
        removed = nil
    }
    func clearUnsaved(on map: PuntiviaMap?) throws {
        for shape in unsavedObjects { try remove(shape.id, on: map, undoable: false) }
        removed = nil
    }
}
