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

@MainActor struct InspectorDrawingPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    private var t: InspectorText { screen.t }
    var body: some View {
        Text(t("geometry_notice")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
        InspectorInputField(t: t, title: t("object_name"), placeholder: t("object_name_placeholder"),
            id: "objectName", text: $state.objectName)
            .padding(.vertical, 12).onChange(of: state.objectName) { _ in screen.owner.mapScreen.refreshWorkspace() }
        InspectorChoiceField(t: t, title: t("geometry_kind"), id: "shapeChoice",
            names: InspectorDrawing.Kind.allCases.map { t($0.label) },
            ids: ["shape0", "shape1", "shape2"], index: state.kind.rawValue
        ) {
            state.changeKind(InspectorDrawing.Kind(rawValue: $0) ?? .point)
        }
        UI.section(t("choose_vertices"), aside: String(state.vertices.count)).accessibilityIdentifier("puntivia.formVertexCount").accessibilityValue(String(state.vertices.count))
        VStack(spacing: 0) {
            Button { state.beginDrawing() } label: { UI.command(t("draw_on_map"), icon: "map") }
                .accessibilityIdentifier("puntivia.drawOnMap")
            UI.rule
            Button {
                state.undoVertex()
            } label: {
                UI.command(t("undo_vertex"), icon: "back")
            }.disabled(state.vertices.isEmpty).accessibilityIdentifier("puntivia.undoVertex")
            if let id = state.objectID {
                UI.rule
                Button {
                    state.perform {
                        if let map = state.map {
                            try state.drawings.remove(id, on: map)
                            screen.back()
                        }
                    }
                } label: {
                    UI.command(t("remove_object"), icon: "stop", destructive: true)
                }.accessibilityIdentifier("puntivia.removeObject")
            }
        }.buttonStyle(InspectorRowStyle()).toolPanel()
        if state.starID == nil {
            Button { state.starDrawing() } label: { UI.action(t("star"), icon: "pin") }
                .disabled(state.vertices.count < state.kind.rawValue + 1).padding(.top, 14).accessibilityIdentifier("puntivia.starGeometry")
        }
        if let id = state.objectID {
            UI.row(t("object_id"), value: id).accessibilityElement(children: .combine)
                .accessibilityIdentifier("puntivia.objectIdentifier")
        }
    }
}

@MainActor struct InspectorDrawingSave: View {
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    var body: some View {
        InspectorNavigationActions(t: screen.t, primary: .init(
            id: "saveGeometry", title: screen.t(state.starID == nil ? "drawing_done" : "save"), enabled: !state.savingDrawing && state.vertices.count >= state.kind.rawValue + 1, loading: state.savingDrawing
        ) { state.saveDrawing() })
    }
}
