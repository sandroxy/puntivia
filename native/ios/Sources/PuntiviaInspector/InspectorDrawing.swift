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
    func save(id: String?, name: String, kind: Kind, points: [GeoPoint], map: PuntiviaMap) throws {
        guard points.count >= kind.rawValue + 1 else { throw LocationProblem("missingVertices", stage: "drawing") }
        if id == nil { sequence += 1 }
        let key = id ?? "shape-\(sequence)"
        let shape = Shape(id: key, name: name.isEmpty ? key : name, kind: kind, points: points)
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
        TextField(t("object_name"), text: $state.objectName).frame(minHeight: 44).textFieldStyle(.roundedBorder)
            .accessibilityIdentifier("puntivia.objectName")
        InspectorChoiceField(t: t, title: t("geometry_kind"), id: "shapeChoice",
            names: InspectorDrawing.Kind.allCases.map { t($0.label) },
            ids: ["shape0", "shape1", "shape2"], index: state.kind.rawValue
        ) {
            state.changeKind(InspectorDrawing.Kind(rawValue: $0) ?? .point)
        }
        UI.section(t("choose_vertices"), aside: String(state.vertices.count))
        VStack(spacing: 0) {
            Button {
                if let center = state.map?.centerPoint { state.vertex(center) }
            } label: {
                UI.row(t("add_center"), icon: "target")
            }.accessibilityIdentifier("puntivia.addCenter")
            UI.rule
            Button {
                state.undoVertex()
            } label: {
                UI.row(t("undo_vertex"), icon: "back")
            }.accessibilityIdentifier("puntivia.undoVertex")
            if let id = state.objectID {
                UI.rule
                Button {
                    state.perform {
                        if let parent = state.parent, let map = parent.map {
                            try parent.drawings.remove(id, on: map)
                            screen.back()
                        }
                    }
                } label: {
                    UI.row(t("remove_object"), icon: "stop")
                }.accessibilityIdentifier("puntivia.removeObject")
            }
        }.toolPanel()
    }
}

@MainActor struct InspectorDrawingSave: View {
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    var body: some View {
        InspectorNavigationActions(t: screen.t, primary: .init(
            id: "saveGeometry", title: screen.t("save"), enabled: state.vertices.count >= state.kind.rawValue + 1
        ) {
            state.perform {
                guard let parent = state.parent, let map = parent.map else {
                    throw LocationProblem("closed", stage: "drawing")
                }
                try parent.drawings.save(
                    id: state.objectID, name: state.objectName, kind: state.kind, points: state.vertices, map: map)
                screen.back()
            }
        })
    }
}
